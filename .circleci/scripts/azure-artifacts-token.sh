#!/usr/bin/env bash
# Prints a short-lived Azure Artifacts token on stdout, and nothing else: callers capture it. Needs the Keeper CLI
# and the Keeper notations of the service principal's credentials in KSM_AZURE_CLIENT_ID, KSM_AZURE_CLIENT_SECRET
# and KSM_AZURE_TENANT (see AzureArtifactsTokenCommand).
#
# Gravitee.io Bot is an Entra service principal, which cannot hold a personal access token: it authenticates with a
# token obtained from its client secret, valid for one hour.
set -Eeuo pipefail

# The credentials are read into shell variables rather than exported: they stay inside this script.
CLIENT_ID=$(ksm secret notation "${KSM_AZURE_CLIENT_ID:?}")
CLIENT_SECRET=$(ksm secret notation "${KSM_AZURE_CLIENT_SECRET:?}")
TENANT=$(ksm secret notation "${KSM_AZURE_TENANT:?}")

# --data-urlencode rather than -d, which sends its argument verbatim: a client secret holding
# a +, & or = is mangled by the form decoder on the other side. Entra secrets routinely do.
#
# The status is captured instead of being left to --fail: under -e, a failing command substitution
# aborts on the spot, and the diagnostics below would never run.
#
# 499b84ac-1321-427f-aa17-267ca6975798 is the application ID of Azure DevOps as a whole —
# Artifacts has none of its own, it is one of its services. A client_credentials flow can
# only ask for .default anyway; what the token may do comes from the roles granted to the
# service principal on the feed, not from the scope.
RESPONSE=$(curl -sS --retry 3 --retry-all-errors --retry-delay 5 --max-time 30 \
  -w '\n%{http_code}' -X POST \
  "https://login.microsoftonline.com/${TENANT}/oauth2/v2.0/token" \
  --data-urlencode "client_id=${CLIENT_ID}" \
  --data-urlencode "client_secret=${CLIENT_SECRET}" \
  --data-urlencode "scope=499b84ac-1321-427f-aa17-267ca6975798/.default" \
  --data-urlencode "grant_type=client_credentials") || RESPONSE=""

CODE=$(printf '%s' "$RESPONSE" | tail -1)
BODY=$(printf '%s' "$RESPONSE" | sed '$d')

if [ "$CODE" != "200" ]; then
  echo "Entra refused to issue a token (HTTP ${CODE:-no answer})." >&2
  # || true: a non-JSON body would make jq exit non-zero and, under pipefail, cut the line
  # below — losing the diagnostics this branch exists to print.
  printf '%s' "$BODY" | jq -r '.error_description // empty' >&2 || true
  echo "Same secret as job-deploy-on-azure: if it expired, that job is failing too." >&2
  exit 1
fi

TOKEN=$(printf '%s' "$BODY" | jq -r '.access_token // empty') || TOKEN=''
if [ -z "$TOKEN" ]; then
  echo "Entra answered 200 with no access_token in the body." >&2
  exit 1
fi

printf '%s\n' "$TOKEN"
