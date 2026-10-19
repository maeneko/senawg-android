package mobile

import (
	"crypto/ecdh"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"errors"
)

// Android has no Ed25519 or X25519 before API 33, and the master-key protocol (sen://) needs both on API 26: the
// device signs its requests with an Ed25519 key, the server's answers are checked against one, and the tunnel's own
// key is an X25519 pair. Go's standard library has them, so the app asks the engine.

// WgPrivateKey makes a new X25519 private key for a tunnel, base64 as in a .conf.
func WgPrivateKey() (string, error) {
	k, err := ecdh.X25519().GenerateKey(rand.Reader)
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(k.Bytes()), nil
}

// WgPublicKey is the public half of a base64 private key.
func WgPublicKey(private string) (string, error) {
	raw, err := base64.StdEncoding.DecodeString(private)
	if err != nil {
		return "", errors.New("private key is not base64")
	}
	k, err := ecdh.X25519().NewPrivateKey(raw)
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(k.PublicKey().Bytes()), nil
}

// Ed25519Seed makes a new 32-byte seed: the secret the device keeps for signing.
func Ed25519Seed() ([]byte, error) {
	seed := make([]byte, ed25519.SeedSize)
	if _, err := rand.Read(seed); err != nil {
		return nil, err
	}
	return seed, nil
}

// Ed25519Public is the 32-byte public key of a seed.
func Ed25519Public(seed []byte) ([]byte, error) {
	if len(seed) != ed25519.SeedSize {
		return nil, errors.New("ed25519 seed must be 32 bytes")
	}
	return ed25519.NewKeyFromSeed(seed).Public().(ed25519.PublicKey), nil
}

// Ed25519Sign signs msg with the key of seed.
func Ed25519Sign(seed, msg []byte) ([]byte, error) {
	if len(seed) != ed25519.SeedSize {
		return nil, errors.New("ed25519 seed must be 32 bytes")
	}
	return ed25519.Sign(ed25519.NewKeyFromSeed(seed), msg), nil
}

// Ed25519Verify says whether sig is pub's signature of msg; a key or signature of the wrong size is a plain no.
func Ed25519Verify(pub, msg, sig []byte) bool {
	if len(pub) != ed25519.PublicKeySize || len(sig) != ed25519.SignatureSize {
		return false
	}
	return ed25519.Verify(pub, msg, sig)
}
