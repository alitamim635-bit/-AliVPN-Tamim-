#!/usr/bin/env bash
# Builds the MASQUE core (usque, MIT license, https://github.com/Diniboy1123/usque) for Android arm64.
# Usage: build-usque.sh <output file>
#
# This script never fails the app build: if Go or the download is missing, the MASQUE mode of the
# app simply reports that its core is not included.

OUT="$1"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ -z "$OUT" ]; then
  echo "WARNING: no output path given, MASQUE core skipped"
  exit 0
fi

if ! command -v go >/dev/null 2>&1; then
  echo "WARNING: Go is not installed, MASQUE core skipped"
  exit 0
fi

git clone --depth 1 https://github.com/Diniboy1123/usque "$WORK/usque" || {
  echo "WARNING: could not download usque, MASQUE core skipped"
  exit 0
}
cd "$WORK/usque" || exit 0

# A Go program built without cgo cannot read Android's DNS settings (there is no /etc/resolv.conf),
# so give it its own resolver. Only compiled for android.
cat > jabal_dns_android.go <<'EOF'
//go:build android

package main

import (
	"context"
	"net"
	"time"
)

func init() {
	servers := []string{"1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"}
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			d := net.Dialer{Timeout: 3 * time.Second}
			var lastErr error
			for _, s := range servers {
				c, err := d.DialContext(ctx, network, s)
				if err == nil {
					return c, nil
				}
				lastErr = err
			}
			return nil, lastErr
		},
	}
}
EOF

mkdir -p "$(dirname "$OUT")"
if GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o "$OUT" . ; then
  echo "usque built: $OUT"
else
  echo "WARNING: usque build failed, MASQUE core skipped"
  rm -f "$OUT"
fi
exit 0
