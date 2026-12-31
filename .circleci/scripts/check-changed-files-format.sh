#!/usr/bin/env bash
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
# Checks with prettier the files a branch changes, among those the Maven modules check: the Java
# sources and the docker-compose files.
#
# Usage: check-changed-files-format.sh <base ref> [maven options]
set -Eeuo pipefail

base="${1:?the ref to compare with is required}"
shift

# A few hundred paths fit in one argument; past that they go through several runs.
BATCH_SIZE=300

# Assigned on its own so that a failing git stops the script. Deleted files have nothing to check.
changed="$(git diff --name-only --diff-filter=d "${base}...HEAD")"

files=()
while IFS= read -r file; do
  if [[ "${file}" =~ (^|/)src/(main|test)/.*\.java$ ]] ||
    [[ "${file}" =~ (^|/)docker/(.*/)?docker-compose\.yml$ && ! "${file}" =~ (^|/)src/ ]]; then
    files+=("${file}")
  fi
done <<<"${changed}"

echo "${#files[@]} changed file(s) to check"

for ((i = 0; i < ${#files[@]}; i += BATCH_SIZE)); do
  batch="$(IFS=,; echo "${files[*]:i:BATCH_SIZE}")"
  mvn -N --no-transfer-progress "$@" prettier:check@changed-files "-Dprettier.changedFiles=${batch}"
done
