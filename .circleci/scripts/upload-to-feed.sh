#!/usr/bin/env bash
# Uploads to the Azure Artifacts feed the release that `mvn deploy` staged in a local directory.
#
# The feed is immutable: once a file is there it cannot be replaced, so a `mvn deploy` that fails half way leaves a
# version that no rerun can complete. This upload can be run again until it succeeds instead:
#   - a file already in the feed is skipped when it is the one staged, and fails the upload when it differs. The
#     feed answers 409 in both cases, so the staged file's SHA-1 is compared with the one the feed serves;
#   - only the files themselves are sent: the feed computes the checksums and maven-metadata.xml, and ignores
#     those sent to it;
#   - the token is fetched again every TOKEN_MAX_AGE seconds and on a 401, once for all workers: an Entra token
#     lasts about an hour, less than a slow upload;
#   - a 202 only says the feed accepted a file, so every file is read back before the upload succeeds.
#
# With UPLOAD_DRY_RUN=true nothing is sent: each file is only reported as missing, already there or different.
# Writes "<status>\t<path>" lines to $OUT/upload.tsv and $OUT/verify.tsv.
#
# Sourced with UPLOAD_LIB_ONLY=1, it only defines its functions, for the tests.
set -Eeuo pipefail
export LC_ALL=C

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SELF="${HERE}/$(basename "${BASH_SOURCE[0]}")"

STAGING="${UPLOAD_STAGING:-/tmp/release-staging}"
FEED_MAVEN="${FEED_MAVEN:-https://pkgs.dev.azure.com/graviteeio/packages/_packaging/gravitee/maven/v1}"
DRY_RUN="${UPLOAD_DRY_RUN:-false}"
PARALLEL="${UPLOAD_PARALLEL:-16}"
MAX_ATTEMPTS="${UPLOAD_MAX_ATTEMPTS:-8}"
BACKOFF="${UPLOAD_BACKOFF:-2}"
OUT="${OUT:-/tmp/feed-upload}"
TOKEN_COMMAND="${TOKEN_COMMAND:-bash ${HERE}/azure-artifacts-token.sh}"
TOKEN_MAX_AGE="${TOKEN_MAX_AGE:-2400}"
VERIFY_TIMEOUT="${VERIFY_TIMEOUT:-600}"
VERIFY_INTERVAL="${VERIFY_INTERVAL:-10}"

die() {
  echo "$*" >&2
  exit 1
}

for setting in PARALLEL MAX_ATTEMPTS BACKOFF TOKEN_MAX_AGE VERIFY_TIMEOUT VERIFY_INTERVAL; do
  [[ "${!setting}" =~ ^[0-9]+$ ]] || die "${setting} must be a whole number, not '${!setting}'."
done

is_uploaded_file() {
  case "$1" in
    *.md5 | *.sha1 | *.sha256 | *.sha512 | maven-metadata.xml | */maven-metadata.xml) return 1 ;;
    *) return 0 ;;
  esac
}

sha1_of() {
  if command -v sha1sum >/dev/null; then sha1sum "$1"; else shasum -a 1 "$1"; fi | cut -c1-40
}

# --- Token, shared by the workers through UPLOAD_TOKEN_DIR (outside $OUT, whose files are stored as artifacts) ---

# refresh_token <token found stale>: fetches a new token, unless another worker already replaced that one.
refresh_token() {
  local stale="$1" waited=0 fresh
  until mkdir "${UPLOAD_TOKEN_DIR}/lock" 2>/dev/null; do
    sleep 1
    waited=$((waited + 1))
    ((waited < 120)) || die "Gave up waiting for another worker to fetch a token."
  done
  if [[ "$(cat "${UPLOAD_TOKEN_DIR}/token" 2>/dev/null)" == "${stale}" ]]; then
    if ! fresh=$(${TOKEN_COMMAND}) || [[ -z "${fresh}" ]]; then
      rmdir "${UPLOAD_TOKEN_DIR}/lock"
      die "Could not fetch an Azure Artifacts token."
    fi
    printf '%s' "${fresh}" >"${UPLOAD_TOKEN_DIR}/token.$$"
    mv "${UPLOAD_TOKEN_DIR}/token.$$" "${UPLOAD_TOKEN_DIR}/token"
    date +%s >"${UPLOAD_TOKEN_DIR}/fetched_at"
  fi
  rmdir "${UPLOAD_TOKEN_DIR}/lock"
}

