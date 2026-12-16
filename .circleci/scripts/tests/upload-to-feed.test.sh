#!/usr/bin/env bash
# Tests of .circleci/scripts/upload-to-feed.sh against a fake feed: a curl on the PATH that answers as the Azure
# Artifacts Maven feed does (202 on a new file, 409 on any file already there, checksums and maven-metadata.xml
# accepted and ignored, SHA-1 served in upper case), plus scripted failures.
#
# Run from anywhere: .circleci/scripts/tests/upload-to-feed.test.sh
set -Eeuo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPT="${HERE}/../upload-to-feed.sh"

failures=0
pass() { echo "ok   - $1"; }
fail() { echo "FAIL - $1"; failures=$((failures + 1)); }

assert_eq() {
  local description="$1" expected="$2" actual="$3"
  if [[ "${expected}" == "${actual}" ]]; then
    pass "${description}"
  else
    fail "${description}"
    echo "       expected: ${expected}"
    echo "       actual:   ${actual}"
  fi
}

WORK="$(mktemp -d)"
# The keeper orb exports a PATH frozen at install time into BASH_ENV, which every non-interactive bash
# sources: run under one, so a test that lets it through loses the fake curl here as it does in CI.
printf 'export PATH=/usr/bin:/bin\n' >"${WORK}/bash_env"
export BASH_ENV="${WORK}/bash_env"
trap 'rm -rf "${WORK}"' EXIT

FEED_URL="https://feed.test/maven/v1"

# The fake curl. State lives in $FAKE: store/ holds the files the feed has, plan holds scripted answers
# ("<METHOD> <path> <answer>", consumed in order), requests logs "<METHOD> <path> <token>", valid_token, when
# present, is the only token accepted.
mkdir -p "${WORK}/bin"
cat >"${WORK}/bin/curl" <<'FAKE'
#!/usr/bin/env bash
set -uo pipefail
printf '%s\n' "$*" >>"${FAKE}/argv"
out=/dev/null write_out="" upload="" user="" url=""
while (($#)); do
  case "$1" in
    -o) out="$2"; shift 2 ;;
    -w) write_out="$2"; shift 2 ;;
    -T) upload="$2"; shift 2 ;;
    -u) user="$2"; shift 2 ;;
    -K)
      [[ "$2" == - ]] && user=$(sed -n 's/^user = "\(.*\)"$/\1/p')
      shift 2
      ;;
    --connect-timeout | --max-time | -H) shift 2 ;;
    -*) shift ;;
    *) url="$1"; shift ;;
  esac
done
path="${url#"${FAKE_URL}"/}"
method=GET
[[ -n "${upload}" ]] && method=PUT
token="${user#ci:}"
echo "${method} ${path} ${token}" >>"${FAKE}/requests"

answer() { # <code> [body]
  printf '%s' "${2:-}" >"${out}"
  [[ -n "${write_out}" ]] && printf '%s' "$1"
  return 0
}
store() { mkdir -p "$(dirname "${FAKE}/store/${path}")" && cp "${upload}" "${FAKE}/store/${path}"; }
sha1() { if command -v sha1sum >/dev/null; then sha1sum "$1"; else shasum -a 1 "$1"; fi | cut -c1-40; }

planned=$(grep -m1 -n "^${method} ${path} " "${FAKE}/plan" 2>/dev/null || true)
if [[ -n "${planned}" ]]; then
  line="${planned%%:*}"
  sed -i.bak "${line}d" "${FAKE}/plan"
  case "${planned##* }" in
    000) printf '000'; echo "curl: (28) Operation timed out" >&2; exit 28 ;;
    000-stored) store; printf '000'; echo "curl: (28) Operation timed out" >&2; exit 28 ;;
    202-lost) answer 202; exit 0 ;;
    *) answer "${planned##* }" '{"message":"scripted"}'; exit 0 ;;
  esac
fi

if [[ -f "${FAKE}/valid_token" && "${token}" != "$(cat "${FAKE}/valid_token")" ]]; then
  answer 401 '{"message":"expired"}'
  exit 0
fi

