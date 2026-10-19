package mobile

import (
	"encoding/json"
	"errors"
	"net/netip"
	"sort"
	"strings"
	"sync"
	"time"

	"senawg-engine/splitdns"
)

// routeSpec is which destinations the system sends into the tunnel. The app turns it into the interface's routes
// (VpnService.Builder has no «all but these» before Android 13, so the app computes the difference itself there).
type routeSpec struct {
	// Full: everything goes into the tunnel except Exclude (the default is «through the VPN»). Otherwise only Include does.
	Full    bool     `json:"full"`
	Include []string `json:"include"`
	Exclude []string `json:"exclude"`
}

func (r routeSpec) key() string {
	// Empty lists are written as [] (not null): the app reads the same JSON.
	if r.Include == nil {
		r.Include = []string{}
	}
	if r.Exclude == nil {
		r.Exclude = []string{}
	}
	b, _ := json.Marshal(r)
	return string(b)
}

// rebuildDebounce gathers the addresses of one burst of questions (a page asks for twenty names at once) into one new interface.
const rebuildDebounce = 30 * time.Millisecond

// rebuildWait is how long a route waits for the new interface before the answer goes out without it.
const rebuildWait = 3 * time.Second

var errTooManyRoutes = errors.New("слишком много адресов для отдельных маршрутов")

// androidRouter is the splitdns.Router of an Android VPN. A route cannot be added to a VpnService's interface; the interface is
// built again with the new set (rebuild) and the daemon moves to it (swapTun). Route returns only once that is done, which keeps
// the guarantee the desktop gives: the route is in place before the answer with the address is.
type androidRouter struct {
	finalProxy bool
	max        int
	log        func(string)

	mu      sync.Mutex
	tunnel  map[netip.Prefix]struct{}
	direct  map[netip.Prefix]struct{}
	block   map[netip.Prefix]struct{}
	pinning bool // before the first interface exists: pins are the initial set, not subject to the cap

	rebuild func(routeSpec) error // nil until start
	onBlock func([]netip.Prefix)
	applied string
	want    uint64
	done    uint64
	doneCh  chan struct{}
	kick    chan struct{}
	closed  bool
	stop    chan struct{}
}

func newAndroidRouter(finalProxy bool, max int, log func(string)) *androidRouter {
	if log == nil {
		log = func(string) {}
	}
	return &androidRouter{
		finalProxy: finalProxy, max: max, log: log, pinning: true,
		tunnel: map[netip.Prefix]struct{}{}, direct: map[netip.Prefix]struct{}{}, block: map[netip.Prefix]struct{}{},
		doneCh: make(chan struct{}), kick: make(chan struct{}, 1), stop: make(chan struct{}),
	}
}

func prefixStrings(set map[netip.Prefix]struct{}, keep func(netip.Prefix) bool) []string {
	out := make([]string, 0, len(set))
	for p := range set {
		if keep == nil || keep(p) {
			out = append(out, p.String())
		}
	}
	sort.Strings(out)
	return out
}

// specLocked is the routing the sets ask for.
func (r *androidRouter) specLocked() routeSpec {
	if r.finalProxy {
		spec := routeSpec{Full: true, Exclude: prefixStrings(r.direct, nil)}
		// Only what lies inside an excluded network needs a route of its own: the rest is in the tunnel already.
		inside := func(p netip.Prefix) bool {
			for d := range r.direct {
				if d.Bits() <= p.Bits() && d.Contains(p.Addr()) {
					return true
				}
			}
			return false
		}
		spec.Include = prefixStrings(r.tunnel, inside)
		return spec
	}
	all := map[netip.Prefix]struct{}{}
	for p := range r.tunnel {
		all[p] = struct{}{}
	}
	for p := range r.block {
		all[p] = struct{}{}
	}
	return routeSpec{Include: prefixStrings(all, nil)}
}

// initial is the routing the first interface is built with: the pins made so far.
func (r *androidRouter) initial() routeSpec {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.specLocked()
}

// start turns the router live: the interface is built with spec (the one initial returned), and later changes rebuild it.
func (r *androidRouter) start(rebuild func(routeSpec) error, onBlock func([]netip.Prefix)) {
	r.mu.Lock()
	r.rebuild, r.onBlock = rebuild, onBlock
	r.pinning = false
	r.applied = r.specLocked().key()
	r.mu.Unlock()
	go r.run()
}

