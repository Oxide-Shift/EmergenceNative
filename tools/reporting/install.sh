#!/bin/sh
# Emergence Native report inbox: its own service, user, port and data folder.
# It shares the server with the FightNight3OGX inbox and never touches that service, its files or its port.
set -eu
name=emergence-reports
dir=$(dirname "$0")
state=/var/lib/$name
port=18444
# The server's own public address, passed in by Install-Reports.ps1 (not kept in the source).
address="${EN_INBOX_ADDRESS:?set EN_INBOX_ADDRESS}"
test "$(id -u)" = 0 || { echo "Run as root."; exit 1; }
command -v openssl >/dev/null
command -v python3 >/dev/null
if ! systemctl is-active --quiet "$name" && ss -lntH | awk '{print $4}' | grep -Eq ":$port$"; then
    echo "Port $port is already in use. No service was changed."; exit 2
fi
getent passwd "$name" >/dev/null || useradd --system --user-group --home-dir "$state" --shell /usr/sbin/nologin "$name"
install -d -m 0755 "/opt/$name"
install -d -m 0700 -o "$name" -g "$name" "$state"
install -m 0644 "$dir/inbox.py" "/opt/$name/inbox.py"
if ! test -s "$state/server.pem"; then
    test ! -e "$state/server.key" || { echo "Incomplete identity. Check $state before retrying."; exit 1; }
    umask 077
    openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -sha256 -nodes -days 1825 \
        -subj '/CN=Emergence Native report inbox' -addext "subjectAltName=IP:$address" \
        -addext 'extendedKeyUsage=serverAuth' -keyout "$state/server.key" -out "$state/server.pem"
fi
chown "$name:$name" "$state/server.key" "$state/server.pem"
chmod 0600 "$state/server.key"
cat >"/etc/systemd/system/$name.service" <<'UNIT'
[Unit]
Description=Emergence Native private HTTPS report inbox
After=network.target
[Service]
User=emergence-reports
Group=emergence-reports
StateDirectory=emergence-reports
StateDirectoryMode=0700
UMask=0077
ExecStart=/usr/bin/python3 /opt/emergence-reports/inbox.py serve
Restart=on-failure
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
LimitNOFILE=256
MemoryMax=160M
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable "$name"
systemctl restart "$name"
for n in 1 2 3 4 5; do
    if curl --noproxy '*' --connect-to "$address:$port:127.0.0.1:$port" --cacert "$state/server.pem" -fsS -D - -o /dev/null "https://$address:$port/v1/health" | grep -iq '^X-Emergence-Inbox: 1'; then
        if command -v ufw >/dev/null && ufw status | grep -q '^Status: active'; then ufw allow "$port/tcp" comment 'Emergence Native reports'; fi
        echo "Private HTTPS inbox started on TCP $port."
        echo "Other inbox still active: $(systemctl is-active fightnight-crashes 2>/dev/null || true)"
        exit 0
    fi
    sleep 1
done
systemctl status "$name" --no-pager
exit 1
