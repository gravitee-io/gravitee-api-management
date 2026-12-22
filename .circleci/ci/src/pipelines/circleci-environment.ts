/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
export type CircleCIEnvironment = {
  baseBranch: string;
  branch: string;
  buildNum: string;
  buildId: string;
  sha1: string;
  action: string;
  /** The tag that started the pipeline, when one did. Absent on every branch build. */
  tag?: string;
  isDryRun: boolean;
  /** Asked of a core release preparation: the distribution release follows the core one. */
  withDistribution?: boolean;
  /** Asked of a distribution release: go ahead although the pinned core misses fixes of the branch. */
  allowOutdatedCore?: boolean;
  /** Read from the tag of a core release: it asks for the distribution release to follow. */
  releaseDistributionAfter?: boolean;
  dockerTagAsLatest?: boolean;
  graviteeioVersion: string;
  changedFiles: string[];
  /** The version properties the branch changes in the root pom. Absent off a pull request. */
  changedVersionProperties?: string[];
  /** Whether those properties are all the branch changes in the root pom. Absent when unknown. */
  changesOnlyVersionProperties?: boolean;
  /**
   * The version properties the branch changes in the distribution pom, when it changes nothing else
   * there. Empty or absent otherwise.
   */
  bumpedDistributionVersions?: string[];
  apimVersionPath: string;
  /**
   * Every tag the repository carries, read once in `index.ts` for the actions that need it — which
   * versions have been released cannot be answered from the working tree.
   */
  releasedTags?: string[];
  /** The support branches the repository carries, read alongside the tags and for the same reason. */
  supportBranches?: string[];
};
