#!/bin/sh
#
# Copyright (C) 2015 The Gravitee team (http://gravitee.io)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#         http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# Exercise real read-only bind mounts against the same Nginx test as the stock image.
set -eu
image=${1:-portal-routing-test}
tests=$(cd "$(dirname "$0")" && pwd)
fixtures=$(mktemp -d)
trap 'rm -rf "$fixtures"' EXIT

run_image() {
    docker run --rm --pull never --network none --read-only --tmpfs /rw.mount:uid=101,gid=101,size=120m \
        --entrypoint /bin/sh "$@"
}

check_mounts() {
    classic=$1
    next=$2
    shift 2
    echo "Checking config mounts (resolver=$resolver): ${*:-image defaults}"
    for mount in "$@"; do
        case "$mount" in
            classic) path=classic/assets ;;
            next) path=next/assets ;;
            legacy-classic) path=assets ;;
            legacy-next) path=next/browser/assets ;;
        esac
        printf '{"baseURL":"https://%s.example/portal","literal":"$UNRELATED"}\n' "$mount" > "$fixtures/$mount"
        chmod 644 "$fixtures/$mount"
        shift
        set -- "$@" --mount "type=bind,src=$fixtures/$mount,dst=/usr/share/nginx/html/$path/config.json,readonly"
    done

    run_image -e "PORTAL_UI_RESOLVER_ENABLED=$resolver" --mount "type=bind,src=$tests,dst=/tests,readonly" "$@" \
        -e PORTAL_ENVIRONMENT_ID=TEST \
        -e PORTAL_API_INTERNAL_URL=http://127.0.0.1:19083/portal -e UNRELATED=must-not-be-expanded \
        "$image" -ec '
            sh /tests/routing.sh
            for ui in classic next; do
                file=/rw.mount/www/$ui/assets/config.json
                if [ "$1" = image ]; then
                    grep -Fq "$PORTAL_API_URL" "$file"
                else
                    grep -Fq "https://$1.example/portal" "$file"
                    grep -Fq "\$UNRELATED" "$file"
                fi
                shift
            done
            test ! -e /rw.mount/www/next/browser
        ' check "$classic" "$next" > "$fixtures/output" 2>&1 || {
            echo "Portal startup, routing or config verification failed for $classic / $next." >&2
            exit 1
        }
    if [ "$resolver" = false ]; then
        grep -Fq 'Portal UI resolver disabled' "$fixtures/output"
    fi
    for ui in classic next; do
        expected=0
        case "$ui" in classic) source=$classic ;; next) source=$next ;; esac
        if [ "$source" = "legacy-$ui" ]; then expected=1; fi
        test "$(grep -c "Deprecated $ui Portal configuration mount" "$fixtures/output" || true)" -eq "$expected"
    done
    if grep -Eq 'must-not-be-expanded|[.]example/portal' "$fixtures/output"; then
        echo 'Unexpected configuration value in container output.' >&2
        exit 1
    fi
}

for resolver in true false; do
    check_mounts image image
    check_mounts classic next classic next
    check_mounts legacy-classic image legacy-classic
    check_mounts image legacy-next legacy-next
    check_mounts legacy-classic legacy-next legacy-classic legacy-next
    check_mounts classic legacy-next classic legacy-next
    check_mounts legacy-classic next legacy-classic next
    check_mounts legacy-classic legacy-next classic next legacy-classic legacy-next
done

# Reuse the same image and writable volume through a complete operator rollback and recovery.
run_image --mount "type=bind,src=$tests,dst=/tests,readonly" \
    -e DEFAULT_PORTAL=next -e PORTAL_API_INTERNAL_URL=http://127.0.0.1:19083/portal \
    -e PORTAL_BASE_HREF=/apim-portal/ -e IPV4_ONLY=true "$image" -ec '
        sh /tests/routing.sh
        PORTAL_UI_RESOLVER_ENABLED=false sh /tests/routing.sh
        PORTAL_UI_RESOLVER_ENABLED=true sh /tests/routing.sh
    '

for value in '' FALSE invalid; do
    if run_image -e "PORTAL_UI_RESOLVER_ENABLED=$value" "$image" -ec 'timeout 10 sh /portal-run.sh' > "$fixtures/output" 2>&1; then
        echo 'Unexpected startup with an invalid resolver flag.' >&2
        exit 1
    fi
    grep -Fq 'Invalid PORTAL_UI_RESOLVER_ENABLED' "$fixtures/output"
done

# A local or relative browser URL alone preserves the legacy deployment default.
# A configured but unreachable resolver must fail instead of silently changing the UI.
check_deployment() {
    echo "Checking deployment: $1 (resolver=${5-true})"
    run_image -e "PORTAL_API_URL=$2" -e "PORTAL_UI_RESOLVER_ENABLED=${5-true}" \
        -e "DEFAULT_PORTAL=$3" -e "PORTAL_API_INTERNAL_URL=$4" "$image" -ec '
        sh /portal-run.sh &
        pid=$!
        trap "kill $pid 2>/dev/null || true" EXIT
        base=http://127.0.0.1:$HTTP_PORT
        curl -fs --retry 5 --retry-connrefused --retry-delay 1 "$base/_portal-health" > /dev/null
        if [ -z "$PORTAL_API_INTERNAL_URL" ]; then
            test "$(curl -sS -o /dev/null -w "%{http_code}" "$base/portal/ui/bootstrap")" = 404
        fi
        for path in / /assets/config.json /next/ /next/assets/config.json; do
            code=$(curl -sS -o /rw.mount/body -w "%{http_code}" "$base$path")
            if [ "$1" = unavailable ]; then
                test "$code" = 502
                continue
            fi
            test "$code" = 200
            case "$path" in /next/*) ui=next ;; *) ui=$1 ;; esac
            case "$path" in
                */config.json) cmp /rw.mount/body "/rw.mount/www/$ui/assets/config.json" ;;
                *) grep -Fq "=\"/static-$ui/" /rw.mount/body ;;
            esac
        done
    ' check "$1"
}

check_deployment classic http://localhost:8083/portal classic ''
check_deployment next /portal next ''
check_deployment classic /portal invalid ''
check_deployment unavailable /portal next http://127.0.0.1:19089/portal
check_deployment next /portal next http://127.0.0.1:19089/portal false
check_deployment classic /portal invalid http://127.0.0.1:19089/portal false
check_deployment classic /portal '' '' false

# Disabling UI resolution must not bypass validation of the API proxy target.
if run_image -e PORTAL_UI_RESOLVER_ENABLED=false -e PORTAL_API_INTERNAL_URL=relative \
    "$image" -ec 'timeout 10 sh /portal-run.sh' > "$fixtures/output" 2>&1; then
    echo 'Unexpected startup with an invalid API upstream.' >&2
    exit 1
fi
grep -Fq 'The Portal API upstream must be an absolute HTTP(S) URL' "$fixtures/output"

# An empty mounted file must not be silently replaced with the image configuration.
touch "$fixtures/empty"
chmod 644 "$fixtures/empty"
for ui in classic next; do
    if run_image --mount "type=bind,src=$fixtures/empty,dst=/usr/share/nginx/html/$ui/assets/config.json,readonly" \
        "$image" -ec 'timeout 10 sh /portal-run.sh' > "$fixtures/output" 2>&1; then
        echo "Unexpected startup with an empty $ui configuration." >&2
        exit 1
    fi
    grep -Fq "Missing or unreadable $ui Portal configuration." "$fixtures/output"
done
echo 'Portal configuration mount checks passed'
