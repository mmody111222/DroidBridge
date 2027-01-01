package main

import (
	"context"
	"net"
	"time"
)

// Android lacks /etc/resolv.conf and bionic libc does not support SRV DNS lookups
// needed by cloudflared (_v2-origintunneld._tcp.argotunnel.com). Route Go's pure
// DNS resolver directly to 1.1.1.1 with 8.8.8.8 fallback.
func init() {
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			d := net.Dialer{Timeout: 5 * time.Second}
			conn, err := d.DialContext(ctx, "udp", "1.1.1.1:53")
			if err == nil {
				return conn, nil
			}
			return d.DialContext(ctx, "udp", "8.8.8.8:53")
		},
	}
}
