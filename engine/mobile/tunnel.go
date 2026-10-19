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

// Callbacks is what the app gives the engine (gomobile turns it into a Java interface).
type Callbacks interface {
	// Protect exempts a socket from the VPN (VpnService.protect). Without it the tunnel's own packets would
	// be routed back into the tunnel.
	Protect(fd int32) bool
	// Log receives the daemon's lines: level 0 is verbose, 1 is an error.
	Log(level int32, line string)
}

// Tunnel is one running amneziawg-go device on a TUN file descriptor from VpnService.
type Tunnel struct {
	dev  *device.Device
	once sync.Once
}

// Start takes over tunFd (the app must detach it from its ParcelFileDescriptor), applies the UAPI `set=1`
// body and brings the device up. On an error the descriptor is closed.
func Start(tunFd int32, uapi string, verbose bool, cb Callbacks) (*Tunnel, error) {
	tdev, _, err := tun.CreateUnmonitoredTUNFromFD(int(tunFd))
	if err != nil {
		_ = unix.Close(int(tunFd))
		return nil, fmt.Errorf("TUN: %w", err)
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

	dev := device.NewDevice(tdev, bind, logger)
	// Mobile networks change the source address under a running tunnel; learning the peer's address from
	// its packets would follow a spoofed one.
	dev.DisableSomeRoamingForBrokenMobileSemantics()
	if err := dev.IpcSet(uapiBody(uapi)); err != nil {
		dev.Close()
		return nil, fmt.Errorf("UAPI: %w", err)
	}
	if err := dev.Up(); err != nil {
		dev.Close()
		return nil, fmt.Errorf("запуск туннеля: %w", err)
	}
	return &Tunnel{dev: dev}, nil
}

// Stop shuts the device down and closes the TUN descriptor. Safe to call twice.
func (t *Tunnel) Stop() { t.once.Do(t.dev.Close) }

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
