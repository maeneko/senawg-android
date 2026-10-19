//go:build tools

// Keeps golang.org/x/mobile in go.mod: `gomobile bind` refuses to run without it, and `go mod tidy` would drop it.
package engine

import _ "golang.org/x/mobile/bind"
