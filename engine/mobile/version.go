// Package mobile is what gomobile exposes to the Android app as org.maeneko.senawg.mobile.Mobile.
package mobile

import (
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
)

// AwgGo is the amneziawg-go release the engine is built from; scripts/build-engine.sh checks it against go.mod.
const AwgGo = "v3.1.20260828"

// Version names the engine for «О программе». The device import keeps the whole stack linked, so a build
// that cannot link amneziawg-go fails here and not on the first connect.
func Version() string {
	_ = device.NewDevice
	return "amneziawg-go " + AwgGo
}
