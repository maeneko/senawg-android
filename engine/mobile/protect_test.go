package mobile

import (
	"errors"
	"testing"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
)

func TestWithoutSecrets(t *testing.T) {
	in := "private_key=aa\nlisten_port=0\npublic_key=bb\npreshared_key=cc\nrx_bytes=5\nerrno=0\n\n"
	want := "listen_port=0\npublic_key=bb\nrx_bytes=5\nerrno=0\n\n"
	if got := withoutSecrets(in); got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
}

type fakeBind struct {
	conn.Bind
	opened, closed int
	err            error
}

func (f *fakeBind) Open(uint16) ([]conn.ReceiveFunc, uint16, error) {
	f.opened++
	return nil, 51820, f.err
}
func (f *fakeBind) Close() error { f.closed++; return nil }

type fakePeek struct {
	fd4, fd6 int
	err6     error
}

func (p fakePeek) PeekLookAtSocketFd4() (int, error) { return p.fd4, nil }
func (p fakePeek) PeekLookAtSocketFd6() (int, error) { return p.fd6, p.err6 }

func TestProtectBindProtectsBothSockets(t *testing.T) {
	var got []int
	b := &protectBind{Bind: &fakeBind{}, peek: fakePeek{fd4: 7, fd6: 8}, protect: func(fd int) bool { got = append(got, fd); return true }}
	if _, port, err := b.Open(0); err != nil || port != 51820 {
		t.Fatalf("Open: port %d, err %v", port, err)
	}
	if len(got) != 2 || got[0] != 7 || got[1] != 8 {
		t.Fatalf("protected %v, want [7 8]", got)
	}
}

func TestProtectBindToleratesMissingIPv6(t *testing.T) {
	var got []int
	b := &protectBind{Bind: &fakeBind{}, peek: fakePeek{fd4: 7, fd6: -1, err6: errors.New("no v6")}, protect: func(fd int) bool { got = append(got, fd); return true }}
	if _, _, err := b.Open(0); err != nil {
		t.Fatal(err)
	}
	if len(got) != 1 || got[0] != 7 {
		t.Fatalf("protected %v, want [7]", got)
	}
}

func TestProtectBindClosesWhenProtectFails(t *testing.T) {
	inner := &fakeBind{}
	b := &protectBind{Bind: inner, peek: fakePeek{fd4: 7, fd6: 8}, protect: func(int) bool { return false }}
	if _, _, err := b.Open(0); err == nil {
		t.Fatal("want an error when the socket cannot be protected")
	}
	if inner.closed != 1 {
		t.Fatalf("bind closed %d times, want 1: an unprotected socket must not stay open", inner.closed)
	}
}

func TestProtectBindPassesOpenError(t *testing.T) {
	b := &protectBind{Bind: &fakeBind{err: errors.New("boom")}, peek: fakePeek{}, protect: func(int) bool { t.Fatal("protect called"); return true }}
	if _, _, err := b.Open(0); err == nil {
		t.Fatal("want the Open error")
	}
}

func TestUapiBodyDropsTheOperationLine(t *testing.T) {
	in := "set=1\nprivate_key=aa\nreplace_peers=true\npublic_key=bb\nallowed_ip=0.0.0.0/0\n\n"
	want := "private_key=aa\nreplace_peers=true\npublic_key=bb\nallowed_ip=0.0.0.0/0\n\n"
	if got := uapiBody(in); got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
	if got := uapiBody(want); got != want {
		t.Fatalf("a body without the line must pass unchanged, got %q", got)
	}
}