current_token() {
  if (($(date +%s) - $(cat "${UPLOAD_TOKEN_DIR}/fetched_at") >= TOKEN_MAX_AGE)); then
    refresh_token "$(cat "${UPLOAD_TOKEN_DIR}/token")"
  fi
  cat "${UPLOAD_TOKEN_DIR}/token"
}

# --- Feed requests -------------------------------------------------------------------------------------------

# feed_request <PUT|GET> <path> <response body file>: prints "<final HTTP code> <attempts>", the code being 000
# when the feed never answered. Retries what a later attempt can fix: no answer, 408, 429, 5xx, and a 401 with a
# fresh token.
feed_request() {
  local method="$1" path="$2" body="$3" attempt code token
  local -a request=(-sS -g -o "${body}" -w '%{http_code}' --connect-timeout 30 -K -)
  if [[ "${method}" == PUT ]]; then
    request+=(--max-time 600 -T "${STAGING}/${path}")
  else
    request+=(-L --max-time 120)
  fi
  for ((attempt = 1; ; attempt++)); do
    token=$(current_token)
    # The credential goes through stdin: on the command line, any process could read it.
    code=$(printf 'user = "ci:%s"\n' "${token}" | curl "${request[@]}" "${FEED_MAVEN}/${path}") || true
    case "${code}" in
      401) refresh_token "${token}" ;;
      000 | 408 | 429 | 5??) ;;
      *)
        echo "${code} ${attempt}"
        return 0
        ;;
    esac
    if ((attempt >= MAX_ATTEMPTS)); then
      echo "${code} ${attempt}"
      return 0
    fi
    local delay=$((BACKOFF << (attempt - 1)))
    ((delay <= 60)) || delay=60
    sleep $((delay + RANDOM % (BACKOFF + 1)))
  done
}

# remote_sha1 <path>: prints the SHA-1 the feed serves for that file, in lower case, or nothing when the feed does
# not have it. Fails on any other answer.
remote_sha1() {
  local body code
  body=$(mktemp)
  code=$(feed_request GET "$1.sha1" "${body}")
  code="${code%% *}"
  case "${code}" in
    200) tr '[:upper:]' '[:lower:]' <"${body}" | grep -o -m1 '[0-9a-f]\{40\}' || true ;;
    404) ;;
    *)
      rm -f "${body}"
      echo "Reading the SHA-1 of $1 from the feed: HTTP ${code}." >&2
      return 1
      ;;
  esac
  rm -f "${body}"
}

# awaited_remote_sha1 <path>: as remote_sha1, but waits up to VERIFY_TIMEOUT for the file to appear: the feed
# serves a file a few seconds after accepting it.
awaited_remote_sha1() {
  local sha1 waited=0
  while :; do
    sha1=$(remote_sha1 "$1") || return 1
    if [[ -n "${sha1}" ]] || ((waited >= VERIFY_TIMEOUT)); then
      echo "${sha1}"
      return 0
    fi
    sleep "${VERIFY_INTERVAL}"
    waited=$((waited + VERIFY_INTERVAL))
  done
}

# compare <path> <remote SHA-1>: the status of a file the feed already has.
compare() {
  if [[ "$2" == "$(sha1_of "${STAGING}/$1")" ]]; then echo "already there"; else echo different; fi
}

# --- Workers: one file each, one "<status>\t<path>" line on stdout, failing when the release cannot go on ---

