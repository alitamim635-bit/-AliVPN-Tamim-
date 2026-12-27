#!/usr/bin/env bash
# Collects the pieces of the Tor mode for Android arm64 into the given jniLibs folder:
#   libtor.so        the tor program, taken from the Guardian Project "tor-android" library
#   geoip, geoip6    country databases (from the same library), copied to src/main/assets/tor
#                    so that Tor can be told to exit through the USA
#   liblyrebird.so   obfs4 bridge transport   (built from source with Go)
#   libsnowflake.so  snowflake bridge transport (built from source with Go)
#   libwebtunnel.so  webtunnel bridge transport (built from source with Go)
# Usage: build-tor.sh <jniLibs/arm64-v8a folder>
#
# This script never fails the app build. Whatever is missing, the Tor mode reports it at runtime.

DEST="$1"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ -z "$DEST" ]; then
  echo "WARNING: no output folder given, Tor skipped"
  exit 0
fi
mkdir -p "$DEST"
ASSETS="$(cd "$DEST/../.." && pwd)/assets/tor"

# 1) tor program (and the geoip files) from the tor-android AAR (a .aar is a zip file)
if [ ! -f "$DEST/libtor.so" ]; then
  for REPO in "https://repo1.maven.org/maven2" "https://raw.githubusercontent.com/guardianproject/gpmaven/master"; do
    META="$WORK/maven-metadata.xml"
    curl -fsSL --max-time 60 "$REPO/info/guardianproject/tor-android/maven-metadata.xml" -o "$META" || continue
    VER="$(grep -o '<release>[^<]*' "$META" | head -n1 | sed 's/<release>//')"
    if [ -z "$VER" ]; then
      VER="$(grep -o '<latest>[^<]*' "$META" | head -n1 | sed 's/<latest>//')"
    fi
    [ -z "$VER" ] && continue
    echo "tor-android version: $VER ($REPO)"
    curl -fsSL --max-time 300 "$REPO/info/guardianproject/tor-android/$VER/tor-android-$VER.aar" -o "$WORK/tor.aar" || continue
    mkdir -p "$WORK/aar"
    unzip -o -q "$WORK/tor.aar" -d "$WORK/aar" || continue
    if [ -f "$WORK/aar/jni/arm64-v8a/libtor.so" ]; then
      cp "$WORK/aar/jni/arm64-v8a/libtor.so" "$DEST/libtor.so"
      echo "libtor.so ready"
      mkdir -p "$ASSETS"
      for G in geoip geoip6; do
        F="$(find "$WORK/aar" -type f -name "$G" | head -n1)"
        if [ -n "$F" ]; then
          cp "$F" "$ASSETS/$G"
          echo "$G ready"
        fi
      done
      break
    fi
  done
  [ -f "$DEST/libtor.so" ] || echo "WARNING: could not get libtor.so, Tor mode will report that its core is missing"
fi

# 2) bridge transports, built with Go
if ! command -v go >/dev/null 2>&1; then
  echo "WARNING: Go is not installed, bridge transports skipped"
  exit 0
fi

# A Go program built without cgo cannot read Android's DNS settings (no /etc/resolv.conf),
# so give each transport its own resolver. Only compiled for android.
cat > "$WORK/jabal_dns_android.go" <<'EOF'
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

# build_go <name> <git url> <package dir> <output file name>
build_go() {
  NAME="$1"; URL="$2"; PKG="$3"; OUT="$DEST/$4"
  [ -f "$OUT" ] && return 0
  git clone --depth 1 "$URL" "$WORK/$NAME" || { echo "WARNING: could not download $NAME"; return 0; }
  cp "$WORK/jabal_dns_android.go" "$WORK/$NAME/$PKG/jabal_dns_android.go" || return 0
  if (cd "$WORK/$NAME" && GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o "$OUT" "./$PKG"); then
    echo "$4 built"
  else
    echo "WARNING: $NAME build failed, skipped"
    rm -f "$OUT"
  fi
}

BASE="https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports"
build_go lyrebird   "$BASE/lyrebird.git"   cmd/lyrebird liblyrebird.so
build_go snowflake  "$BASE/snowflake.git"  client       libsnowflake.so
build_go webtunnel  "$BASE/webtunnel.git"  main/client  libwebtunnel.so

exit 0
