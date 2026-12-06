#!/bin/bash
# Installs the emergence-packs service on the server. Run as root, from the folder holding serve.py.
# Touches only its own paths: /opt/emergence-packs, /var/lib/emergence-packs, the emergence-packs
# user and unit. Re-running keeps the existing certificate (the app pins it) and the served files.
set -euo pipefail
ADDR="${1:?server address for the certificate}"
PORT="${2:-18445}"

id emergence-packs >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin emergence-packs
install -d -m 755 -o root -g root /opt/emergence-packs
install -d -m 755 -o root -g root /var/lib/emergence-packs
install -d -m 755 -o root -g root /var/lib/emergence-packs/www
install -m 644 -o root -g root serve.py /opt/emergence-packs/serve.py

if [ ! -f /opt/emergence-packs/cert.pem ]; then
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 3650 \
    -subj "/CN=emergence-packs" -addext "subjectAltName=IP:${ADDR}" \
    -keyout /opt/emergence-packs/key.pem -out /opt/emergence-packs/cert.pem 2>/dev/null
fi
chown root:emergence-packs /opt/emergence-packs/key.pem
chmod 640 /opt/emergence-packs/key.pem
chmod 644 /opt/emergence-packs/cert.pem

cat > /etc/systemd/system/emergence-packs.service <<EOF
[Unit]
Description=Emergence Native pack host (read-only HTTPS)
After=network-online.target

[Service]
User=emergence-packs
Group=emergence-packs
Environment=PACKS_PORT=${PORT}
ExecStart=/usr/bin/python3 /opt/emergence-packs/serve.py
Restart=on-failure
RestartSec=3
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
PrivateDevices=true
ReadOnlyPaths=/var/lib/emergence-packs /opt/emergence-packs
MemoryMax=256M
TasksMax=128

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable --now emergence-packs
sleep 1
systemctl is-active emergence-packs
