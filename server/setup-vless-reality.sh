#!/usr/bin/env bash
# VLESS + REALITY server setup for your own Ubuntu VPS.
# Run as root ON THE SERVER. It overwrites any existing Xray config.
# Never commit the printed vless:// link to this repository.
set -euo pipefail

apt update && apt install -y curl openssl
bash -c "$(curl -fsSL https://github.com/XTLS/Xray-install/raw/main/install-release.sh)" @ install

UUID=$(xray uuid)
KEYS=$(xray x25519)
PRIV=$(echo "$KEYS" | awk 'NR==1{print $NF}')
PUB=$(echo "$KEYS" | awk 'NR==2{print $NF}')
SID=$(openssl rand -hex 8)
IP=$(curl -4 -fsS https://api.ipify.org)

cat > /usr/local/etc/xray/config.json <<EOF
{
  "inbounds": [{
    "port": 443,
    "protocol": "vless",
    "settings": {
      "clients": [{"id": "$UUID", "flow": "xtls-rprx-vision"}],
      "decryption": "none"
    },
    "streamSettings": {
      "network": "tcp",
      "security": "reality",
      "realitySettings": {
        "dest": "www.microsoft.com:443",
        "serverNames": ["www.microsoft.com"],
        "privateKey": "$PRIV",
        "shortIds": ["$SID"]
      }
    }
  }],
  "outbounds": [{"protocol": "freedom"}]
}
EOF

systemctl restart xray
systemctl is-active xray

echo
echo "Import this link in the app (keep it private):"
echo "vless://$UUID@$IP:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.microsoft.com&fp=chrome&pbk=$PUB&sid=$SID&type=tcp#MyVPS"
