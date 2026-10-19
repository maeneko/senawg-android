package mobile

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"strings"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
	"golang.org/x/net/dns/dnsmessage"
	"golang.org/x/sys/unix"

	"senawg-engine/splitdns"
)

// RoutingOptions is what the app asks for besides the tunnel itself; it travels as JSON (gomobile has no structs with lists).
type RoutingOptions struct {
	// Final is where a name or an address no rule names goes: "proxy" (through the VPN) or "direct".
	Final string `json:"final"`
	// Rules are the user's rules in the order they are matched; only the ones about names and addresses are used here
	// (the rules about applications are the app's own business: the system sorts those).
	Rules []OptionRule `json:"rules"`
	// DnsAddr is the virtual resolver the system is pointed at (an address that exists nowhere).
	DnsAddr string `json:"dnsAddr"`
	// TunnelDns are the servers of the key: the questions about names that go through the tunnel are asked of them.
	TunnelDns []string `json:"tunnelDns"`
	// DirectDns are the system's own servers on the physical network, for the names that go around the tunnel.
	DirectDns []string `json:"directDns"`
	// TunnelV6: the tunnel carries IPv6 (without it a name that goes through the tunnel gets no AAAA answer).
	TunnelV6 bool `json:"tunnelV6"`
	// Endpoint is the server's own address: never routed by name (that would loop the tunnel into itself).
	Endpoint string `json:"endpoint"`
	// MaxRoutes bounds the addresses the DNS answers may route one by one.
	MaxRoutes int `json:"maxRoutes"`
	// SettleMs is how long the engine waits after moving to a new interface before anything is written to it: the system sets
	// the interface's routes up a moment after establish returns, and a packet that arrives before is dropped.
	SettleMs int `json:"settleMs"`
}

type OptionRule struct {
	Action string `json:"action"`
	Kind   string `json:"kind"`
	Value  string `json:"value"`
}

const defaultMaxRoutes = 512

// The system sets up a new interface's routes a moment after establish returns, and an answer written to it before is dropped. The
// pause is short; an answer that follows a rebuild is also repeated (the resolver takes the first and ignores the rest), so the one
// that lands after the system is ready is the one that counts.
const defaultSettleMs = 100

var answerRepeats = []time.Duration{150 * time.Millisecond, 400 * time.Millisecond, 1000 * time.Millisecond}

func parseOptions(text string) (*RoutingOptions, error) {
	var o RoutingOptions
	if err := json.Unmarshal([]byte(text), &o); err != nil {
		return nil, fmt.Errorf("параметры маршрутизации: %w", err)
	}
	if o.Final != "proxy" && o.Final != "direct" {
		return nil, errors.New("параметры маршрутизации: не задано, куда идёт остальное")
	}
	if _, err := netip.ParseAddr(o.DnsAddr); err != nil || !netip.MustParseAddr(o.DnsAddr).Is4() {
		return nil, errors.New("параметры маршрутизации: виртуальный DNS должен быть адресом IPv4")
	}
	if o.MaxRoutes <= 0 {
		o.MaxRoutes = defaultMaxRoutes
	}
	if o.SettleMs < 0 || o.SettleMs > 2000 {
		o.SettleMs = defaultSettleMs
	}
	return &o, nil
}

func actionOf(a string) (splitdns.Action, bool) {
	switch a {
	case "proxy":
		return splitdns.ActProxy, true
	case "direct":
		return splitdns.ActDirect, true
	case "block":
		return splitdns.ActBlock, true
	}
	return 0, false
}

// setup is the routing of one run: the classifier of names, the routes and the pins every run starts with.
type setup struct {
	opts       *RoutingOptions
	classifier *splitdns.Classifier
	router     *androidRouter
	routes     *splitdns.RouteSet
	blocks     []netip.Prefix
	dns        netip.Addr
}

