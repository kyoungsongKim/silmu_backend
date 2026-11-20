#!/usr/bin/env bash
# TeaTime's inactive-slot -> health -> Nginx reload flow, isolated for Silmu.
# Run as root: deploy.sh <run-attempt-sha> <verified-release-directory>
set -Eeuo pipefail
umask 027
[[ $EUID -eq 0 ]] || { echo 'Run through SSM or sudo.' >&2; exit 1; }
[[ $# -eq 2 && "$1" =~ ^[0-9]+-[0-9]+-[0-9a-f]{7}$ ]] || { echo 'Usage: deploy.sh <version> <release-directory>' >&2; exit 2; }
VERSION="$1"
PAYLOAD=$(realpath "$2")
COMPONENT=be
RED_PORT=8196
BLUE_PORT=8197
PROXY_PORT=8095
ROOT="/opt/silmu/$COMPONENT"
SERVICE="silmu-$COMPONENT"
UPSTREAM="/etc/nginx/conf.d/$SERVICE-upstream.conf"
ENV_FILE="/etc/silmu/$SERVICE.env"
STATE="$ROOT/state"
RELEASE="$ROOT/releases/$VERSION"

exec 9>"/run/lock/$SERVICE-deploy.lock"
flock -n 9 || { echo 'Another deployment or rollback is running.' >&2; exit 3; }
for command in systemctl nginx curl jq ss pgrep sha256sum; do command -v "$command" >/dev/null; done
[[ -s "$ENV_FILE" && -f "$UPSTREAM" && -f "/etc/systemd/system/$SERVICE@.service" ]]
id "$SERVICE" >/dev/null
[[ -f "$PAYLOAD/build-info.json" && -s "$PAYLOAD/release-manifest.sha256" ]]
[[ $(jq -r '.version' "$PAYLOAD/build-info.json") == "$VERSION" ]]
(cd "$PAYLOAD" && sha256sum --check --strict --status release-manifest.sha256)
if [[ $COMPONENT == be ]]; then
  [[ -s "$PAYLOAD/app.jar" ]]
else
  [[ -s "$PAYLOAD/server.js" && -d "$PAYLOAD/.next/static" ]]
fi
install -d -m 755 "$ROOT"
install -d -m 750 -o root -g "$SERVICE" "$ROOT/releases" "$ROOT/slots"
install -d -m 700 "$STATE"
active=$(sed -nE 's/^[[:space:]]*server 127\.0\.0\.1:([0-9]+);[[:space:]]*$/\1/p' "$UPSTREAM")
case "$active" in
  "$RED_PORT") target=$BLUE_PORT ;;
  "$BLUE_PORT") target=$RED_PORT ;;
  *) echo 'Unexpected Silmu upstream; no service was changed.' >&2; exit 4 ;;
esac
target_unit="$SERVICE@$target.service"
old_unit="$SERVICE@$active.service"
slot="$ROOT/slots/$target"
[[ ! -e "$slot" || -L "$slot" ]]
previous_link=$(readlink "$slot" || true)
target_was_enabled=0
systemctl is-enabled --quiet "$target_unit" && target_was_enabled=1
backup=$(mktemp "$STATE/upstream.XXXXXX")
cp "$UPSTREAM" "$backup"
target_touched=0
config_changed=0
committed=0
staging=
stage=preparing

drain_workers() {
  local deadline=$((SECONDS + 60))
  while pgrep -f '^nginx: worker process is shutting down' >/dev/null; do
    if ((SECONDS >= deadline)); then return 1; fi
    sleep 1
  done
}
write_status() {
  jq -n --arg version "$VERSION" --arg status "$1" --arg stage "$stage" \
    --argjson previous_port "$active" --argjson target_port "$target" \
    '{version:$version,status:$status,stage:$stage,previous_port:$previous_port,target_port:$target_port}' > "$STATE/last-deploy.json.tmp"
  mv "$STATE/last-deploy.json.tmp" "$STATE/last-deploy.json"
}
on_exit() {
  local code=$? rollback_ok=1
  trap - EXIT
  if [[ $committed -eq 1 ]]; then exit "$code"; fi
  [[ $code -ne 0 ]] || code=1
  if [[ $config_changed -eq 1 ]]; then
    if ! cp "$backup" "$UPSTREAM" || ! nginx -t || ! nginx -s reload; then
      rollback_ok=0
      echo 'Nginx restoration failed; both slots are retained. Inspect Nginx before stopping either service.' >&2
    elif ! drain_workers; then
      rollback_ok=0
      echo 'Nginx was restored; both slots are retained while workers drain.' >&2
    fi
  fi
  if [[ $target_touched -eq 1 && $rollback_ok -eq 1 ]]; then
    systemctl stop "$target_unit" || true
    if [[ $target_was_enabled -eq 0 ]]; then systemctl disable "$target_unit" || true; fi
    if [[ -n "$previous_link" ]]; then ln -sfn "$previous_link" "$slot"; else rm -f "$slot"; fi
  fi
  if [[ -n "$staging" ]]; then rm -rf -- "$staging"; fi
  write_status FAILED || true
  echo "Silmu $COMPONENT deployment failed at $stage; inspect $STATE/last-deploy.json and journalctl -u $target_unit." >&2
  exit "$code"
}
trap on_exit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if [[ -d "$RELEASE" ]]; then
  cmp "$PAYLOAD/release-manifest.sha256" "$RELEASE/release-manifest.sha256"
  (cd "$RELEASE" && sha256sum --check --strict --status release-manifest.sha256)
