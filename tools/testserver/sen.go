package main

import (
	"crypto/ecdsa"
	"crypto/ed25519"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"hash/crc32"
	"io"
	"log"
	"math/big"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/device"
)

// A throwaway server of the master-key protocol (/sub/v1, docs/sen-link.md in the forgetting repo): it registers
// devices, gives each a peer on the AWG server above, signs its answers and checks the devices' signatures. The
// /ctl/ routes (unsigned, for the tester) change what it says: a new revision, a rekey request, a revoked device.

type senDevice struct {
	id       int
	authPub  ed25519.PublicKey
	wgPub    [32]byte
	name     string
	platform string
	version  string
	lastTs   int64
	seen     int64
	created  int64
}

type senServer struct {
	mu      sync.Mutex
	dev     *device.Device
	signKey ed25519.PrivateKey
	secret  []byte
	pub     [32]byte
	// What the config says about the AWG server.
	endpoint string
	params   [][2]string
	gen      string

	rev     int
	names   []string
	limit   int
	next    int
	devices map[int]*senDevice
	gone    map[int]bool
	rekey   map[int]bool
}

func startSen(dev *device.Device, serverPub [32]byte, endpoint, gen string, params [][2]string, host string, port int, useTLS bool, out string) {
	_, signKey, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		log.Fatal(err)
	}
	s := &senServer{
		dev: dev, signKey: signKey, secret: make([]byte, 16), pub: serverPub, endpoint: endpoint, params: params, gen: gen,
		rev: 1, names: []string{"Тест"}, limit: 3, next: 1, devices: map[int]*senDevice{}, gone: map[int]bool{}, rekey: map[int]bool{},
	}
	rand.Read(s.secret)

	var pin []byte
	var cert tls.Certificate
	if useTLS {
		cert, pin = selfSigned()
	}
	os.MkdirAll(out, 0o755)
	link := s.link(host, port, pin)
	if err := os.WriteFile(filepath.Join(out, "sen.link"), []byte(link+"\n"), 0o600); err != nil {
		log.Fatal(err)
	}

	mux := http.NewServeMux()
	mux.HandleFunc("/sub/v1/", s.handle)
	mux.HandleFunc("/ctl/", s.control)
	srv := &http.Server{Handler: mux}
	l, err := net.Listen("tcp", fmt.Sprintf(":%d", port))
	if err != nil {
		log.Fatal(err)
	}
	if useTLS {
		l = tls.NewListener(l, &tls.Config{Certificates: []tls.Certificate{cert}})
	}
	log.Printf("sen: listening on tcp/%d (tls=%v), link in %s", port, useTLS, filepath.Join(out, "sen.link"))
	go func() { log.Fatal(srv.Serve(l)) }()
}

func selfSigned() (tls.Certificate, []byte) {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		log.Fatal(err)
	}
	tpl := &x509.Certificate{
		SerialNumber: big.NewInt(1), Subject: pkix.Name{CommonName: "senawg-test"},
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().Add(24 * 365 * time.Hour),
		KeyUsage: x509.KeyUsageDigitalSignature, ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
	}
	der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
	if err != nil {
		log.Fatal(err)
	}
	spki, _ := x509.MarshalPKIXPublicKey(&key.PublicKey)
	sum := sha256.Sum256(spki)
	return tls.Certificate{Certificate: [][]byte{der}, PrivateKey: key}, sum[:]
}

// link builds the sen:// link (version 1; one IPv4 address).
func (s *senServer) link(host string, port int, pin []byte) string {
	ip := net.ParseIP(host).To4()
	if ip == nil {
		log.Fatalf("-sen-host must be an IPv4 address, got %q", host)
	}
	flags := byte(0)
	if pin != nil {
		flags = 1
	}
	b := []byte{1, flags, 1, 4}
	b = append(b, ip...)
	b = binary.BigEndian.AppendUint16(b, uint16(port))
	b = append(b, s.secret...)
	b = append(b, s.signKey.Public().(ed25519.PublicKey)...)
	if pin != nil {
		b = append(b, pin...)
	}
	name := "Тест"
	b = append(b, byte(len(name)))
	b = append(b, name...)
	b = binary.BigEndian.AppendUint32(b, crc32.ChecksumIEEE(b))
	return "sen://" + base64.RawURLEncoding.EncodeToString(b)
}

