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

source "$(cd "$(dirname "$0")" && pwd)/_common.sh"

# =============================================================================
# Step 2: Push the release branch, as master left it
# =============================================================================

# The line stays on <revision>-SNAPSHOT, pinning its own SNAPSHOT core: moving it into a pre-release
# is `yarn prepare_pre_release <major>.<minor>`, and only when one is wanted.
git -C "$REPO_ROOT" checkout "$BRANCH_NAME"
run_confirmed git -C "$REPO_ROOT" push -u origin "$BRANCH_NAME"

echo "Branch '$BRANCH_NAME' pushed."
