package mobile

import (
	"context"
	"net/netip"
	"strings"
	"sync"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"

	"senawg-engine/splitdns"
)

func optionsJSON(final string, rules string) string {
	return `{"final":"` + final + `","rules":` + rules + `,"dnsAddr":"10.111.222.53","tunnelDns":["10.8.1.1"],"directDns":["192.168.1.1"],"endpoint":"203.0.113.7"}`
}

func TestInitialRoutesFinalProxy(t *testing.T) {
	out, err := InitialRoutes(optionsJSON("proxy", `[
		{"action":"direct","kind":"ip","value":"192.168.0.0/16"},
		{"action":"direct","kind":"ip","value":"10.0.0.0/8"},
		{"action":"block","kind":"ip","value":"203.0.113.0/24"},
		{"action":"direct","kind":"suffix","value":"ozon.ru"}]`))
	if err != nil {
		t.Fatal(err)
	}
	spec, _ := parseSpec(out)
	if !spec.Full {
		t.Fatal("a default of «through the VPN» is a full tunnel")
	}
	if strings.Join(spec.Exclude, " ") != "10.0.0.0/8 192.168.0.0/16" {
		t.Fatalf("exclude: %v", spec.Exclude)
	}
	// The key's resolver and the virtual one sit inside the excluded 10/8: they need routes of their own.
	if strings.Join(spec.Include, " ") != "10.111.222.53/32 10.8.1.1/32" && strings.Join(spec.Include, " ") != "10.8.1.1/32 10.111.222.53/32" {
		t.Fatalf("include: %v", spec.Include)
	}
}

func TestInitialRoutesFinalDirect(t *testing.T) {
	out, err := InitialRoutes(optionsJSON("direct", `[
		{"action":"proxy","kind":"ip","value":"203.0.113.0/24"},
		{"action":"block","kind":"ip","value":"198.51.100.7"},
		{"action":"direct","kind":"ip","value":"10.0.0.0/8"}]`))
	if err != nil {
		t.Fatal(err)
	}
	spec, _ := parseSpec(out)
	if spec.Full || len(spec.Exclude) != 0 {
		t.Fatalf("only what the rules name goes in: %+v", spec)
	}
	want := map[string]bool{"203.0.113.0/24": true, "198.51.100.7/32": true, "10.111.222.53/32": true, "10.8.1.1/32": true}
	if len(spec.Include) != len(want) {
		t.Fatalf("include: %v", spec.Include)
	}
	for _, p := range spec.Include {
		if !want[p] {
			t.Fatalf("unexpected %s in %v", p, spec.Include)
		}
	}
}

func TestEmptyListsAreNotNull(t *testing.T) {
	if got := (routeSpec{Full: true}).key(); got != `{"full":true,"include":[],"exclude":[]}` {
		t.Fatal(got)
	}
}

func TestOptionsAreChecked(t *testing.T) {
	for _, bad := range []string{
		`{}`, `{"final":"x","dnsAddr":"10.0.0.1"}`, `{"final":"proxy","dnsAddr":"nope"}`, `{"final":"proxy","dnsAddr":"fd00::1"}`, `not json`,
		`{"final":"proxy","dnsAddr":"10.0.0.1","rules":[{"action":"direct","kind":"regex","value":"("}]}`,
	} {
		if _, err := InitialRoutes(bad); err == nil {
			t.Errorf("%s was accepted", bad)
		}
	}
}

// fixedUpstream answers every A question with one address.
type fixedUpstream struct {
	ip  [4]byte
	mu  sync.Mutex
	got []string
}

func (f *fixedUpstream) Exchange(_ context.Context, query []byte, _ bool) ([]byte, error) {
	var q dnsmessage.Message
	if err := q.Unpack(query); err != nil {
		return nil, err
	}
	f.mu.Lock()
	f.got = append(f.got, q.Questions[0].Name.String())
	f.mu.Unlock()
	q.Response = true
	q.Answers = []dnsmessage.Resource{{
		Header: dnsmessage.ResourceHeader{Name: q.Questions[0].Name, Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET, TTL: 60},
		Body:   &dnsmessage.AResource{A: f.ip},
	}}
	return q.Pack()
}

func question(id uint16, name string) []byte {
	m := dnsmessage.Message{
		Header:    dnsmessage.Header{ID: id, RecursionDesired: true},
		Questions: []dnsmessage.Question{{Name: dnsmessage.MustNewName(name), Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET}},
	}
	b, _ := m.Pack()
	return b
}