func (s *senServer) config(d *senDevice) map[string]any {
	servers := []any{}
	for i, name := range s.names {
		awg := map[string]string{}
		for _, kv := range s.params {
			awg[confKeys[kv[0]]] = kv[1]
		}
		servers = append(servers, map[string]any{
			"id": i, "name": name, "endpoint": s.endpoint, "server_pub": b64Key(s.pub), "psk": "",
			"address": fmt.Sprintf("10.8.1.%d/32", 10+d.id), "dns": []string{"10.8.1.1"}, "keepalive": "25", "mtu": 1280,
			"gen": s.gen, "awg": awg,
		})
	}
	cfg := map[string]any{"rev": strconv.Itoa(s.rev), "endpoints": []string{}, "servers": servers}
	if s.rekey[d.id] {
		cfg["rekey"] = true
	}
	return cfg
}

func (s *senServer) reply(w http.ResponseWriter, r *http.Request, status int, payload map[string]any) {
	body := map[string]any{}
	if v, err := strconv.ParseInt(r.Header.Get("X-Sen-Device"), 10, 64); err == nil {
		body["device"] = v
	}
	if v, err := strconv.ParseInt(r.Header.Get("X-Sen-Ts"), 10, 64); err == nil {
		body["ts"] = v
	}
	for k, v := range payload {
		body[k] = v
	}
	text, _ := json.Marshal(body)
	sig := ed25519.Sign(s.signKey, text)
	out, _ := json.Marshal(map[string]string{"body": string(text), "sig": base64.RawURLEncoding.EncodeToString(sig)})
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	w.Write(out)
}

func (s *senServer) fail(w http.ResponseWriter, r *http.Request, status int, code string) {
	log.Printf("sen: %s %s -> %d %s", r.Method, r.URL.Path, status, code)
	s.reply(w, r, status, map[string]any{"error": code})
}

func sigString(method, path string, ts int64, body []byte) []byte {
	sum := sha256.Sum256(body)
	return []byte(fmt.Sprintf("%s\n%s\n%d\n%s", strings.ToUpper(method), path, ts, hex.EncodeToString(sum[:])))
}

func (s *senServer) handle(w http.ResponseWriter, r *http.Request) {
	body, _ := io.ReadAll(io.LimitReader(r.Body, 4096))
	s.mu.Lock()
	defer s.mu.Unlock()
	var in map[string]any
	if len(body) > 0 {
		json.Unmarshal(body, &in)
	}
	str := func(k string) string { v, _ := in[k].(string); return v }
	secretOK := str("sub") == base64.RawURLEncoding.EncodeToString(s.secret)
	log.Printf("sen: %s %s device=%q", r.Method, r.URL.Path, r.Header.Get("X-Sen-Device"))

	switch r.URL.Path {
	case "/sub/v1/peek":
		if !secretOK {
			s.fail(w, r, 404, "not_found")
			return
		}
		s.reply(w, r, 200, map[string]any{"devices": len(s.devices), "device_limit": s.limit})
		return
	case "/sub/v1/register":
		if !secretOK {
			s.fail(w, r, 404, "not_found")
			return
		}
		authPub, err := base64.RawURLEncoding.DecodeString(str("auth_pub"))
		wgPub, err2 := base64.StdEncoding.DecodeString(str("pub_key"))
		ts, _ := strconv.ParseInt(r.Header.Get("X-Sen-Ts"), 10, 64)
		sig, _ := base64.RawURLEncoding.DecodeString(r.Header.Get("X-Sen-Sig"))
		if err != nil || err2 != nil || len(authPub) != 32 || len(wgPub) != 32 || !ed25519.Verify(authPub, sigString(r.Method, r.URL.Path, ts, body), sig) {
			s.fail(w, r, 401, "unauthorized")
			return
		}
		if len(s.devices) >= s.limit {
			s.fail(w, r, 403, "device_limit")
			return
		}
		d := &senDevice{id: s.next, authPub: authPub, name: str("device_name"), platform: str("platform"), version: str("version"), lastTs: ts, created: time.Now().Unix()}
		copy(d.wgPub[:], wgPub)
		s.next++
		s.devices[d.id] = d
		s.peer(d, nil)
		s.reply(w, r, 200, map[string]any{"device": d.id, "devices": len(s.devices), "device_limit": s.limit, "config": s.config(d)})
		return
	}

	id, _ := strconv.Atoi(r.Header.Get("X-Sen-Device"))
	if s.gone[id] {
		s.fail(w, r, 410, "revoked")
		return
	}
	d := s.devices[id]
	ts, _ := strconv.ParseInt(r.Header.Get("X-Sen-Ts"), 10, 64)
	sig, _ := base64.RawURLEncoding.DecodeString(r.Header.Get("X-Sen-Sig"))
	if d == nil || !ed25519.Verify(d.authPub, sigString(r.Method, r.URL.Path, ts, body), sig) || ts <= d.lastTs || ts < time.Now().Unix()-300 || ts > time.Now().Unix()+300 {
		s.fail(w, r, 401, "unauthorized")
		return
	}
	d.lastTs = ts
	d.seen = time.Now().Unix()

	switch r.Method + " " + r.URL.Path {
	case "GET /sub/v1/config":
		s.reply(w, r, 200, map[string]any{"config": s.config(d)})
	case "POST /sub/v1/rekey":
		wgPub, err := base64.StdEncoding.DecodeString(str("pub_key"))
		if err != nil || len(wgPub) != 32 {
			s.fail(w, r, 400, "bad_request")
			return
		}
		old := d.wgPub
		copy(d.wgPub[:], wgPub)
		s.peer(d, &old)
		delete(s.rekey, d.id)
		s.reply(w, r, 200, map[string]any{"config": s.config(d)})
	case "GET /sub/v1/devices":
		ids := []int{}
		for k := range s.devices {
			ids = append(ids, k)
		}
		sort.Ints(ids)
		list := []any{}
		for _, k := range ids {
			x := s.devices[k]
			var seen any
			if x.seen > 0 {
				seen = x.seen
			}
			list = append(list, map[string]any{"id": x.id, "name": x.name, "platform": x.platform, "version": x.version, "created_at": x.created, "last_seen": seen, "current": x.id == id})
		}
		s.reply(w, r, 200, map[string]any{"device_limit": s.limit, "devices": list})
	case "DELETE /sub/v1/device":
		s.unpeer(d)
		delete(s.devices, id)
		s.reply(w, r, 200, map[string]any{"ok": true})
	default:
		s.fail(w, r, 404, "not_found")
	}
}

