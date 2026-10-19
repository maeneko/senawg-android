package mobile

import (
	"net/netip"
	"os"
	"sync"
	"testing"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
	"golang.org/x/net/dns/dnsmessage"
)

// fakeTun is a TUN device made of two queues: what the system sends in (in) and what the engine writes out (out).
type fakeTun struct {
	in     chan []byte
	mu     sync.Mutex
	out    [][]byte
	closed chan struct{}
	once   sync.Once
}

func newFakeTun() *fakeTun { return &fakeTun{in: make(chan []byte, 16), closed: make(chan struct{})} }

func (f *fakeTun) File() *os.File           { return nil }
func (f *fakeTun) MTU() (int, error)        { return 1280, nil }
func (f *fakeTun) Name() (string, error)    { return "fake", nil }
func (f *fakeTun) Events() <-chan tun.Event { return nil }
func (f *fakeTun) BatchSize() int           { return 1 }
func (f *fakeTun) Close() error             { f.once.Do(func() { close(f.closed) }); return nil }
func (f *fakeTun) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	select {
	case p := <-f.in:
		sizes[0] = copy(bufs[0][offset:], p)
		return 1, nil
	case <-f.closed:
		return 0, os.ErrClosed
	}
}
func (f *fakeTun) Write(bufs [][]byte, offset int) (int, error) {
	select {
	case <-f.closed:
		return 0, os.ErrClosed
	default:
	}
	f.mu.Lock()
	defer f.mu.Unlock()
	for _, b := range bufs {
		f.out = append(f.out, append([]byte(nil), b[offset:]...))
	}
	return len(bufs), nil
}
func (f *fakeTun) written() [][]byte {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([][]byte(nil), f.out...)
}

func readOne(t *testing.T, s *swapTun) []byte {
	t.Helper()
	bufs := [][]byte{make([]byte, 2048)}
	sizes := []int{0}
	n, err := s.Read(bufs, sizes, 16)
	if err != nil || n != 1 {
		t.Fatalf("read: n=%d err=%v", n, err)
	}
	return bufs[0][16 : 16+sizes[0]]
}

var (
	client  = netip.MustParseAddr("10.8.1.11")
	virtual = netip.MustParseAddr("10.111.222.53")
	other   = netip.MustParseAddr("93.184.216.34")
)

func TestSwapTunPassesOrdinaryPackets(t *testing.T) {
	f := newFakeTun()
	s := newSwapTun(f)
	s.setPolicy(&policy{dns: virtual, onDNS: func([]byte, netip.AddrPort, func([]byte)) { t.Error("not a question") }})
	pkt := buildUDP(client, 4000, other, 443, []byte("quic"))
	f.in <- pkt
	if got := readOne(t, s); string(got) != string(pkt) {
		t.Fatalf("packet changed: % x", got)
	}
}

func TestSwapTunAnswersTheVirtualResolver(t *testing.T) {
	f := newFakeTun()
	s := newSwapTun(f)
	s.setPolicy(&policy{dns: virtual, onDNS: func(q []byte, from netip.AddrPort, reply func([]byte)) {
		if string(q) != "question" || from != netip.AddrPortFrom(client, 5353) {
			t.Errorf("question %q from %s", q, from)
		}
		reply([]byte("answer"))
	}})
	f.in <- buildUDP(client, 5353, virtual, 53, []byte("question"))
	f.in <- buildUDP(client, 4000, other, 443, []byte("after")) // the read that follows proves the question was not passed on
	if got := readOne(t, s); packetDst(got) != other {
		t.Fatalf("the question went on to the tunnel: %v", packetDst(got))
	}
	deadline := time.Now().Add(2 * time.Second)
	for len(f.written()) == 0 && time.Now().Before(deadline) {
		time.Sleep(5 * time.Millisecond)
	}
	out := f.written()
	if len(out) != 1 {
		t.Fatalf("answers written: %d", len(out))
	}
	ip, ok := parseIPv4(out[0])
	if !ok || ip.src != virtual || ip.dst != client || ip.proto != protoUDP {
		t.Fatalf("answer header: %+v ok=%v", ip, ok)
	}
	u, ok := parseUDP(ip.payload)
	if !ok || u.sport != 53 || u.dport != 5353 || string(u.data) != "answer" {
		t.Fatalf("answer datagram: %+v ok=%v", u, ok)
	}
	// The checksums are what a receiver checks.
	if checksum(out[0][:20]) != 0 {
		t.Error("IP header checksum")
	}
	if checksum(pseudoHeader(ip.src, ip.dst, protoUDP, len(ip.payload)), ip.payload) != 0 {
		t.Error("UDP checksum")
	}
}