// A route for the address of a listed name is in the interface before the answer reaches the system.
func TestRouteIsInPlaceBeforeTheAnswer(t *testing.T) {
	opts, err := parseOptions(optionsJSON("proxy", `[{"action":"direct","kind":"suffix","value":"ozon.ru"}]`))
	if err != nil {
		t.Fatal(err)
	}
	su, err := newSetup(opts, func(string) {})
	if err != nil {
		t.Fatal(err)
	}
	first, second := newFakeTun(), newFakeTun()
	swap := newSwapTun(first)
	var order []string
	var mu sync.Mutex
	note := func(s string) { mu.Lock(); order = append(order, s); mu.Unlock() }
	var specs []routeSpec
	su.router.start(func(spec routeSpec) error {
		note("rebuild")
		mu.Lock()
		specs = append(specs, spec)
		mu.Unlock()
		swap.swap(second)
		return nil
	}, nil)
	defer su.router.close()

	tunnelUp, directUp := &fixedUpstream{ip: [4]byte{1, 1, 1, 1}}, &fixedUpstream{ip: [4]byte{93, 184, 216, 34}}
	proxy := splitdns.New(splitdns.Config{
		Final: splitdns.ActProxy, Classifier: su.classifier, Tunnel: tunnelUp, Direct: directUp, TunnelV6: true, Routes: su.routes,
	})
	defer proxy.Close()
	swap.setPolicy(&policy{dns: su.dns, onDNS: func(q []byte, _ netip.AddrPort, reply func([]byte)) {
		out := proxy.Handle(context.Background(), q, false)
		note("answer")
		reply(out)
	}})

	// The system's question arrives through the interface; the engine's answer must come out of the new one.
	first.in <- buildUDP(client, 5353, virtual, 53, question(7, "www.ozon.ru."))
	defer swap.Close()
	go swap.Read([][]byte{make([]byte, 2048)}, []int{0}, 16) // the daemon's reader is what pulls the question out of the device
	deadline := time.Now().Add(3 * time.Second)
	for len(second.written()) == 0 && time.Now().Before(deadline) {
		time.Sleep(5 * time.Millisecond)
	}
	mu.Lock()
	defer mu.Unlock()
	if strings.Join(order, ",") != "rebuild,answer" {
		t.Fatalf("order: %v", order)
	}
	if len(specs) != 1 || !specs[0].Full || strings.Join(specs[0].Exclude, " ") != "93.184.216.34/32" {
		t.Fatalf("specs: %+v", specs)
	}
	if len(directUp.got) != 1 || len(tunnelUp.got) != 0 {
		t.Fatalf("a direct name must be asked of the direct resolver: direct=%v tunnel=%v", directUp.got, tunnelUp.got)
	}
	if len(second.written()) != 1 {
		t.Fatalf("the answer must leave through the new interface (written %d, old %d)", len(second.written()), len(first.written()))
	}
}

func TestBurstOfRoutesIsOneRebuild(t *testing.T) {
	r := newAndroidRouter(true, 100, nil)
	var mu sync.Mutex
	var specs []routeSpec
	r.start(func(s routeSpec) error {
		mu.Lock()
		specs = append(specs, s)
		mu.Unlock()
		time.Sleep(10 * time.Millisecond)
		return nil
	}, nil)
	defer r.close()
	var wg sync.WaitGroup
	for i := 0; i < 20; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			ip := netip.AddrFrom4([4]byte{93, 184, 216, byte(i)})
			if err := r.Route(splitdns.HostPrefix(ip), splitdns.WayDirect); err != nil {
				t.Error(err)
			}
		}(i)
	}
	wg.Wait()
	mu.Lock()
	defer mu.Unlock()
	if len(specs) == 0 || len(specs) > 4 {
		t.Fatalf("rebuilds: %d", len(specs))
	}
	if last := specs[len(specs)-1]; len(last.Exclude) != 20 {
		t.Fatalf("the last interface excludes %d addresses, want 20", len(last.Exclude))
	}
}

func TestRouteCapAndRedundantRoutes(t *testing.T) {
	r := newAndroidRouter(true, 2, nil)
	r.start(func(routeSpec) error { return nil }, nil)
	defer r.close()
	for i := 0; i < 2; i++ {
		if err := r.Route(splitdns.HostPrefix(netip.AddrFrom4([4]byte{9, 9, 9, byte(i)})), splitdns.WayDirect); err != nil {
			t.Fatal(err)
		}
	}
	if err := r.Route(splitdns.HostPrefix(netip.MustParseAddr("9.9.9.9")), splitdns.WayDirect); err == nil {
		t.Fatal("the cap was not enforced")
	}
	// An address that goes through the tunnel when everything does needs no route of its own.
	if err := r.Route(splitdns.HostPrefix(netip.MustParseAddr("8.8.8.8")), splitdns.WayTunnel); err != nil {
		t.Fatal(err)
	}
}

func TestFinalDirectRoutesTunnelNames(t *testing.T) {
	r := newAndroidRouter(false, 100, nil)
	var got routeSpec
	r.start(func(s routeSpec) error { got = s; return nil }, nil)
	defer r.close()
	if err := r.Route(splitdns.HostPrefix(netip.MustParseAddr("151.101.1.1")), splitdns.WayTunnel); err != nil {
		t.Fatal(err)
	}
	if got.Full || strings.Join(got.Include, " ") != "151.101.1.1/32" {
		t.Fatalf("spec: %+v", got)
	}
}
