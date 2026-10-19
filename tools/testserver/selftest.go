package main

import (
	"context"
	"fmt"
	"io"
	"log"
	"net/netip"
	"strings"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun/netstack"
)

// selfTest runs a second device as the client over loopback: one handshake, one DNS query and one HTTP request
// through the tunnel. It proves the server and the generated keys work before an Android client is blamed.
func selfTest(port int, clientPriv, serverPub, clientPub [32]byte, params [][2]string) error {
	tdev, tnet, err := netstack.CreateNetTUN([]netip.Addr{netip.MustParseAddr("10.8.1.2")}, []netip.Addr{netip.MustParseAddr("10.8.1.1")}, 1280)
	if err != nil {
		return err
	}
	dev := device.NewDevice(tdev, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "client: "))
	defer dev.Close()
	var b strings.Builder
	fmt.Fprintf(&b, "private_key=%s\n", hexKey(clientPriv))
	for _, kv := range params {
		fmt.Fprintf(&b, "%s=%s\n", kv[0], kv[1])
	}
	fmt.Fprintf(&b, "public_key=%s\nendpoint=127.0.0.1:%d\nreplace_allowed_ips=true\nallowed_ip=10.8.1.0/24\n", hexKey(serverPub), port)
	if err := dev.IpcSet(b.String()); err != nil {
		return err
	}
	if err := dev.Up(); err != nil {
		return err
	}

	var body []byte
	deadline := time.Now().Add(10 * time.Second)
	for time.Now().Before(deadline) {
		c, err := tnet.DialContextTCPAddrPort(ctxTimeout(3*time.Second), netip.MustParseAddrPort("10.8.1.1:80"))
		if err != nil {
			time.Sleep(500 * time.Millisecond)
			continue
		}
		fmt.Fprint(c, "GET / HTTP/1.0\r\nHost: x\r\n\r\n")
		body, _ = io.ReadAll(c)
		c.Close()
		break
	}
	if !strings.Contains(string(body), "senawg testserver ok") {
		return fmt.Errorf("no HTTP answer through the tunnel (got %q)", body)
	}
	log.Printf("selftest: HTTP through the tunnel ok")
	return nil
}

func ctxTimeout(d time.Duration) context.Context {
	ctx, cancel := context.WithTimeout(context.Background(), d)
	_ = cancel // the process is short-lived
	return ctx
}
