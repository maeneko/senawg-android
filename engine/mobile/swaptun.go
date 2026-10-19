package mobile

import (
	"net/netip"
	"os"
	"sync"
	"sync/atomic"

	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
)

// policy is what swapTun does with the packets the system sends into the tunnel. It is replaced as a whole, never edited.
type policy struct {
	// dns is the virtual resolver the system is pointed at: a question to it is answered here, not carried to the server.
	dns netip.Addr
	// onDNS answers one question; reply sends the answer back (it may be called from another goroutine, once).
	onDNS func(query []byte, client netip.AddrPort, reply func([]byte))
	// block lists the networks whose packets are dropped: the «Блокировать» rules for addresses.
	block []netip.Prefix
}

func (p *policy) blocked(dst netip.Addr) bool {
	for _, n := range p.block {
		if n.Contains(dst) {
			return true
		}
	}
	return false
}

// swapTun is the TUN device the daemon reads, with three differences from a plain one:
//   - the descriptor behind it can be replaced while the daemon runs (the app builds a new interface with other routes, and
//     the traffic goes on, with no moment where it is neither in the tunnel nor out of it);
//   - the packets to the virtual resolver never leave: the engine answers them from its own DNS proxy;
//   - the packets to a blocked network are dropped.
type swapTun struct {
	mu     sync.RWMutex
	cur    tun.Device
	gen    uint64
	closed bool
	events chan tun.Event

	pol atomic.Pointer[policy]
	// sem bounds the questions in flight: a flood of queries must not become a flood of goroutines.
	sem chan struct{}
}

func newSwapTun(dev tun.Device) *swapTun {
	s := &swapTun{cur: dev, events: make(chan tun.Event, 1), sem: make(chan struct{}, 64)}
	s.pol.Store(&policy{})
	return s
}

func (s *swapTun) setPolicy(p *policy) { s.pol.Store(p) }

func (s *swapTun) policy() *policy { return s.pol.Load() }

// swap puts dev in place of the current device and closes the old one, which wakes the read that was waiting on it.
func (s *swapTun) swap(dev tun.Device) {
	s.mu.Lock()
	if s.closed {
		s.mu.Unlock()
		_ = dev.Close()
		return
	}
	old := s.cur
	s.cur = dev
	s.gen++
	s.mu.Unlock()
	_ = old.Close()
}

func (s *swapTun) current() (tun.Device, uint64, bool) {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return s.cur, s.gen, s.closed
}

func (s *swapTun) File() *os.File {
	d, _, _ := s.current()
	return d.File()
}

func (s *swapTun) MTU() (int, error) {
	d, _, _ := s.current()
	return d.MTU()
}

func (s *swapTun) Name() (string, error) {
	d, _, _ := s.current()
	return d.Name()
}

func (s *swapTun) Events() <-chan tun.Event { return s.events }

func (s *swapTun) BatchSize() int {
	d, _, _ := s.current()
	return d.BatchSize()
}

func (s *swapTun) Close() error {
	s.mu.Lock()
	if s.closed {
		s.mu.Unlock()
		return nil
	}
	s.closed = true
	d := s.cur
	s.mu.Unlock()
	close(s.events)
	return d.Close()
}

// Read returns the packets that are for the tunnel. A read cut short by a swap goes on at the new device.
func (s *swapTun) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	for {
		d, gen, closed := s.current()
		if closed {
			return 0, os.ErrClosed
		}
		n, err := d.Read(bufs, sizes, offset)
		if err != nil {
			if _, now, closed := s.current(); now != gen && !closed {
				continue
			}
			return 0, err
		}
		if kept := s.filter(bufs, sizes, offset, n); kept > 0 {
			return kept, nil
		}
	}
}

// filter takes the packets the engine handles itself out of the n just read and returns how many are left, in front.
func (s *swapTun) filter(bufs [][]byte, sizes []int, offset, n int) int {
	pol := s.pol.Load()
	if pol.dns.IsValid() == false && len(pol.block) == 0 {
		return n
	}
	kept := 0
	for i := 0; i < n; i++ {
		pkt := bufs[i][offset : offset+sizes[i]]
		if s.handled(pol, pkt) {
			continue
		}
		if kept != i {
			bufs[kept], bufs[i] = bufs[i], bufs[kept]
			sizes[kept] = sizes[i]
		}
		kept++
	}
	return kept
}

func (s *swapTun) handled(pol *policy, pkt []byte) bool {
	dst := packetDst(pkt)
	if !dst.IsValid() {
		return false
	}
	if pol.dns.IsValid() && dst == pol.dns {
		ip, ok := parseIPv4(pkt)
		if !ok {
			return true // the resolver speaks nothing but whole IPv4 datagrams
		}
		switch ip.proto {
		case protoUDP:
			if u, ok := parseUDP(ip.payload); ok && u.dport == 53 && pol.onDNS != nil {
				s.question(pol, ip, u)
			}
		case protoTCP:
			if seg, ok := parseTCP(ip.payload); ok && seg.flags&tcpRST == 0 {
				s.inject(buildTCPReset(ip.dst, ip.src, seg))
			}
		}
		return true
	}
	return pol.blocked(dst)
}

// question answers one DNS query on a goroutine of its own.
func (s *swapTun) question(pol *policy, ip ipv4, u udpDatagram) {
	select {
	case s.sem <- struct{}{}:
	default:
		return // overloaded: the client asks again
	}
	query := append([]byte(nil), u.data...)
	client := netip.AddrPortFrom(ip.src, u.sport)
	server := ip.dst
	go func() {
		defer func() { <-s.sem }()
		pol.onDNS(query, client, func(answer []byte) {
			s.inject(buildUDP(server, 53, client.Addr(), client.Port(), answer))
		})
	}()
}

// inject puts a packet into the tunnel's interface, towards the system: the engine's own answers.
func (s *swapTun) inject(pkt []byte) {
	for {
		d, gen, closed := s.current()
		if closed {
			return
		}
		_, err := d.Write([][]byte{pkt}, 0)
		if err == nil {
			return
		}
		if _, now, _ := s.current(); now == gen {
			return // not a swap: the packet is lost, as any packet may be
		}
	}
}

// Write carries the packets the daemon decrypted to the system; one cut short by a swap is written again to the new device.
func (s *swapTun) Write(bufs [][]byte, offset int) (int, error) {
	for {
		d, gen, closed := s.current()
		if closed {
			return 0, os.ErrClosed
		}
		n, err := d.Write(bufs, offset)
		if err != nil {
			if _, now, closed := s.current(); now != gen && !closed {
				continue
			}
		}
		return n, err
	}
}