// peer lays the device's WireGuard key on the AWG server, taking the old one off.
func (s *senServer) peer(d *senDevice, old *[32]byte) {
	var b strings.Builder
	if old != nil {
		fmt.Fprintf(&b, "public_key=%s\nremove=true\n", hexKey(*old))
	}
	fmt.Fprintf(&b, "public_key=%s\nreplace_allowed_ips=true\nallowed_ip=10.8.1.%d/32\n", hexKey(d.wgPub), 10+d.id)
	if err := s.dev.IpcSet(b.String()); err != nil {
		log.Printf("sen: peer: %v", err)
	}
}

func (s *senServer) unpeer(d *senDevice) {
	if err := s.dev.IpcSet(fmt.Sprintf("public_key=%s\nremove=true\n", hexKey(d.wgPub))); err != nil {
		log.Printf("sen: unpeer: %v", err)
	}
}

// control: /ctl/bump?name=… (new revision, optionally renamed servers: name=A,B), /ctl/rekey?device=N,
// /ctl/revoke?device=N (410 from now on, peer removed), /ctl/limit?n=N, /ctl/state.
func (s *senServer) control(w http.ResponseWriter, r *http.Request) {
	s.mu.Lock()
	defer s.mu.Unlock()
	q, _ := url.ParseQuery(r.URL.RawQuery)
	n, _ := strconv.Atoi(q.Get("device"))
	switch r.URL.Path {
	case "/ctl/bump":
		s.rev++
		if v := q.Get("name"); v != "" {
			s.names = strings.Split(v, ",")
		}
	case "/ctl/rekey":
		s.rekey[n] = true
	case "/ctl/revoke":
		if d := s.devices[n]; d != nil {
			s.unpeer(d)
			delete(s.devices, n)
		}
		s.gone[n] = true
	case "/ctl/limit":
		s.limit, _ = strconv.Atoi(q.Get("n"))
	}
	ids := []int{}
	for k := range s.devices {
		ids = append(ids, k)
	}
	sort.Ints(ids)
	out, _ := json.Marshal(map[string]any{"rev": s.rev, "names": s.names, "limit": s.limit, "devices": ids, "gone": s.gone, "rekey": s.rekey})
	w.Write(append(out, '\n'))
}
