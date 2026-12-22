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

# Run in the disposable Portal UI image with the test directory mounted at /tests.
set -eu
mkdir -p /rw.mount/nginx
envsubst '$HTTP_PORT $PORTAL_ENVIRONMENT_ID' < /tests/resolver.conf > /rw.mount/nginx/test.conf
# Simulate a reused writable volume containing files removed by an image upgrade.
mkdir -p /rw.mount/www/classic/assets /rw.mount/www/next/static-next
echo stale > /rw.mount/www/classic/assets/gio-icons.svg
echo stale > /rw.mount/www/next/static-next/retired.js
: > /rw.mount/requests.log
sh /portal-run.sh &
pid=$!
trap 'kill "$pid" 2>/dev/null || true; wait "$pid" || true' EXIT
base=http://127.0.0.1:$HTTP_PORT
curl -fs --retry 5 --retry-connrefused --retry-delay 1 "$base/classic/" >/dev/null

if [ "$PORTAL_BASE_HREF" = /apim-portal/ ]; then
    base=http://127.0.0.1:19084/apim-portal
fi

check() {
    status=$(curl -sS -o /rw.mount/body -D /rw.mount/headers -w '%{http_code}' \
        -H "Host: $1" -H 'Authorization: Bearer test' -H 'Cookie: session=test' \
        -H 'X-Forwarded-Host: fake.example' -H 'X-Portal-Original-Path: /forged' \
        -H 'Forwarded: host=fake.example' -H 'X-Forwarded-Prefix: /fake' -H 'X-Portal-Environment-Id: FORGED' \
        -H 'Referer: https://fake.example/' "$base$2")
    if [ "$status" != "$3" ]; then echo "$1$2: expected $3, received $status" >&2; exit 1; fi
    if grep -qi '^X-Accel-Redirect:' /rw.mount/headers; then exit 1; fi
}
document() {
    check "$1" "$2" 200
    grep -Fq "<base href=\"$PORTAL_BASE_HREF$3\"" /rw.mount/body
    grep -Fq "=\"${PORTAL_BASE_HREF}static-$4/" /rw.mount/body
    grep -qi '^Cache-Control: private, no-store' /rw.mount/headers
}
next=next.example:8443
resolver=${PORTAL_UI_RESOLVER_ENABLED-true}
case ${DEFAULT_PORTAL:-classic} in
    next) inherited=next ;;
    *) inherited=classic ;;
esac
# The public prefix has already been removed by ingress. SPA reloads must keep their entry
# and the resolver must never receive the login query string.
for host in classic.example "$next"; do
    case "$host" in
        classic.example) selected=classic ;;
        *) selected=next ;;
    esac
    if [ "$resolver" = false ]; then selected=$inherited; fi
    for route in / /index.html /catalog '/catalog/api/123?tab=details&filter=a%2Fb' /applications; do
        document "$host" "$route" '' "$selected"
        document "$host" "/classic$route" classic/ classic
        document "$host" "/next$route" next/ next
    done
    for confirmation in user/registration user/resetPassword user/invitation log-in/reset-password; do
        route="/$confirmation/confirm/testHeader.test_Payload.test-Signature?from=email"
        document "$host" "$route" '' "$selected"
        document "$host" "/classic$route" classic/ classic
        document "$host" "/next$route" next/ next
    done
    document "$host" '/user/login?code=test&state=opaque' '' "$selected"
    document "$host" '/log-in?code=test&state=opaque' '' "$selected"
    document "$host" '/classic/user/login?code=test&state=opaque' classic/ classic
    document "$host" '/next/log-in?code=test&state=opaque' next/ next
    check "$host" '/next/oauth2-redirect.html?code=test&state=opaque' 200
    grep -Fq "src=\"${PORTAL_BASE_HREF}static-next/oauth2-redirect.js\"" /rw.mount/body
    check "$host" '/classic/oauth2-redirect.html?code=test&state=opaque' 200
    cmp /rw.mount/body /rw.mount/www/classic/oauth2-redirect.html
    check "$host" /assets/config.json 200
    cmp /rw.mount/body "/rw.mount/www/$selected/assets/config.json"
    grep -qi '^Cache-Control: private, no-store' /rw.mount/headers
    check "$host" /build.json 200
    cmp /rw.mount/body "/rw.mount/www/$selected/build.json"
    check "$host" '/oauth2-redirect.html?code=test&state=opaque' 200
    grep -qi '^Cache-Control: private, no-store' /rw.mount/headers
    if [ "$selected" = next ]; then
        grep -Fq "${PORTAL_BASE_HREF}static-next/oauth2-redirect.js" /rw.mount/body
    else
        grep -Fq 'src="oauth2-redirect.js"' /rw.mount/body
    fi
