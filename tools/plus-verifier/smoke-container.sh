#!/usr/bin/env bash
set -euo pipefail

image=${1:?Container-Image angeben}
test "$(docker run --rm "$image" id -u)" = 65532
container=$(docker run -d --read-only --tmpfs /tmp:rw,noexec,nosuid,size=16m \
    --cap-drop=ALL --security-opt=no-new-privileges -e PORT=8092 -p 127.0.0.1::8092 "$image")
trap 'docker rm -f "$container" >/dev/null' EXIT
port=$(docker port "$container" 8092/tcp)
url="http://$port"
for attempt in {1..20}; do
    if curl --noproxy '*' -fsS "$url/healthz" >/dev/null 2>&1; then break; fi
    sleep 1
done
test "$(curl --noproxy '*' -sS -o /dev/null -w '%{http_code}' "$url/healthz")" = 204
test "$(curl --noproxy '*' -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
    -d '{}' "$url/plus/v1/verify")" = 503