else
  staging=$(mktemp -d "$ROOT/releases/.${VERSION}.XXXXXX")
  cp -a "$PAYLOAD/." "$staging/"
  chown -R "root:$SERVICE" "$staging"
  chmod -R g+rX,o-rwx "$staging"
  if [[ $COMPONENT == fe ]]; then
    install -d -m 750 -o "$SERVICE" -g "$SERVICE" "$staging/.next/cache"
  fi
  mv "$staging" "$RELEASE"
  staging=
fi
if [[ $COMPONENT == fe ]]; then
  # Old pages can continue requesting their original hashed JS/CSS after switching.
  install -d -m 755 "$ROOT/shared" "$ROOT/shared/static"
  cp -an "$RELEASE/.next/static/." "$ROOT/shared/static/"
  find "$ROOT/shared/static" -type d -exec chmod 755 {} +
  find "$ROOT/shared/static" -type f -exec chmod 644 {} +
fi

stage=starting
systemctl stop "$target_unit"
target_touched=1
if [[ -n $(ss -H -ltn "sport = :$target") ]]; then
  echo "Port $target is used by another process; refusing to kill it." >&2
  exit 5
fi
ln -sfn "$RELEASE" "$slot"
systemctl reset-failed "$target_unit" || true
systemctl start "$target_unit"
healthy() {
  if [[ $COMPONENT == fe ]]; then
    curl -fsS --connect-timeout 2 --max-time 5 "http://127.0.0.1:$1/api/health" 2>/dev/null | jq --arg version "$VERSION" -e '.status == "UP" and .release == $version' >/dev/null &&
      curl -fsS --connect-timeout 2 --max-time 5 "http://127.0.0.1:$1/backend/actuator/health" 2>/dev/null | jq -e '.status == "UP"' >/dev/null
  else
    local headers="$STATE/health-$$.headers"
    curl -fsS --connect-timeout 2 --max-time 5 -D "$headers" "http://127.0.0.1:$1/actuator/health" 2>/dev/null | jq -e '.status == "UP"' >/dev/null &&
      awk -v expected="$VERSION" 'tolower($1) == "x-silmu-release:" {gsub("\r", "", $2); if ($2 == expected) found=1} END {exit !found}' "$headers"
  fi
}
wait_healthy() {
  local port=$1 deadline=$((SECONDS + 120))
  while ((SECONDS < deadline)); do
    if healthy "$port"; then return 0; fi
    sleep 2
  done
  return 1
}
stage=checking-new-slot
wait_healthy "$target"
systemctl enable "$target_unit"

# Both components share Nginx; keep this lock through validation and restoration.
exec 8>/run/lock/silmu-nginx.lock
flock -w 30 8
stage=switching-nginx
config_changed=1
sed "s/server 127.0.0.1:$active;/server 127.0.0.1:$target;/" "$backup" > "$UPSTREAM.next"
mv "$UPSTREAM.next" "$UPSTREAM"
nginx -t
nginx -s reload
stage=checking-proxy
sleep 2
wait_healthy "$PROXY_PORT"
healthy "$PROXY_PORT"

# A reload drains old workers. Never stop the old app while workers still use it.
stage=draining
if ! drain_workers; then
  stage=completed-old-slot-retained
  write_status SUCCESS
  committed=1
  echo 'New release is healthy; old slot retained because Nginx workers are still draining.'
  exit 0
fi
stage=completed
write_status SUCCESS
committed=1
systemctl disable "$old_unit" || true
systemctl stop "$old_unit" || echo "Previous slot $old_unit still runs; inspect systemd." >&2
rm -f "$backup"
echo "DEPLOY_RESULT=SUCCESS component=$COMPONENT version=$VERSION port=$target"