func newSetup(opts *RoutingOptions, log func(string)) (*setup, error) {
	var names []splitdns.Rule
	for _, r := range opts.Rules {
		if a, ok := actionOf(r.Action); ok && r.Kind != "ip" {
			names = append(names, splitdns.Rule{Action: a, Kind: r.Kind, Value: r.Value})
		}
	}
	classifier, err := splitdns.NewClassifier(names)
	if err != nil {
		return nil, err
	}
	finalProxy := opts.Final == "proxy"
	router := newAndroidRouter(finalProxy, opts.MaxRoutes, log)
	endpoint, _ := netip.ParseAddr(opts.Endpoint)
	routes := splitdns.NewRouteSet(router, func(ip netip.Addr) bool { return endpoint.IsValid() && ip == endpoint.Unmap() })
	s := &setup{opts: opts, classifier: classifier, router: router, routes: routes, dns: netip.MustParseAddr(opts.DnsAddr)}

	// The servers of the key and the virtual resolver are in the tunnel whatever the rules say.
	if err := routes.Pin(splitdns.HostPrefix(s.dns), splitdns.WayTunnel); err != nil {
		return nil, err
	}
	for _, d := range splitdns.ParseAddrs(opts.TunnelDns) {
		if err := routes.Pin(splitdns.HostPrefix(d), splitdns.WayTunnel); err != nil {
			return nil, err
		}
	}
	// The rules about addresses are in force from the first packet.
	for _, r := range opts.Rules {
		if r.Kind != "ip" {
			continue
		}
		a, ok := actionOf(r.Action)
		if !ok {
			continue
		}
		p, err := netip.ParsePrefix(r.Value)
		if err != nil {
			ip, err2 := netip.ParseAddr(r.Value)
			if err2 != nil {
				return nil, fmt.Errorf("правило ip:%s: не адрес и не сеть", r.Value)
			}
			p = splitdns.HostPrefix(ip)
		}
		p = p.Masked()
		if a == splitdns.ActBlock {
			s.blocks = append(s.blocks, p)
		}
		if err := routes.Pin(p, splitdns.WayOf(a)); err != nil {
			return nil, err
		}
	}
	return s, nil
}

// InitialRoutes is the routing the first interface is built with, as JSON: what the app needs before it can start the tunnel.
func InitialRoutes(optionsJSON string) (string, error) {
	opts, err := parseOptions(optionsJSON)
	if err != nil {
		return "", err
	}
	s, err := newSetup(opts, nil)
	if err != nil {
		return "", err
	}
	return s.router.initial().key(), nil
}

// dynamicUpstream asks the servers of the physical network, whichever they are now: they change with the network.
type dynamicUpstream struct {
	servers atomic.Pointer[[]netip.Addr]
	dial    splitdns.Dialer
}

func (d *dynamicUpstream) set(list []string) {
	addrs := splitdns.ParseAddrs(list)
	d.servers.Store(&addrs)
}

func (d *dynamicUpstream) Exchange(ctx context.Context, query []byte, overTCP bool) ([]byte, error) {
	list := d.servers.Load()
	if list == nil || len(*list) == 0 {
		return nil, errors.New("нет DNS-серверов сети")
	}
	return (&splitdns.Upstream{Servers: *list, Dial: d.dial}).Exchange(ctx, query, overTCP)
}

// protectedDialer opens sockets the system lets around the VPN: the way to the physical network's resolvers.
func protectedDialer(protect func(fd int) bool) splitdns.Dialer {
	return func(ctx context.Context, network, addr string) (net.Conn, error) {
		d := net.Dialer{
			Timeout: 3 * time.Second,
			Control: func(_, _ string, c syscall.RawConn) error {
				var ok bool
				if err := c.Control(func(fd uintptr) { ok = protect(int(fd)) }); err != nil {
					return err
				}
				if !ok {
					return errors.New("система не дала исключить сокет из VPN")
				}
				return nil
			},
		}
		return d.DialContext(ctx, network, addr)
	}
}

// tunnelDialer opens ordinary sockets: they fall under the VPN's routes like any application's, so the question goes in.
func tunnelDialer(ctx context.Context, network, addr string) (net.Conn, error) {
	d := net.Dialer{Timeout: 3 * time.Second}
	return d.DialContext(ctx, network, addr)
}

// fitUDP trims an answer to what one datagram can carry through the tunnel's MTU without fragmenting: the rest of the records are
// dropped, which a resolver takes as a shorter list of addresses.
func fitUDP(answer []byte, limit int) []byte {
	if len(answer) <= limit {
		return answer
	}
	return trimAnswer(answer, limit)
}

// trimAnswer drops records from the end of a DNS answer until it fits; an answer that cannot be made to fit is sent truncated and empty.
func trimAnswer(answer []byte, limit int) []byte {
	var m dnsmessage.Message
	if err := m.Unpack(answer); err != nil {
		return answer
	}
	m.Authorities, m.Additionals = nil, nil
	for {
		out, err := m.Pack()
		if err == nil && len(out) <= limit {
			return out
		}
		if len(m.Answers) == 0 {
			m.Truncated = true
			if out, err := m.Pack(); err == nil {
				return out
			}
			return answer
		}
		m.Answers = m.Answers[:len(m.Answers)-1]
	}
}