case "${method} ${path}" in
  PUT\ *.sha1 | PUT\ *.md5 | PUT\ *maven-metadata.xml*) answer 202 ;;
  PUT\ *)
    if [[ -f "${FAKE}/store/${path}" ]]; then
      answer 409 "{\"message\":\"The feed already contains file '${path##*/}'.\"}"
    else
      store
      answer 202
    fi
    ;;
  GET\ *.sha1)
    if [[ -f "${FAKE}/store/${path%.sha1}" ]]; then
      answer 200 "$(sha1 "${FAKE}/store/${path%.sha1}" | tr '[:lower:]' '[:upper:]')"
    else
      answer 404
    fi
    ;;
  *) answer 404 ;;
esac
FAKE
chmod +x "${WORK}/bin/curl"

# A token command that hands out tok-1, tok-2, ... and makes the last one the only one accepted.
cat >"${WORK}/token.sh" <<'TOKEN'
#!/usr/bin/env bash
n=$(($(cat "${FAKE}/token_count" 2>/dev/null || echo 0) + 1))
echo "${n}" >"${FAKE}/token_count"
[[ -f "${FAKE}/rotate_tokens" ]] && echo "tok-${n}" >"${FAKE}/valid_token"
echo "tok-${n}"
TOKEN

G=io/gravitee/am/probe
V=4.14.6

