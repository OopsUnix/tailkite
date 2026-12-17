package libtailscale

import (
	"log"
	"strconv"
	"sync/atomic"

	"tailscale.com/envknob"
)

var globalApp atomic.Pointer[App]

// SetRoutePolicy dynamically toggles Tailscale's real magicsock data-plane knobs
// and forces an immediate rebind so active WireGuard sessions switch paths for real.
func SetRoutePolicy(policy string) {
	// Keep DERP discovery available for NAT traversal, while blocking WireGuard fallback.
	envknob.Setenv("TS_TAILKITE_DISABLE_DERP_DATA", strconv.FormatBool(policy == "FORCE_DIRECT"))
	switch policy {
	case "RELAY_FIRST":
		envknob.Setenv("TS_DEBUG_ALWAYS_USE_DERP", "true")
		envknob.Setenv("TS_DEBUG_NEVER_DIRECT_UDP", "true")
	default:
		envknob.Setenv("TS_DEBUG_ALWAYS_USE_DERP", "")
		envknob.Setenv("TS_DEBUG_NEVER_DIRECT_UDP", "")
	}

	if a := globalApp.Load(); a != nil && a.backend != nil {
		a.backend.DebugRebind()
		log.Printf("tailkite: route policy=%s applied via envknob + DebugRebind()", policy)
	} else {
		log.Printf("tailkite: route policy=%s applied via envknob (backend pending)", policy)
	}
}