upload_one() {
  local path="$1" body code attempts status sha1
  body=$(mktemp)
  read -r code attempts < <(feed_request PUT "${path}" "${body}")
  case "${code}" in
    2??) status=uploaded ;;
    409)
      # Only a PUT that was retried can have landed moments ago, and need waiting for: a 409 on the first attempt
      # is about a file the feed held before, or one it no longer serves, as after a version was deleted.
      if ((attempts > 1)); then
        sha1=$(awaited_remote_sha1 "${path}") || sha1=""
      else
        sha1=$(remote_sha1 "${path}") || sha1=""
      fi
      if [[ -z "${sha1}" ]]; then
        status="409 with no SHA-1"
        echo "PUT ${path}: HTTP 409 and no SHA-1 served for it: $(head -c 300 "${body}")" >&2
      else
        status=$(compare "${path}" "${sha1}")
      fi
      ;;
    *)
      status="failed (HTTP ${code})"
      echo "PUT ${path}: HTTP ${code} $(head -c 300 "${body}")" >&2
      ;;
  esac
  rm -f "${body}"
  printf '%s\t%s\n' "${status}" "${path}"
  [[ "${status}" == uploaded || "${status}" == "already there" ]]
}

check_one() {
  local path="$1" status sha1
  if ! sha1=$(remote_sha1 "${path}"); then
    status="unreadable"
  elif [[ -z "${sha1}" ]]; then
    status="would upload"
  else
    status=$(compare "${path}" "${sha1}")
  fi
  printf '%s\t%s\n' "${status}" "${path}"
  [[ "${status}" == "would upload" || "${status}" == "already there" ]]
}

verify_one() {
  local path="$1" status sha1
  if ! sha1=$(awaited_remote_sha1 "${path}"); then
    status="unreadable"
  elif [[ -z "${sha1}" ]]; then
    status="missing"
  elif [[ "$(compare "${path}" "${sha1}")" == "already there" ]]; then
    status="ok"
  else
    status="different"
  fi
  printf '%s\t%s\n' "${status}" "${path}"
  [[ "${status}" == ok ]]
}

# --- Main ----------------------------------------------------------------------------------------------------

summarize() {
  cut -f1 "$1" | sort | uniq -c
}

main() {
  [[ -d "${STAGING}" ]] || die "No staged release under ${STAGING}."
  mkdir -p "${OUT}"
  find "${STAGING}" -type f | sed "s#^${STAGING}/##" | sort | while read -r path; do
    if is_uploaded_file "${path}"; then echo "${path}"; fi
  done >"${OUT}/files"
  local count
  count=$(wc -l <"${OUT}/files" | tr -d ' ')
  ((count > 0)) || die "Nothing to upload under ${STAGING}."

  UPLOAD_TOKEN_DIR=$(mktemp -d)
  export UPLOAD_TOKEN_DIR
  trap 'rm -rf "${UPLOAD_TOKEN_DIR}"' EXIT
  refresh_token ""

  local mode=--upload
  if [[ "${DRY_RUN}" == true ]]; then
    mode=--check
    echo "Dry run: checking ${count} files against ${FEED_MAVEN}, sending none."
  else
    echo "Uploading ${count} files to ${FEED_MAVEN}, ${PARALLEL} at a time."
  fi
  local failed=false
  tr '\n' '\0' <"${OUT}/files" | xargs -0 -P "${PARALLEL}" -n 1 bash "${SELF}" "${mode}" | tee "${OUT}/upload.tsv" || failed=true
  echo
  summarize "${OUT}/upload.tsv"
  if [[ "${failed}" == true ]]; then
    echo >&2
    echo "Some files could not be uploaded. Rerun the job: it sends only what is missing." >&2
    echo "A file reported as different is in the feed with other content: that version cannot be completed." >&2
    exit 1
  fi
  [[ "${DRY_RUN}" == true ]] && return 0

  echo "Reading the ${count} files back from the feed."
  tr '\n' '\0' <"${OUT}/files" | xargs -0 -P "${PARALLEL}" -n 1 bash "${SELF}" --verify >"${OUT}/verify.tsv" || failed=true
  if [[ "${failed}" == true ]]; then
    grep -v '^ok' "${OUT}/verify.tsv" >&2 || true
    die "Some files the feed accepted are not served as uploaded. Rerun the job."
  fi
  echo "All ${count} files are in the feed."
}

if [[ "${UPLOAD_LIB_ONLY:-}" != 1 ]]; then
  case "${1:-}" in
    --upload) upload_one "$2" ;;
    --check) check_one "$2" ;;
    --verify) verify_one "$2" ;;
    "") main ;;
    *) die "Unknown argument: $1" ;;
  esac
fi
