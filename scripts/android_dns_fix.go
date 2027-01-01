package main

import (
	"context"
	"net"
	"os"
	"strings"
	"time"
)

// Android lacks /etc/resolv.conf. Moreover, cloudflared's allregions package captures
// net.DefaultResolver.LookupSRV / LookupIPAddr as method values during package init
// BEFORE main.init() runs. We MUST mutate net.DefaultResolver in-place (never reassign
// the pointer) so every package in cloudflared uses our Android DNS dialer.
func init() {
	net.DefaultResolver.PreferGo = true
	net.DefaultResolver.Dial = func(ctx context.Context, network, address string) (net.Conn, error) {
		servers := []string{}
		if env := strings.TrimSpace(os.Getenv("DROIDBRIDGE_DNS")); env != "" {
			for _, raw := range strings.Split(env, ",") {
				s := strings.TrimSpace(raw)
				if s != "" {
					if !strings.Contains(s, ":") {
						s = s + ":53"
					}
					servers = append(servers, s)
				}
			}
		}
		servers = append(servers, "1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53")

		d := net.Dialer{Timeout: 4 * time.Second}
		proto := "udp"
		if strings.HasPrefix(network, "tcp") {
			proto = "tcp"
		}

		var lastErr error
		for _, srv := range servers {
			conn, err := d.DialContext(ctx, proto, srv)
			if err == nil {
				return conn, nil
			}
			lastErr = err
		}
		// Fallback to TCP DNS if UDP port 53 is blocked by ISP
		if proto == "udp" {
			for _, srv := range servers {
				conn, err := d.DialContext(ctx, "tcp", srv)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
		}
		return nil, lastErr
	}
}
