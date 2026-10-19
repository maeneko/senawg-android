//go:build linux

// Android is GOOS=android, which also satisfies the linux tag; amneziawg-go has no TUN-from-fd elsewhere.

package mobile

import (
	"errors"
	"fmt"
	"sync"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
	"golang.org/x/sys/unix"
)

func init() {
	openTun = func(fd int) (tun.Device, error) {
		dev, _, err := tun.CreateUnmonitoredTUNFromFD(fd)
		return dev, err
	}
}

// Callbacks is what the app gives the engine (gomobile turns it into a Java interface).
type Callbacks interface {
	// Protect exempts a socket from the VPN (VpnService.protect). Without it the tunnel's own packets would
	// be routed back into the tunnel.
	Protect(fd int32) bool
	// Log receives the daemon's lines: level 0 is verbose, 1 is an error.
	Log(level int32, line string)
	// Rebuild asks the app for a new interface with the routes in the JSON (the engine's routeSpec) and returns its descriptor,
	// detached, or -1 when it could not be made. Only called when routing was asked for in Start.
	Rebuild(routes string) int32
}

// Tunnel is one running amneziawg-go device on a TUN file descriptor from VpnService.
type Tunnel struct {
	dev  *device.Device
	once sync.Once

	// Set when Start was given routing.
	routing *routingRun
}

// Start takes over tunFd (the app must detach it from its ParcelFileDescriptor), applies the UAPI `set=1`
// body and brings the device up. On an error the descriptor is closed. routing is a RoutingOptions as JSON, or empty for a
// tunnel that carries whatever the interface routes into it.
func Start(tunFd int32, uapi string, verbose bool, routing string, cb Callbacks) (*Tunnel, error) {
	var opts *RoutingOptions
	if routing != "" {
		var err error
		if opts, err = parseOptions(routing); err != nil {
			_ = unix.Close(int(tunFd))
			return nil, err
		}
	}
	tdev, _, err := tun.CreateUnmonitoredTUNFromFD(int(tunFd))
	if err != nil {
		_ = unix.Close(int(tunFd))
		return nil, fmt.Errorf("TUN: %w", err)
	}
	var run *routingRun
	var dev0 tun.Device = tdev
	if opts != nil {
		if run, err = newRoutingRun(opts, tdev, cb); err != nil {
			_ = tdev.Close()
			return nil, err
		}
		dev0 = run.swap
	}

	logger := &device.Logger{
		Verbosef: func(format string, args ...any) {
			if verbose {
				cb.Log(0, fmt.Sprintf(format, args...))
			}
		},
		Errorf: func(format string, args ...any) { cb.Log(1, fmt.Sprintf(format, args...)) },
	}

	std, ok := conn.NewStdNetBind().(*conn.StdNetBind)
	if !ok {
		_ = tdev.Close()
		return nil, errors.New("amneziawg-go: unexpected default bind")
	}
	bind := &protectBind{Bind: std, peek: std, protect: func(fd int) bool { return cb.Protect(int32(fd)) }}
	if verbose {
		bind.trace = func(line string) { cb.Log(0, line) }
	}

	dev := device.NewDevice(dev0, bind, logger)
	// Mobile networks change the source address under a running tunnel; learning the peer's address from
	// its packets would follow a spoofed one.
	dev.DisableSomeRoamingForBrokenMobileSemantics()
	if err := dev.IpcSet(uapiBody(uapi)); err != nil {
		dev.Close()
		run.close()
		return nil, fmt.Errorf("UAPI: %w", err)
	}
	if err := dev.Up(); err != nil {
		dev.Close()
		run.close()
		return nil, fmt.Errorf("запуск туннеля: %w", err)
	}
	run.begin()
	return &Tunnel{dev: dev, routing: run}, nil
}

// Stop shuts the device down and closes the TUN descriptor. Safe to call twice.
func (t *Tunnel) Stop() {
	t.once.Do(func() {
		t.routing.close()
		t.dev.Close()
	})
}

// SetDirectDns tells the engine the DNS servers of the physical network (comma separated), where the names that go around the
// tunnel are asked. Call it when the network changes.
func (t *Tunnel) SetDirectDns(csv string) { t.routing.setDirectDns(csv) }

// Uapi is the device's `get=1` answer — counters and last handshake — without the keys.
func (t *Tunnel) Uapi() (string, error) {
	out, err := t.dev.IpcGet()
	if err != nil {
		return "", err
	}
	return withoutSecrets(out), nil
}

// Rebind reopens the UDP sockets; call it after the underlying network changed.
func (t *Tunnel) Rebind() error { return t.dev.BindUpdate() }