done
document inherit.example / '' "$inherited"
check inherit.example /assets/config.json 200
cmp /rw.mount/body "/rw.mount/www/$inherited/assets/config.json"
check "$next" /next/assets/config.json 200
cmp /rw.mount/body /rw.mount/www/next/assets/config.json
if [ "$resolver" = false ]; then
    document unavailable.example / '' "$inherited"
    document disabled.example /next/ next/ next
else
    check unknown.example / 404
    check disabled.example /next/ 404
    check disabled.example /next/user/registration/confirm/testHeader.payload.signature 404
    check unavailable.example / 503
    check "$next" /catalog/bad%250apath 400
fi
check "$next" '/portal/ui/bootstrap?environmentId=TEST&host=next.example%3A8443' 200
grep -qi '^Cache-Control: private, no-store' /rw.mount/headers
test "$(cat /rw.mount/body)" = API
curl -fsSI -H "Host: $next" "$base/" | grep -qi '^Content-Type: text/html'
before=$(wc -l < /rw.mount/requests.log)
document "$next" /classic/ classic/ classic
check "$next" /_portal-health 204
check "$next" /classic/assets/config.json 200
cmp /rw.mount/body /rw.mount/www/classic/assets/config.json
check "$next" /assets/gio-icons.svg 200
cmp /rw.mount/body /usr/share/nginx/html/next/assets/gio-icons.svg
grep -qi '^Content-Type: image/svg+xml' /rw.mount/headers
check "$next" /static-next/retired.js 404
check "$next" /assets/i18n/en.json 200
check "$next" /assets/images/gravitee-loader.gif 200
check "$next" /icons/action.svg 200
check "$next" /classic/icons/action.svg 200
check "$next" /next/assets/gio-icons.svg 200
for script in /oauth2-redirect.js /classic/oauth2-redirect.js /static-next/oauth2-redirect.js; do
    check "$next" "$script" 200
    grep -qi '^Content-Type: application/javascript' /rw.mount/headers
    case "$script" in
        /static-next/*) cmp /rw.mount/body /rw.mount/www/next/static-next/oauth2-redirect.js ;;
        *) cmp /rw.mount/body /rw.mount/www/classic/oauth2-redirect.js ;;
    esac
done
for ui in classic next; do
    for glob in 'main*.js' 'styles*.css' 'media/*.woff2'; do
        set -- /rw.mount/www/"$ui"/static-"$ui"/$glob
        check "$next" "/${1#/rw.mount/www/*/}" 200
        cmp /rw.mount/body "$1"
        case "$glob" in
            main*) grep -qi '^Content-Type: application/javascript' /rw.mount/headers ;;
            media*) grep -qi '^Content-Type: font/woff2' /rw.mount/headers ;;
            styles*) grep -qi '^Content-Type: text/css' /rw.mount/headers ;;
        esac
    done
done
for uri in /_portal-internal/classic/index.html /_portal-internal/next/config.json /_portal-internal/default/build.json \
    /static-classic/missing.js /static-next/missing.css /assets/not-found /icons/missing.svg /next/assets/missing.json \
    /user/registration/confirm/missing.js /next/log-in/reset-password/confirm/testHeader.bad.js.map \
    /classic/user/other/confirm/testHeader.payload.signature /user/registration/confirm/testHeader.payload.signature/missing.js \
    /classic/assets/gio-icons.svg /next/assets/images/gravitee-loader.gif /next/browser/assets/config.json /missing.js; do
    check "$next" "$uri" 404
done
test "$before" = "$(wc -l < /rw.mount/requests.log)"
if [ "$resolver" = false ]; then
    test "$(cat /rw.mount/requests.log)" = /portal/ui/bootstrap
else
    grep -Fxq '/portal/ui/_routing' /rw.mount/requests.log
fi
echo "Portal routing checks passed ($PORTAL_BASE_HREF, $inherited, resolver=$resolver)"
