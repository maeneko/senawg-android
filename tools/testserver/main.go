// testserver is a throwaway AmneziaWG server for trying the Android client without a real one: it accepts one
// generated peer, answers DNS (every name → 10.8.1.1) and HTTP inside the tunnel, and writes the client's config
// as a .conf and as a vpn:// link. Not for anything but testing.
package main

import (
	"bytes"
	"compress/zlib"
	"crypto/rand"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/netip"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun/netstack"
	"golang.org/x/crypto/curve25519"
)

var generations = map[string][][2]string{
	"wireguard": nil,
	"legacy": {{"jc", "4"}, {"jmin", "10"}, {"jmax", "50"}, {"s1", "20"}, {"s2", "30"},
		{"h1", "1234567"}, {"h2", "2345678"}, {"h3", "3456789"}, {"h4", "4567890"}},
	"2.0": {{"jc", "5"}, {"jmin", "8"}, {"jmax", "80"}, {"s1", "30"}, {"s2", "40"}, {"s3", "20"}, {"s4", "10"},
		{"h1", "100-200"}, {"h2", "300-400"}, {"h3", "500-600"}, {"h4", "700-800"}},
}

var confKeys = map[string]string{"jc": "Jc", "jmin": "Jmin", "jmax": "Jmax", "s1": "S1", "s2": "S2", "s3": "S3", "s4": "S4",
	"h1": "H1", "h2": "H2", "h3": "H3", "h4": "H4"}

func main() {
	endpoint := flag.String("endpoint", "10.0.2.2:51820", "address the client dials (10.0.2.2 is the host as the Android emulator sees it)")
	port := flag.Int("port", 51820, "UDP port to listen on")
	gen := flag.String("gen", "legacy", "protocol generation: wireguard, legacy, 2.0")
	routes := flag.String("allowed", "10.8.1.0/24", "AllowedIPs of the client config")
	out := flag.String("out", ".", "directory for client.conf and client.vpn")
	senPort := flag.Int("sen-port", 0, "also serve the master-key protocol (/sub/v1) on this TCP port; writes sen.link to -out")
	senHost := flag.String("sen-host", "10.0.2.2", "IPv4 address the sen:// link points at")
	senTLS := flag.Bool("sen-tls", false, "serve the master-key protocol over TLS with a self-signed certificate pinned in the link")
	selftest := flag.Bool("selftest", false, "connect a second device to the server over loopback, check it, and exit")
	flag.Parse()

	params, ok := generations[*gen]
	if !ok {
		log.Fatalf("unknown -gen %q", *gen)
	}

	serverPriv, serverPub := keypair()
	clientPriv, clientPub := keypair()

	tdev, tnet, err := netstack.CreateNetTUN([]netip.Addr{netip.MustParseAddr("10.8.1.1")}, nil, 1280)
	if err != nil {
		log.Fatal(err)
	}
	dev := device.NewDevice(tdev, conn.NewDefaultBind(), device.NewLogger(device.LogLevelVerbose, "server: "))

	var uapi strings.Builder
	fmt.Fprintf(&uapi, "private_key=%s\nlisten_port=%d\n", hexKey(serverPriv), *port)
	for _, kv := range params {
		fmt.Fprintf(&uapi, "%s=%s\n", kv[0], kv[1])
	}
	fmt.Fprintf(&uapi, "public_key=%s\nreplace_allowed_ips=true\nallowed_ip=10.8.1.2/32\n", hexKey(clientPub))
	if err := dev.IpcSet(uapi.String()); err != nil {
		log.Fatal(err)
	}
	if err := dev.Up(); err != nil {
		log.Fatal(err)
	}

	if *senPort > 0 {
		startSen(dev, serverPub, *endpoint, *gen, params, *senHost, *senPort, *senTLS, *out)
	}
	go serveHTTP(tnet)
	go serveDNS(tnet)

	conf := clientConf(clientPriv, serverPub, *endpoint, *routes, params)
	writeClient(*out, conf, *endpoint, *gen)
	if *selftest {
		if err := selfTest(*port, clientPriv, serverPub, clientPub, params); err != nil {
			log.Fatalf("selftest FAILED: %v", err)
		}
		os.Exit(0)
	}
	log.Printf("listening on udp/%d, generation %s; client config in %s", *port, *gen, *out)

	for range time.Tick(5 * time.Second) {
		s, _ := dev.IpcGet()
		var rx, tx, hs string
		for _, l := range strings.Split(s, "\n") {
			switch {
			case strings.HasPrefix(l, "rx_bytes="):
				rx = l[9:]
			case strings.HasPrefix(l, "tx_bytes="):
				tx = l[9:]
			case strings.HasPrefix(l, "last_handshake_time_sec="):
				hs = l[24:]
			}
		}
		log.Printf("peer: handshake=%s rx=%s tx=%s", hs, rx, tx)
	}
}

