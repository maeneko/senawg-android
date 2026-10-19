package mobile

import (
	"encoding/binary"
	"net/netip"
)

// What the engine needs to know about a packet read from the TUN: whether it is a DNS question for the virtual resolver,
// a TCP attempt to that resolver (answered with a reset, so a client that fell back to TCP gives up at once instead of
// waiting), or traffic to an address the rules block. Only IPv4 is looked into: the virtual resolver is an IPv4 address,
// and a block rule for an IPv6 network is checked by destination alone.

const (
	protoTCP = 6
	protoUDP = 17
)

// dst is the destination address of an IP packet; invalid when the packet is not one.
func packetDst(pkt []byte) netip.Addr {
	if len(pkt) < 1 {
		return netip.Addr{}
	}
	switch pkt[0] >> 4 {
	case 4:
		if len(pkt) < 20 {
			return netip.Addr{}
		}
		return netip.AddrFrom4([4]byte(pkt[16:20]))
	case 6:
		if len(pkt) < 40 {
			return netip.Addr{}
		}
		return netip.AddrFrom16([16]byte(pkt[24:40]))
	}
	return netip.Addr{}
}

// ipv4 is the part of an IPv4 packet the engine reads.
type ipv4 struct {
	src, dst netip.Addr
	proto    byte
	// payload is what follows the header (the whole packet, fragments aside: a fragment is never looked into).
	payload []byte
}

func parseIPv4(pkt []byte) (ipv4, bool) {
	if len(pkt) < 20 || pkt[0]>>4 != 4 {
		return ipv4{}, false
	}
	ihl := int(pkt[0]&0x0f) * 4
	total := int(binary.BigEndian.Uint16(pkt[2:4]))
	if ihl < 20 || len(pkt) < ihl || total < ihl || total > len(pkt) {
		return ipv4{}, false
	}
	// A fragment other than the first has no transport header; the first one is not reassembled here either.
	if binary.BigEndian.Uint16(pkt[6:8])&0x3fff != 0 {
		return ipv4{}, false
	}
	return ipv4{
		src:     netip.AddrFrom4([4]byte(pkt[12:16])),
		dst:     netip.AddrFrom4([4]byte(pkt[16:20])),
		proto:   pkt[9],
		payload: pkt[ihl:total],
	}, true
}

// udpDatagram is a UDP header and its data.
type udpDatagram struct {
	sport, dport uint16
	data         []byte
}

func parseUDP(payload []byte) (udpDatagram, bool) {
	if len(payload) < 8 {
		return udpDatagram{}, false
	}
	n := int(binary.BigEndian.Uint16(payload[4:6]))
	if n < 8 || n > len(payload) {
		return udpDatagram{}, false
	}
	return udpDatagram{
		sport: binary.BigEndian.Uint16(payload[0:2]),
		dport: binary.BigEndian.Uint16(payload[2:4]),
		data:  payload[8:n],
	}, true
}

// tcpSegment is what a reset needs of a TCP header.
type tcpSegment struct {
	sport, dport uint16
	seq, ack     uint32
	flags        byte
	dataLen      int
}

const (
	tcpFIN = 0x01
	tcpSYN = 0x02
	tcpRST = 0x04
	tcpACK = 0x10
)

func parseTCP(payload []byte) (tcpSegment, bool) {
	if len(payload) < 20 {
		return tcpSegment{}, false
	}
	off := int(payload[12]>>4) * 4
	if off < 20 || off > len(payload) {
		return tcpSegment{}, false
	}
	return tcpSegment{
		sport:   binary.BigEndian.Uint16(payload[0:2]),
		dport:   binary.BigEndian.Uint16(payload[2:4]),
		seq:     binary.BigEndian.Uint32(payload[4:8]),
		ack:     binary.BigEndian.Uint32(payload[8:12]),
		flags:   payload[13],
		dataLen: len(payload) - off,
	}, true
}

func checksum(parts ...[]byte) uint16 {
	var sum uint32
	var carry byte
	var have bool
	for _, p := range parts {
		for _, b := range p {
			if have {
				sum += uint32(carry)<<8 | uint32(b)
				have = false
			} else {
				carry, have = b, true
			}
		}
	}
	if have {
		sum += uint32(carry) << 8
	}
	for sum>>16 != 0 {
		sum = sum&0xffff + sum>>16
	}
	return ^uint16(sum)
}

func pseudoHeader(src, dst netip.Addr, proto byte, length int) []byte {
	h := make([]byte, 12)
	s, d := src.As4(), dst.As4()
	copy(h[0:4], s[:])
	copy(h[4:8], d[:])
	h[9] = proto
	binary.BigEndian.PutUint16(h[10:12], uint16(length))
	return h
}

func ipv4Header(src, dst netip.Addr, proto byte, payloadLen int) []byte {
	h := make([]byte, 20)
	h[0] = 0x45
	binary.BigEndian.PutUint16(h[2:4], uint16(20+payloadLen))
	h[6] = 0x40 // don't fragment
	h[8] = 64
	h[9] = proto
	s, d := src.As4(), dst.As4()
	copy(h[12:16], s[:])
	copy(h[16:20], d[:])
	binary.BigEndian.PutUint16(h[10:12], checksum(h))
	return h
}

// buildUDP is an IPv4 packet carrying data from src to dst.
func buildUDP(src netip.Addr, sport uint16, dst netip.Addr, dport uint16, data []byte) []byte {
	udp := make([]byte, 8+len(data))
	binary.BigEndian.PutUint16(udp[0:2], sport)
	binary.BigEndian.PutUint16(udp[2:4], dport)
	binary.BigEndian.PutUint16(udp[4:6], uint16(len(udp)))
	copy(udp[8:], data)
	c := checksum(pseudoHeader(src, dst, protoUDP, len(udp)), udp)
	if c == 0 {
		c = 0xffff
	}
	binary.BigEndian.PutUint16(udp[6:8], c)
	return append(ipv4Header(src, dst, protoUDP, len(udp)), udp...)
}

// buildTCPReset answers a segment the way a closed port does (RFC 9293, 3.10.7.1): a reset that the sender accepts.
func buildTCPReset(src netip.Addr, dst netip.Addr, seg tcpSegment) []byte {
	tcp := make([]byte, 20)
	// This packet goes from the address the segment was sent to, back to its sender.
	binary.BigEndian.PutUint16(tcp[0:2], seg.dport)
	binary.BigEndian.PutUint16(tcp[2:4], seg.sport)
	tcp[12] = 5 << 4
	if seg.flags&tcpACK != 0 {
		binary.BigEndian.PutUint32(tcp[4:8], seg.ack)
		tcp[13] = tcpRST
	} else {
		binary.BigEndian.PutUint32(tcp[8:12], seg.seq+uint32(seg.dataLen)+boolToU32(seg.flags&(tcpSYN|tcpFIN) != 0))
		tcp[13] = tcpRST | tcpACK
	}
	c := checksum(pseudoHeader(src, dst, protoTCP, len(tcp)), tcp)
	binary.BigEndian.PutUint16(tcp[16:18], c)
	return append(ipv4Header(src, dst, protoTCP, len(tcp)), tcp...)
}

func boolToU32(b bool) uint32 {
	if b {
		return 1
	}
	return 0
}
