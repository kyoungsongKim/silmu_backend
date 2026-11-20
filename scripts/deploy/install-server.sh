#!/usr/bin/env bash
# First-time installation on a dedicated Silmu EC2. Never resets a live upstream.
set -Eeuo pipefail
[[ $EUID -eq 0 ]] || { echo 'Run with sudo on the Silmu EC2.' >&2; exit 1; }
COMPONENT=be
ROOT="/opt/silmu/$COMPONENT"
SERVICE="silmu-$COMPONENT"
SOURCE=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
if [[ $COMPONENT == be ]]; then ports=(8095 8196 8197); else ports=(8094 8194 8195); fi
for command in nginx systemctl ss curl jq aws python3 useradd flock pgrep sha256sum; do command -v "$command" >/dev/null; done
python3 -c 'import sys; assert sys.version_info >= (3, 12), "Python 3.12+ required"'
[[ $(uname -m) == x86_64 ]] || { echo 'This release is built for x86_64.' >&2; exit 4; }
if [[ $COMPONENT == be ]]; then
  /usr/bin/java -version 2>&1 | grep -q 'version "21\.'
else
  [[ $(/usr/bin/env PATH=/usr/local/bin:/usr/bin:/bin node --version) == v24.* ]]
fi
for port in "${ports[@]}"; do
  [[ -z $(ss -H -ltn "sport = :$port") ]] || { echo "Port $port is already in use; nothing installed." >&2; exit 2; }
done
for file in "/etc/silmu/$SERVICE.env" "/etc/nginx/conf.d/$SERVICE-upstream.conf" "/etc/nginx/conf.d/$SERVICE.conf" "/etc/systemd/system/$SERVICE@.service"; do
  [[ ! -e "$file" && ! -L "$file" ]] || { echo "Existing configuration found: $file. Do not reset an active installation." >&2; exit 3; }
done
id "$SERVICE" >/dev/null 2>&1 || useradd --system --user-group --create-home --home-dir "/var/lib/$SERVICE" --shell /usr/sbin/nologin "$SERVICE"
install -d -m 700 /etc/silmu
install -d -m 755 /opt/silmu "$ROOT"
install -d -m 750 -o root -g "$SERVICE" "$ROOT/releases" "$ROOT/slots"
install -m 600 "$SOURCE/$SERVICE.env.example" "/etc/silmu/$SERVICE.env"
install -m 644 "$SOURCE/systemd/$SERVICE@.service" /etc/systemd/system/
install -m 644 "$SOURCE/nginx/$SERVICE-upstream.conf" "$SOURCE/nginx/$SERVICE.conf" /etc/nginx/conf.d/
systemctl daemon-reload
nginx -t
systemctl reload nginx
echo "Installed $SERVICE. Set /etc/silmu/$SERVICE.env before enabling deployment."