func keypair() (priv, pub [32]byte) {
	if _, err := rand.Read(priv[:]); err != nil {
		log.Fatal(err)
	}
	priv[0] &= 248
	priv[31] = (priv[31] & 127) | 64
	p, err := curve25519.X25519(priv[:], curve25519.Basepoint)
	if err != nil {
		log.Fatal(err)
	}
	copy(pub[:], p)
	return
}

func hexKey(k [32]byte) string { return hex.EncodeToString(k[:]) }
func b64Key(k [32]byte) string { return base64.StdEncoding.EncodeToString(k[:]) }

func clientConf(priv, serverPub [32]byte, endpoint, routes string, params [][2]string) string {
	var b strings.Builder
	b.WriteString("[Interface]\nAddress = 10.8.1.2/32\nDNS = $PRIMARY_DNS\n")
	fmt.Fprintf(&b, "PrivateKey = %s\n", b64Key(priv))
	for _, kv := range params {
		fmt.Fprintf(&b, "%s = %s\n", confKeys[kv[0]], kv[1])
	}
	fmt.Fprintf(&b, "\n[Peer]\nPublicKey = %s\nAllowedIPs = %s\nEndpoint = %s\nPersistentKeepalive = 25\n", b64Key(serverPub), routes, endpoint)
	return b.String()
}

// writeClient writes client.conf and client.vpn (the Amnezia link: base64url of a 4-byte length and a zlib stream).
func writeClient(dir, conf, endpoint, gen string) {
	if err := os.MkdirAll(dir, 0o755); err != nil {
		log.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "client.conf"), []byte(strings.ReplaceAll(conf, "$PRIMARY_DNS", "10.8.1.1")), 0o600); err != nil {
		log.Fatal(err)
	}
	inner, _ := json.Marshal(map[string]any{"config": conf, "mtu": "1280"})
	root, _ := json.Marshal(map[string]any{
		"hostName": strings.Split(endpoint, ":")[0], "description": "Тестовый сервер (" + gen + ")",
		"dns1": "10.8.1.1", "dns2": "", "defaultContainer": "amnezia-awg",
		"containers": []any{map[string]any{"container": "amnezia-awg", "awg": map[string]any{"last_config": string(inner)}}},
	})
	var z bytes.Buffer
	var n [4]byte
	binary.BigEndian.PutUint32(n[:], uint32(len(root)))
	z.Write(n[:])
	w := zlib.NewWriter(&z)
	w.Write(root)
	w.Close()
	link := "vpn://" + base64.RawURLEncoding.EncodeToString(z.Bytes())
	if err := os.WriteFile(filepath.Join(dir, "client.vpn"), []byte(link+"\n"), 0o600); err != nil {
		log.Fatal(err)
	}
}

func serveHTTP(tnet *netstack.Net) {
	l, err := tnet.ListenTCP(&net.TCPAddr{Port: 80})
	if err != nil {
		log.Fatal(err)
	}
	log.Fatal(http.Serve(l, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		log.Printf("http: %s %s from %s", r.Method, r.URL.Path, r.RemoteAddr)
		fmt.Fprintln(w, "senawg testserver ok")
	})))
}

// serveDNS answers every A query with 10.8.1.1: enough for the client's DNS probes.
func serveDNS(tnet *netstack.Net) {
	pc, err := tnet.ListenUDP(&net.UDPAddr{Port: 53})
	if err != nil {
		log.Fatal(err)
	}
	buf := make([]byte, 1500)
	for {
		n, from, err := pc.ReadFrom(buf)
		if err != nil {
			log.Fatal(err)
		}
		if n < 12 {
			continue
		}
		q := buf[:n]
		// The question ends after the name's zero label plus type and class.
		i := 12
		for i < n && q[i] != 0 {
			i += int(q[i]) + 1
		}
		end := i + 5
		if end > n {
			continue
		}
		resp := append([]byte{}, q[:end]...)
		resp[2], resp[3] = 0x81, 0x80 // response, recursion available, no error
		resp[6], resp[7] = 0, 1       // one answer
		resp[8], resp[9], resp[10], resp[11] = 0, 0, 0, 0
		resp = append(resp, 0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 10, 8, 1, 1)
		if _, err := pc.WriteTo(resp, from); err != nil {
			log.Printf("dns: %v", err)
		}
		log.Printf("dns: %d-byte query from %s", n, from)
	}
}