func (r *androidRouter) blockList() []netip.Prefix {
	out := make([]netip.Prefix, 0, len(r.block))
	for p := range r.block {
		out = append(out, p)
	}
	return out
}

func (r *androidRouter) Route(p netip.Prefix, way splitdns.Way) error {
	r.mu.Lock()
	set := r.setFor(way)
	if set == nil {
		r.mu.Unlock()
		return nil
	}
	if _, ok := set[p]; ok {
		r.mu.Unlock()
		return nil
	}
	// Only the addresses that change the interface's routes count: the ones that go the way the default goes need none.
	counted := (r.finalProxy && way == splitdns.WayDirect) || (!r.finalProxy && way == splitdns.WayTunnel)
	if !r.pinning && counted && len(set) >= r.max {
		r.mu.Unlock()
		return errTooManyRoutes
	}
	set[p] = struct{}{}
	var blocks []netip.Prefix
	if way == splitdns.WayBlock {
		blocks = r.blockList()
	}
	seq, wait := r.changedLocked()
	onBlock := r.onBlock
	r.mu.Unlock()
	if blocks != nil && onBlock != nil {
		onBlock(blocks)
	}
	if !wait {
		return nil
	}
	return r.waitFor(seq)
}

func (r *androidRouter) Unroute(p netip.Prefix, way splitdns.Way) error {
	r.mu.Lock()
	set := r.setFor(way)
	if set == nil {
		r.mu.Unlock()
		return nil
	}
	delete(set, p)
	var blocks []netip.Prefix
	if way == splitdns.WayBlock {
		blocks = r.blockList()
	}
	r.changedLocked() // nobody waits for a route to go away
	onBlock := r.onBlock
	r.mu.Unlock()
	if blocks != nil && onBlock != nil {
		onBlock(blocks)
	}
	return nil
}

func (r *androidRouter) setFor(way splitdns.Way) map[netip.Prefix]struct{} {
	switch way {
	case splitdns.WayTunnel:
		return r.tunnel
	case splitdns.WayDirect:
		return r.direct
	case splitdns.WayBlock:
		return r.block
	}
	return nil
}

// changedLocked notes that the sets changed. wait is false when the interface already routes this way (or is not built yet).
func (r *androidRouter) changedLocked() (seq uint64, wait bool) {
	if r.rebuild == nil || r.closed {
		return 0, false
	}
	if r.specLocked().key() == r.applied {
		return 0, false
	}
	r.want++
	select {
	case r.kick <- struct{}{}:
	default:
	}
	return r.want, true
}

func (r *androidRouter) waitFor(seq uint64) error {
	deadline := time.After(rebuildWait)
	for {
		r.mu.Lock()
		if r.done >= seq || r.closed {
			r.mu.Unlock()
			return nil
		}
		ch := r.doneCh
		r.mu.Unlock()
		select {
		case <-ch:
		case <-deadline:
			return errors.New("интерфейс туннеля не успел перестроиться")
		}
	}
}

// run rebuilds the interface whenever the sets changed, one change or a burst at a time.
func (r *androidRouter) run() {
	for {
		select {
		case <-r.stop:
			return
		case <-r.kick:
		}
		time.Sleep(rebuildDebounce)
		select {
		case <-r.kick:
		default:
		}
		r.mu.Lock()
		spec, seq, rebuild := r.specLocked(), r.want, r.rebuild
		key := spec.key()
		same := key == r.applied
		r.mu.Unlock()
		var err error
		if !same {
			err = rebuild(spec)
		}
		r.mu.Lock()
		if err == nil {
			r.applied = key
		} else {
			r.log("не удалось перестроить маршруты: " + err.Error())
		}
		r.done = seq
		close(r.doneCh)
		r.doneCh = make(chan struct{})
		r.mu.Unlock()
	}
}

// close stops the rebuilding and lets the routes waiting for it go.
func (r *androidRouter) close() {
	r.mu.Lock()
	if r.closed {
		r.mu.Unlock()
		return
	}
	r.closed = true
	close(r.stop)
	close(r.doneCh)
	r.doneCh = make(chan struct{})
	r.mu.Unlock()
}

// ParseSpec reads a spec the engine wrote (the app does the same on its side; this one is for the tests).
func parseSpec(s string) (routeSpec, error) {
	var spec routeSpec
	err := json.NewDecoder(strings.NewReader(s)).Decode(&spec)
	return spec, err
}
