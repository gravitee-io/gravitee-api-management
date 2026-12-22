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

set -eu

resolver_enabled=${PORTAL_UI_RESOLVER_ENABLED-true}
case "$resolver_enabled" in
    true|false) ;;
    *) echo "Invalid PORTAL_UI_RESOLVER_ENABLED. Expected true or false." >&2; exit 1 ;;
esac

html=/usr/share/nginx/html
templates=/etc/nginx/portal
www=/rw.mount/www
conf=/rw.mount/nginx
mkdir -p "$www" "$conf"

# A pod restart can reuse /rw.mount. Never overlay an older UI with a new build.
stage=$(mktemp -d "$www/.portal-XXXXXXXX")
trap 'rm -rf "$stage"' EXIT

prepare_portal() {
    ui=$1
    legacy=$2
    mkdir "$stage/$ui"
    for source in "$html/$ui"/*; do
        # The browser directory may be created by a legacy Next config mount.
        [ "$source" = "$html/next/browser" ] || cp -R "$source" "$stage/$ui/"
    done

    file="$html/$ui/assets/config.json"
    if [ -e "$legacy" ] || [ -L "$legacy" ]; then
        echo "Deprecated $ui Portal configuration mount detected. Use $file." >&2
        file=$legacy
    fi
    if [ ! -f "$file" ] || [ ! -s "$file" ] || [ ! -r "$file" ]; then
        echo "Missing or unreadable $ui Portal configuration." >&2
        exit 1
    fi
    target="$stage/$ui/assets/config.json"
    envsubst '$PORTAL_API_URL' < "$file" > "$target.tmp"
    mv "$target.tmp" "$target"
}

prepare_portal classic "$html/assets/config.json"
prepare_portal next "$html/next/browser/assets/config.json"

case "${DEFAULT_PORTAL:-classic}" in
    classic|next) DEFAULT_PORTAL=${DEFAULT_PORTAL:-classic} ;;
    *) echo "Invalid DEFAULT_PORTAL. Using classic." >&2; DEFAULT_PORTAL=classic ;;
esac
export DEFAULT_PORTAL

PORTAL_BASE_HREF=${PORTAL_BASE_HREF:-/}
case "$PORTAL_BASE_HREF" in
    *[!a-zA-Z0-9_./~-]*|*//*|*/../*|*/./*|*/..|*/.) echo "Invalid PORTAL_BASE_HREF." >&2; exit 1 ;;
    /*) export PORTAL_BASE_HREF="${PORTAL_BASE_HREF%/}/" ;;
    *) echo "PORTAL_BASE_HREF must start with a slash." >&2; exit 1 ;;
esac

# Use the same deployment scope for HTML selection and the browser's subsequent bootstrap.
case "${PORTAL_API_URL:-}" in
    */environments/*)
        scope=${PORTAL_API_URL#*/environments/}
        PORTAL_ENVIRONMENT_ID=${PORTAL_ENVIRONMENT_ID:-${scope%%/*}}
        ;;
esac
export PORTAL_ENVIRONMENT_ID=${PORTAL_ENVIRONMENT_ID:-}
case "$PORTAL_ENVIRONMENT_ID" in
    *[!a-zA-Z0-9_.~-]*|.|..) echo "Invalid PORTAL_ENVIRONMENT_ID." >&2; exit 1 ;;
esac

# Legacy deployments may have only a browser-relative or loopback URL.
# Never infer a fallback from the outcome of an upstream request.
if [ -z "${PORTAL_API_INTERNAL_URL:-}" ]; then
    case "${PORTAL_API_URL:-}" in
        ''|/*|http://localhost[:/]*|https://localhost[:/]*|http://127.0.0.1[:/]*|https://127.0.0.1[:/]*) ;;
        *) PORTAL_API_INTERNAL_URL=${PORTAL_API_URL%%/environments/*} ;;
    esac
fi
if [ -n "${PORTAL_API_INTERNAL_URL:-}" ]; then
    export PORTAL_API_INTERNAL_URL="${PORTAL_API_INTERNAL_URL%/}"
    case "$PORTAL_API_INTERNAL_URL" in
        *[!a-zA-Z0-9_./:~\[\]-]*|*/../*|*/..|*/./*|*/.) echo "Invalid Portal API upstream." >&2; exit 1 ;;
    esac
    if ! printf '%s\n' "$PORTAL_API_INTERNAL_URL" | grep -Eq '^https?://([a-zA-Z0-9_.-]+|\[[a-fA-F0-9:]+\])(:[0-9]+)?(/.*)?$'; then
        echo "The Portal API upstream must be an absolute HTTP(S) URL." >&2
        exit 1
    fi
    authority=${PORTAL_API_INTERNAL_URL#*://}
    export PORTAL_API_ORIGIN="${PORTAL_API_INTERNAL_URL%%:*}://${authority%%/*}"
    export PORTAL_API_PATH="${PORTAL_API_INTERNAL_URL#"$PORTAL_API_ORIGIN"}"
    envsubst '$PORTAL_API_INTERNAL_URL' < "$templates/portal-api.conf" > "$conf/api.inc"
    case "$PORTAL_API_ORIGIN" in
        https://*) cat >> "$conf/api.inc" <<'TLS'
proxy_ssl_server_name on;
proxy_ssl_verify on;
proxy_ssl_trusted_certificate /etc/ssl/certs/ca-certificates.crt;
TLS
        ;;
    esac
else
    echo 'location ^~ /portal/ { return 404; }' > "$conf/api.inc"
fi

# Disabling UI resolution must leave the Portal API proxy available for bootstrap and login.
if [ "$resolver_enabled" = true ] && [ -n "${PORTAL_API_INTERNAL_URL:-}" ]; then
    envsubst '$PORTAL_API_ORIGIN $PORTAL_API_PATH $PORTAL_ENVIRONMENT_ID' < "$templates/portal-routing.conf" > "$conf/routing.inc"
else
    if [ "$resolver_enabled" = false ]; then
        echo "Portal UI resolver disabled. Using DEFAULT_PORTAL=$DEFAULT_PORTAL." >&2
    else
        echo "No container-reachable Portal API URL configured. Using DEFAULT_PORTAL. Set PORTAL_API_INTERNAL_URL to enable environment selection." >&2
    fi
    cat > "$conf/routing.inc" <<'LEGACY'
rewrite ^/next/assets/config\.json$ /_portal-internal/next/config.json last;
rewrite ^/next/(build\.json|oauth2-redirect\.html)$ /_portal-internal/next/$1 last;
rewrite ^/next(?:/|$) /_portal-internal/next/prefixed/index.html last;
rewrite ^/assets/config\.json$ /_portal-internal/default/config.json last;
rewrite ^/(build\.json|oauth2-redirect\.html)$ /_portal-internal/default/$1 last;
rewrite ^ /_portal-internal/default/index.html last;
LEGACY
fi

envsubst '$HTTP_PORT $HTTPS_PORT $SERVER_NAME $ALLOWED_FRAME_ANCESTOR_URLS $PORTAL_BASE_HREF $DEFAULT_PORTAL' \
    < "$templates/default.conf" > "$conf/default.tmp"
if [ "${IPV4_ONLY:-false}" = true ]; then
    sed -i '/listen \[::\]/d; /server_name/a\    add_header X-Frame-Options "SAMEORIGIN" always;' "$conf/default.tmp"
fi
if [ "${FRAME_PROTECTION_ENABLED:-true}" = false ]; then
    sed -i '/Content-Security-Policy/d' "$conf/default.tmp"
fi
mv "$conf/default.tmp" "$conf/default.conf"
/usr/sbin/nginx -t

# Publish only the two generated directories after both configs and Nginx have been checked.
for ui in classic next; do
    if [ -e "$www/$ui" ] || [ -L "$www/$ui" ]; then
        mv "$www/$ui" "$stage/previous-$ui"
    fi
    mv "$stage/$ui" "$www/$ui"
done
rm -rf "$stage"
trap - EXIT
exec /usr/sbin/nginx -g 'daemon off;'
