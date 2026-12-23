#!/usr/bin/env bash
#
# Copyright © 2015 The Gravitee team (http://gravitee.io)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

set -euo pipefail

# =============================================================================
# Code Freeze Script for Gravitee API Management
# =============================================================================
#
# This script automates the code freeze process. It reads the current version
# from pom.xml and performs the following actions:
#
#   00 - Verify that all required git repositories are cloned locally
#   01 - Create a release branch (e.g. 4.11.x) from master
#   02 - Push the release branch, which stays on the SNAPSHOT master had
#   03 - Bump master to the next minor version and push
#   04 - Create a GitHub label for Mergify backports (e.g. apply-on-4-11-x)
#   06 - Create a dev environment in cloud-apim and open a PR
#   07 - (Manual) Update Google OAuth 2.0 client with new redirect URIs
#   08 - Create CircleCI scheduled triggers for the new branch
#
# Prerequisites:
#   - git, gh, jq, curl must be installed
#   - CIRCLECI_TOKEN must be set in release/.env
#
# Usage:
#   ./release/code-freeze.sh           # Run all steps from the beginning
#   ./release/code-freeze.sh 6         # Resume from step 06
#   ./release/code-freeze.sh -f [6]    # Same, without asking before pushes and publications
#
# Each step can also be run independently:
#   ./release/code-freeze/06-create-cloud-apim-env.sh [-f]
#
# =============================================================================

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)/code-freeze"
START_FROM=0
for ARG in "$@"; do
    case "$ARG" in
        -f) export CODE_FREEZE_FORCE=true ;;
        *) START_FROM="$ARG" ;;
    esac
done

STEPS=(
    "00-check-repos.sh"
    "01-create-branch.sh"
    "02-push-branch.sh"
    "03-update-master-version.sh"
    "04-create-github-label.sh"
    "06-create-cloud-apim-env.sh"
    "07-update-google-oauth.sh"
    "08-create-circleci-triggers.sh"
)

for STEP in "${STEPS[@]}"; do
    STEP_NUMBER="${STEP%%-*}"  # e.g. "06" from "06-create-cloud-apim-env.sh"
    if [ "$((10#$STEP_NUMBER))" -lt "$((10#$START_FROM))" ]; then
        echo ""
        echo "  Skipping: $STEP"
        continue
    fi
    echo ""
    echo "======================================================================"
    echo " Running: $STEP"
    echo "======================================================================"
    echo ""
    bash "$SCRIPT_DIR/$STEP"
done

# =============================================================================
# Summary
# =============================================================================

source "$SCRIPT_DIR/_common.sh"

echo ""
echo "======================================================================"
echo " Code Freeze Summary"
echo "======================================================================"
echo ""
echo " Version detected:        ${FULL_VERSION}"
echo " Release branch created:  ${BRANCH_NAME}"
echo " Next version on master:  ${NEXT_REVISION}-SNAPSHOT"
echo ""
echo " What was done:"
echo "  [gravitee-api-management]"
echo "   - Created branch '${BRANCH_NAME}' from master"
echo "   - Pushed '${BRANCH_NAME}', on ${FULL_VERSION}"
echo "   - Bumped master to ${NEXT_REVISION}-SNAPSHOT"
echo "   - Updated .mergify.yml"
echo ""
echo "  [GitHub]"
echo "   - Created label '${BRANCH_LABEL}'"
echo ""
echo "  [cloud-apim]"
echo "   - Created environment '${ENV_DIR_NAME}' (copied from '${PREV_ENV_DIR_NAME}')"
echo "   - Updated applicationset files"
echo ""
echo "  [Google OAuth 2.0]"
echo "   - Added JS origins and redirect URIs for ${ENV_DIR_NAME}"
echo ""
echo "  [CircleCI]"
echo "   - Created scheduled triggers for '${BRANCH_NAME}'"
echo ""
echo "======================================================================"
echo " Manual steps required"
echo "======================================================================"
echo ""
echo "  1. For a pre-release of the line: yarn prepare_pre_release ${MAJOR}.${MINOR}"
echo "  2. Update plugins that depend on the APIM BOM"
echo "  3. Release each library and plugin from alpha to official version"
echo "  4. Update dependencies in the APIM pom.xml"
echo ""
echo "======================================================================"
