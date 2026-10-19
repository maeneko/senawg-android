package mobile

import (
	"errors"
	"strings"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
)

// withoutSecrets drops the private and preshared keys from a `get=1` answer; the app never needs them back.
func withoutSecrets(uapi string) string {
	lines := strings.Split(uapi, "\n")
	kept := lines[:0]
	for _, l := range lines {
		if strings.HasPrefix(l, "private_key=") || strings.HasPrefix(l, "preshared_key=") {
			continue
		}
		kept = append(kept, l)
	}
	return strings.Join(kept, "\n")
}

// socketPeeker is how a Bind shows its sockets (conn.StdNetBind does).
type socketPeeker interface {
	PeekLookAtSocketFd4() (int, error)
	PeekLookAtSocketFd6() (int, error)
}

// protectBind exempts every socket it opens from the VPN before a single packet goes through it, now and each
// time the Bind is reopened (a network change, a new listen port).
type protectBind struct {
	conn.Bind
	peek    socketPeeker
	protect func(fd int) bool
}

func (b *protectBind) Open(port uint16) ([]conn.ReceiveFunc, uint16, error) {
	fns, actual, err := b.Bind.Open(port)
	if err != nil {
		return nil, 0, err
	}
	// The IPv6 socket may not exist (no IPv6 on the device): a missing one is not an error.
	for _, peek := range []func() (int, error){b.peek.PeekLookAtSocketFd4, b.peek.PeekLookAtSocketFd6} {
		fd, perr := peek()
		if perr != nil || fd < 0 {
			continue
		}
		if !b.protect(fd) {
			_ = b.Bind.Close()
			return nil, 0, errors.New("система не дала исключить сокет туннеля из VPN")
		}
	}
	return fns, actual, nil
}

// uapiBody drops the `set=1` operation line. Over the UAPI socket it names the operation and the daemon strips it;
// device.IpcSet, which the engine calls directly, takes only the key=value lines. The app builds one body for both
// (the desktop's, byte for byte), so the difference is bridged here.
func uapiBody(uapi string) string {
	lines := strings.Split(uapi, "\n")
	kept := lines[:0]
	for _, l := range lines {
		if l == "set=1" {
			continue
		}
		kept = append(kept, l)
	}
	return strings.Join(kept, "\n")
}
