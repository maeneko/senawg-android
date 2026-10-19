package mobile

import (
	"bytes"
	"encoding/base64"
	"encoding/hex"
	"testing"
)

func unhex(t *testing.T, s string) []byte {
	t.Helper()
	b, err := hex.DecodeString(s)
	if err != nil {
		t.Fatal(err)
	}
	return b
}

// RFC 8032 §7.1, test 1 (empty message) and test 2 (one byte).
func TestEd25519Vectors(t *testing.T) {
	cases := []struct{ seed, pub, msg, sig string }{
		{
			"9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60",
			"d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
			"",
			"e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
		},
		{
			"4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb",
			"3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
			"72",
			"92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
		},
	}
	for i, c := range cases {
		seed, msg := unhex(t, c.seed), unhex(t, c.msg)
		pub, err := Ed25519Public(seed)
		if err != nil || !bytes.Equal(pub, unhex(t, c.pub)) {
			t.Fatalf("case %d: public key %x, %v", i, pub, err)
		}
		sig, err := Ed25519Sign(seed, msg)
		if err != nil || !bytes.Equal(sig, unhex(t, c.sig)) {
			t.Fatalf("case %d: signature %x, %v", i, sig, err)
		}
		if !Ed25519Verify(pub, msg, sig) {
			t.Fatalf("case %d: own signature does not verify", i)
		}
		if Ed25519Verify(pub, append(msg, 1), sig) {
			t.Fatalf("case %d: a changed message verifies", i)
		}
	}
}

func TestEd25519RejectsWrongSizes(t *testing.T) {
	if Ed25519Verify(make([]byte, 31), nil, make([]byte, 64)) || Ed25519Verify(make([]byte, 32), nil, make([]byte, 63)) {
		t.Fatal("wrong sizes verify")
	}
	if _, err := Ed25519Sign(make([]byte, 31), nil); err == nil {
		t.Fatal("a short seed signs")
	}
	if _, err := Ed25519Public(nil); err == nil {
		t.Fatal("no seed has a public key")
	}
}

// RFC 7748 §6.1: Alice's private key and public key.
func TestWgPublicKeyVector(t *testing.T) {
	priv := base64.StdEncoding.EncodeToString(unhex(t, "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
	want := base64.StdEncoding.EncodeToString(unhex(t, "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"))
	got, err := WgPublicKey(priv)
	if err != nil || got != want {
		t.Fatalf("public key %q, %v", got, err)
	}
}

func TestWgPrivateKeyIsUsable(t *testing.T) {
	a, err := WgPrivateKey()
	if err != nil {
		t.Fatal(err)
	}
	b, _ := WgPrivateKey()
	if a == b {
		t.Fatal("two keys are the same")
	}
	if raw, err := base64.StdEncoding.DecodeString(a); err != nil || len(raw) != 32 {
		t.Fatalf("key is not 32 bytes of base64: %v", err)
	}
	if _, err := WgPublicKey(a); err != nil {
		t.Fatal(err)
	}
	if _, err := WgPublicKey("not base64!"); err == nil {
		t.Fatal("garbage is a key")
	}
}