func TestSwapTunResetsTCPToTheResolver(t *testing.T) {
	f := newFakeTun()
	s := newSwapTun(f)
	s.setPolicy(&policy{dns: virtual, onDNS: func([]byte, netip.AddrPort, func([]byte)) {}})
	syn := make([]byte, 20)
	syn[0], syn[12], syn[13] = 0, 5<<4, tcpSYN
	syn[0], syn[1] = 0x00, 0x00
	// source port 40000, destination 53, sequence 1000
	syn[0], syn[1], syn[2], syn[3] = 0x9c, 0x40, 0, 53
	syn[4], syn[5], syn[6], syn[7] = 0, 0, 0x03, 0xe8
	pkt := append(ipv4Header(client, virtual, protoTCP, len(syn)), syn...)
	f.in <- pkt
	f.in <- buildUDP(client, 4000, other, 443, nil)
	readOne(t, s)
	deadline := time.Now().Add(2 * time.Second)
	for len(f.written()) == 0 && time.Now().Before(deadline) {
		time.Sleep(5 * time.Millisecond)
	}
	out := f.written()
	if len(out) != 1 {
		t.Fatalf("resets written: %d", len(out))
	}
	ip, _ := parseIPv4(out[0])
	seg, ok := parseTCP(ip.payload)
	if !ok || seg.flags&tcpRST == 0 || seg.ack != 1001 || seg.sport != 53 || seg.dport != 40000 {
		t.Fatalf("reset: %+v ok=%v", seg, ok)
	}
	if checksum(pseudoHeader(ip.src, ip.dst, protoTCP, len(ip.payload)), ip.payload) != 0 {
		t.Error("TCP checksum")
	}
}

func TestSwapTunDropsBlockedNetworks(t *testing.T) {
	f := newFakeTun()
	s := newSwapTun(f)
	s.setPolicy(&policy{block: []netip.Prefix{netip.MustParsePrefix("93.184.216.0/24")}})
	f.in <- buildUDP(client, 1, other, 443, nil)
	f.in <- buildUDP(client, 2, netip.MustParseAddr("8.8.8.8"), 443, nil)
	if got := readOne(t, s); packetDst(got) != netip.MustParseAddr("8.8.8.8") {
		t.Fatalf("blocked packet came through: %v", packetDst(got))
	}
}

func TestSwapTunReadsOnAfterASwap(t *testing.T) {
	a, b := newFakeTun(), newFakeTun()
	s := newSwapTun(a)
	got := make(chan []byte, 1)
	go func() { got <- readOne(t, s) }()
	time.Sleep(50 * time.Millisecond) // the read is waiting on a
	s.swap(b)
	pkt := buildUDP(client, 1, other, 443, []byte("x"))
	b.in <- pkt
	select {
	case p := <-got:
		if string(p) != string(pkt) {
			t.Fatal("wrong packet")
		}
	case <-time.After(2 * time.Second):
		t.Fatal("the read did not move to the new device")
	}
	select {
	case <-a.closed:
	default:
		t.Fatal("the old device was not closed")
	}
	// Writes go to the new one.
	if _, err := s.Write([][]byte{make([]byte, 30)}, 10); err != nil || len(b.written()) != 1 || len(a.written()) != 0 {
		t.Fatalf("write after swap: err=%v new=%d old=%d", err, len(b.written()), len(a.written()))
	}
}

func TestSwapTunCloseEndsReads(t *testing.T) {
	f := newFakeTun()
	s := newSwapTun(f)
	errc := make(chan error, 1)
	go func() {
		_, err := s.Read([][]byte{make([]byte, 100)}, []int{0}, 0)
		errc <- err
	}()
	time.Sleep(30 * time.Millisecond)
	s.Close()
	select {
	case err := <-errc:
		if err != os.ErrClosed {
			t.Fatalf("err = %v", err)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("read did not end")
	}
}

func TestTrimAnswerFitsOrTruncates(t *testing.T) {
	name := dnsmessage.MustNewName("big.example.")
	m := dnsmessage.Message{
		Header:    dnsmessage.Header{Response: true},
		Questions: []dnsmessage.Question{{Name: name, Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET}},
	}
	for i := 0; i < 60; i++ {
		m.Answers = append(m.Answers, dnsmessage.Resource{
			Header: dnsmessage.ResourceHeader{Name: name, Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET, TTL: 60},
			Body:   &dnsmessage.AResource{A: [4]byte{1, 1, 1, byte(i)}},
		})
	}
	full, _ := m.Pack()
	out := fitUDP(full, 512)
	if len(out) > 512 || len(out) == 0 {
		t.Fatalf("len %d", len(out))
	}
	var back dnsmessage.Message
	if err := back.Unpack(out); err != nil || len(back.Answers) == 0 || len(back.Answers) >= 60 {
		t.Fatalf("answers %d err %v", len(back.Answers), err)
	}
	if got := fitUDP(full[:100], 512); len(got) != 100 {
		t.Fatal("a short answer must stay as it was")
	}
}