# new_case <name>: a fresh feed and a fresh staging directory holding one module, checksums and metadata included.
new_case() {
  export FAKE="${WORK}/$1/feed"
  STAGING="${WORK}/$1/staging"
  mkdir -p "${FAKE}/store" "${STAGING}/${G}/${V}"
  : >"${FAKE}/requests"
  : >"${FAKE}/plan"
  echo "<project>$1</project>" >"${STAGING}/${G}/${V}/probe-${V}.pom"
  echo "jar of $1" >"${STAGING}/${G}/${V}/probe-${V}.jar"
  echo "signature of $1" >"${STAGING}/${G}/${V}/probe-${V}.jar.asc"
  for f in "${STAGING}/${G}/${V}"/*; do
    echo checksum >"${f}.sha1"
    echo checksum >"${f}.md5"
  done
  echo '<metadata/>' >"${STAGING}/${G}/maven-metadata.xml"
  echo checksum >"${STAGING}/${G}/maven-metadata.xml.sha1"
}

# feed_has <relative path> <content>: the feed already holds that file.
feed_has() {
  mkdir -p "$(dirname "${FAKE}/store/$1")"
  printf '%s\n' "$2" >"${FAKE}/store/$1"
}

run_upload() {
  env -u BASH_ENV PATH="${WORK}/bin:${PATH}" FAKE="${FAKE}" FAKE_URL="${FEED_URL}" FEED_MAVEN="${FEED_URL}" UPLOAD_STAGING="${STAGING}" \
    OUT="${FAKE}/out" TOKEN_COMMAND="bash ${WORK}/token.sh" UPLOAD_PARALLEL="${PARALLEL:-4}" \
    UPLOAD_BACKOFF=0 VERIFY_TIMEOUT="${VERIFY_TIMEOUT:-5}" VERIFY_INTERVAL=1 "$@" bash "${SCRIPT}" \
    >"${FAKE}/log" 2>&1
}

puts() { grep -c "^PUT " "${FAKE}/requests" || true; }
puts_of() { grep -c "^PUT $1 " "${FAKE}/requests" || true; }
status_of() { awk -F'\t' -v p="$1" '$2 == p { print $1 }' "${FAKE}/out/upload.tsv"; }

POM="${G}/${V}/probe-${V}.pom"
JAR="${G}/${V}/probe-${V}.jar"
ASC="${G}/${V}/probe-${V}.jar.asc"

# --- Which files are sent -----------------------------------------------------------------------------------

# shellcheck source=SCRIPTDIR/../upload-to-feed.sh
UPLOAD_LIB_ONLY=1 source "${SCRIPT}"
for kept in a/b/1.0/x-1.0.pom a/b/1.0/x-1.0.jar a/b/1.0/x-1.0-sources.jar a/b/1.0/x-1.0.jar.asc a/b/1.0/x-1.0.zip; do
  if is_uploaded_file "${kept}"; then pass "sends ${kept}"; else fail "sends ${kept}"; fi
done
for skipped in a/b/1.0/x-1.0.jar.sha1 a/b/1.0/x-1.0.jar.md5 a/b/1.0/x-1.0.pom.sha256 a/b/1.0/x-1.0.pom.sha512 \
  a/b/maven-metadata.xml a/b/maven-metadata.xml.sha1 a/b/1.0/x-1.0.jar.asc.md5; do
  if is_uploaded_file "${skipped}"; then fail "skips ${skipped}"; else pass "skips ${skipped}"; fi
done

# --- A first upload sends the files only, then reads every one back ---------------------------------------

new_case first
run_upload && code=0 || code=$?
assert_eq "first upload: succeeds" 0 "${code}"
assert_eq "first upload: three PUTs, no checksum nor metadata" 3 "$(puts)"
assert_eq "first upload: the jar is uploaded" uploaded "$(status_of "${JAR}")"
assert_eq "first upload: every file read back" 3 "$(grep -c '^GET .*\.sha1 ' "${FAKE}/requests")"

# --- A rerun skips what is already there, identical -------------------------------------------------------

new_case rerun
feed_has "${JAR}" "jar of rerun"
run_upload && code=0 || code=$?
assert_eq "rerun: succeeds" 0 "${code}"
assert_eq "rerun: the jar already there is skipped" "already there" "$(status_of "${JAR}")"
assert_eq "rerun: the pom is uploaded" uploaded "$(status_of "${POM}")"

# --- A different file already in the feed fails the upload ------------------------------------------------

new_case different
feed_has "${JAR}" "another jar"
run_upload && code=0 || code=$?
assert_eq "different: fails" 1 "${code}"
assert_eq "different: reported as such" different "$(status_of "${JAR}")"
assert_eq "different: the other files are still sent" uploaded "$(status_of "${POM}")"

# --- Transient failures are retried ------------------------------------------------------------------------

new_case transient
printf 'PUT %s 503\nPUT %s 500\n' "${JAR}" "${JAR}" >"${FAKE}/plan"
run_upload && code=0 || code=$?
assert_eq "503 then 500: succeeds" 0 "${code}"
assert_eq "503 then 500: three PUTs of the jar" 3 "$(puts_of "${JAR}")"

new_case timeout
printf 'PUT %s 000-stored\n' "${JAR}" >"${FAKE}/plan"
run_upload && code=0 || code=$?
assert_eq "timeout after the feed stored the file: succeeds" 0 "${code}"
assert_eq "timeout after the feed stored the file: the 409 is recognized" "already there" "$(status_of "${JAR}")"

new_case permanent
for _ in 1 2 3 4 5 6 7 8 9 10; do echo "PUT ${JAR} 503"; done >"${FAKE}/plan"
run_upload UPLOAD_MAX_ATTEMPTS=4 && code=0 || code=$?
assert_eq "permanent 503: fails" 1 "${code}"
assert_eq "permanent 503: gives up after 4 attempts" 4 "$(puts_of "${JAR}")"

new_case forbidden
echo "PUT ${JAR} 403" >"${FAKE}/plan"
run_upload && code=0 || code=$?
assert_eq "403: fails" 1 "${code}"
assert_eq "403: not retried" 1 "$(puts_of "${JAR}")"

# --- The token is fetched again on a 401, once for all workers -----------------------------------------------

new_case expired
touch "${FAKE}/rotate_tokens"
echo tok-0 >"${FAKE}/valid_token" # Any token the script fetches is accepted, until rotated below.
run_upload && code=0 || code=$?
assert_eq "no 401: a single token" 1 "$(cat "${FAKE}/token_count")"

new_case expired-midway
touch "${FAKE}/rotate_tokens"
for f in a b c d e f g h; do echo "$f" >"${STAGING}/${G}/${V}/probe-${V}-$f.jar"; done
# The first token is refused from the start: every worker hits a 401 with it.
echo never >"${FAKE}/valid_token"
rm "${FAKE}/rotate_tokens"
cat >"${FAKE}/../token-first.sh" <<EOF
#!/usr/bin/env bash
n=\$((\$(cat "${FAKE}/token_count" 2>/dev/null || echo 0) + 1))
echo "\${n}" >"${FAKE}/token_count"
[[ \${n} -ge 2 ]] && echo "tok-\${n}" >"${FAKE}/valid_token"
echo "tok-\${n}"
EOF
PARALLEL=6 run_upload TOKEN_COMMAND="bash ${FAKE}/../token-first.sh" && code=0 || code=$?
assert_eq "401 for every worker: succeeds" 0 "${code}"
assert_eq "401 for every worker: the token is fetched again once" 2 "$(cat "${FAKE}/token_count")"
if grep -q "tok-1\|tok-2" "${FAKE}/log" "${FAKE}/out"/* 2>/dev/null; then
  fail "the token appears neither in the log nor in the reports"
else
  pass "the token appears neither in the log nor in the reports"
fi

new_case aged
run_upload TOKEN_MAX_AGE=0 && code=0 || code=$?
assert_eq "token past its age: succeeds" 0 "${code}"
if (($(cat "${FAKE}/token_count") > 1)); then pass "token past its age: fetched again"; else fail "token past its age: fetched again"; fi

# --- The read back catches a file the feed accepted and then lost -------------------------------------------

new_case lost
echo "PUT ${JAR} 202-lost" >"${FAKE}/plan"
VERIFY_TIMEOUT=2 run_upload && code=0 || code=$?
assert_eq "accepted then lost: fails" 1 "${code}"
if grep -q "${JAR}" "${FAKE}/out/verify.tsv"; then pass "accepted then lost: named"; else fail "accepted then lost: named"; fi

# --- A dry run only reads ------------------------------------------------------------------------------------

new_case dry
feed_has "${POM}" "<project>dry</project>"
feed_has "${JAR}" "another jar"
run_upload UPLOAD_DRY_RUN=true && code=0 || code=$?
assert_eq "dry run: no PUT" 0 "$(puts)"
assert_eq "dry run: fails on a different file" 1 "${code}"
assert_eq "dry run: the missing file would be uploaded" "would upload" "$(status_of "${ASC}")"
assert_eq "dry run: the identical file is already there" "already there" "$(status_of "${POM}")"
assert_eq "dry run: the different file is reported" different "$(status_of "${JAR}")"

# --- A 409 the feed cannot back with a SHA-1 fails at once -----------------------------------------------------

# The feed answers 409 for a version deleted then pushed again: no rerun can complete it, so do not wait on it.
new_case orphan-409
echo "PUT ${JAR} 409" >"${FAKE}/plan"
VERIFY_TIMEOUT=60 run_upload && code=0 || code=$?
assert_eq "409 with no file behind it: fails" 1 "${code}"
assert_eq "409 with no file behind it: reported as such" "409 with no SHA-1" "$(status_of "${JAR}")"
assert_eq "409 with no file behind it: the SHA-1 is read once, not polled" 1 "$(grep -c "^GET ${JAR}.sha1 " "${FAKE}/requests")"
if grep -q "scripted" "${FAKE}/log"; then pass "409 with no file behind it: the feed's answer is logged"; else fail "409 with no file behind it: the feed's answer is logged"; fi

# --- Paths and token on curl's command line ----------------------------------------------------------------

new_case spaced
echo "spaced" >"${STAGING}/${G}/${V}/probe-${V} spaced.jar"
run_upload && code=0 || code=$?
assert_eq "a path with a space: succeeds" 0 "${code}"
assert_eq "a path with a space: uploaded whole" uploaded "$(status_of "${G}/${V}/probe-${V} spaced.jar")"
if grep -q "tok-" "${FAKE}/argv"; then fail "the token is never on curl's command line"; else pass "the token is never on curl's command line"; fi

# --- Settings ------------------------------------------------------------------------------------------------

new_case bad-backoff
run_upload UPLOAD_BACKOFF=-1 && code=0 || code=$?
assert_eq "a negative backoff: fails" 1 "${code}"
assert_eq "a negative backoff: nothing sent" 0 "$(puts)"

# --- Nothing staged ------------------------------------------------------------------------------------------

new_case empty
rm -rf "${STAGING:?}"/*
run_upload && code=0 || code=$?
assert_eq "nothing staged: fails" 1 "${code}"

echo
if ((failures > 0)); then
  echo "${failures} failure(s)"
  exit 1
fi
echo "All tests passed."