// host is what the live routing needs of the app: Callbacks, as far as it goes.
type host interface {
	Protect(fd int32) bool
	Log(level int32, line string)
	Rebuild(routes string) int32
}

// openTun wraps a descriptor of the system's interface as the daemon's TUN device (tunnel.go sets it: only Linux has one).
var openTun func(fd int) (tun.Device, error)

// routingRun is the live part of the routing: the device that can be swapped, the DNS proxy and the router.
type routingRun struct {
	setup *setup
	swap  *swapTun
	proxy *splitdns.Proxy
	cb    host
	// direct is the upstream of the names that go around the tunnel.
	direct *dynamicUpstream
	mtu    int
	settle time.Duration
	swaps  atomic.Uint64
}

func newRoutingRun(opts *RoutingOptions, dev tun.Device, cb host) (*routingRun, error) {
	log := func(s string) { cb.Log(0, s) }
	su, err := newSetup(opts, log)
	if err != nil {
		return nil, err
	}
	mtu, err := dev.MTU()
	if err != nil || mtu < 576 {
		mtu = 1280
	}
	r := &routingRun{setup: su, swap: newSwapTun(dev), cb: cb, mtu: mtu, settle: time.Duration(opts.SettleMs) * time.Millisecond}
	r.direct = &dynamicUpstream{dial: protectedDialer(func(fd int) bool { return cb.Protect(int32(fd)) })}
	r.direct.set(opts.DirectDns)
	final := splitdns.ActProxy
	if opts.Final == "direct" {
		final = splitdns.ActDirect
	}
	r.proxy = splitdns.New(splitdns.Config{
		Final:      final,
		Classifier: su.classifier,
		Tunnel:     &splitdns.Upstream{Servers: splitdns.ParseAddrs(opts.TunnelDns), Dial: tunnelDialer},
		Direct:     r.direct,
		TunnelV6:   opts.TunnelV6,
		Routes:     su.routes,
		Logf:       func(f string, a ...any) { cb.Log(0, fmt.Sprintf(f, a...)) },
	})
	return r, nil
}

// begin turns the routing on once the daemon runs: the questions to the virtual resolver are answered here, the blocked networks
// are dropped, and a new route builds a new interface.
func (r *routingRun) begin() {
	if r == nil {
		return
	}
	r.proxy.Serve(nil, nil) // only the clock that retires routes nobody asked for lately
	r.swap.setPolicy(&policy{dns: r.setup.dns, onDNS: r.answer, block: r.setup.blocks})
	r.setup.router.start(r.rebuild, func(blocks []netip.Prefix) {
		r.swap.setPolicy(&policy{dns: r.setup.dns, onDNS: r.answer, block: blocks})
	})
}

func (r *routingRun) answer(query []byte, _ netip.AddrPort, reply func([]byte)) {
	started := time.Now()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	before := r.swaps.Load()
	out := r.proxy.Handle(ctx, query, false)
	if out == nil {
		return
	}
	fitted := fitUDP(out, r.mtu-28)
	reply(fitted)
	if r.swaps.Load() != before {
		go func() {
			for _, wait := range answerRepeats {
				time.Sleep(wait)
				reply(fitted)
			}
		}()
	}
	r.cb.Log(0, fmt.Sprintf("DNS %s: ответ %d Б за %d мс", questionName(query), len(out), time.Since(started).Milliseconds()))
}

// questionName is the name a DNS message asks about, for the journal.
func questionName(msg []byte) string {
	var m dnsmessage.Message
	if err := m.Unpack(msg); err != nil || len(m.Questions) == 0 {
		return "?"
	}
	return strings.TrimSuffix(m.Questions[0].Name.String(), ".")
}

func (r *routingRun) rebuild(spec routeSpec) error {
	fd := r.cb.Rebuild(spec.key())
	if fd < 0 {
		return errors.New("система не создала новый интерфейс")
	}
	dev, err := openTun(int(fd))
	if err != nil {
		_ = unix.Close(int(fd))
		return err
	}
	r.swap.swap(dev)
	r.swaps.Add(1)
	time.Sleep(r.settle)
	return nil
}

func (r *routingRun) close() {
	if r == nil {
		return
	}
	r.setup.router.close()
	r.proxy.Close()
}

func (r *routingRun) setDirectDns(csv string) {
	if r == nil {
		return
	}
	var list []string
	for _, s := range strings.Split(csv, ",") {
		if s = strings.TrimSpace(s); s != "" {
			list = append(list, s)
		}
	}
	r.direct.set(list)
}
