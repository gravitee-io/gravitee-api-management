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
const REPOSITORY_MODULES = 'gravitee-apim-repository/gravitee-apim-repository-';

// The shared contract and test suite every engine runs, and the repository parent pom.
const SHARED_REPOSITORY_PATHS = [`${REPOSITORY_MODULES}api/`, `${REPOSITORY_MODULES}test/`, 'gravitee-apim-repository/pom.xml'];

const REPOSITORY_MATRIX_DEFINITION_PATHS = ['.circleci/ci/src/workflows/repository-matrices.ts', '.circleci/ci/src/jobs/test-container/'];

function touchesAnyOf(changedFiles: string[], paths: string[]): boolean {
  return changedFiles.some((file) => paths.some((path) => file.startsWith(path)));
}

function touchesRepositoryMatrix(changedFiles: string[], enginePaths: string[]): boolean {
  return touchesAnyOf(changedFiles, [...SHARED_REPOSITORY_PATHS, ...REPOSITORY_MATRIX_DEFINITION_PATHS, ...enginePaths]);
}

export function shouldTestJdbcMatrix(changedFiles: string[]): boolean {
  return touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}jdbc/`]);
}

// The strict primary key cell only exercises the changelog migrations.
export function shouldTestJdbcStrictPrimaryKey(changedFiles: string[]): boolean {
  return touchesAnyOf(changedFiles, [...REPOSITORY_MATRIX_DEFINITION_PATHS, `${REPOSITORY_MODULES}jdbc/src/main/resources/liquibase/`]);
}

export function shouldTestMongoMatrix(changedFiles: string[]): boolean {
  return touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}mongodb/`]);
}

export function shouldTestSearchMatrix(changedFiles: string[]): boolean {
  // The reporter modules seed the analytics fixtures through their index templates.
  return touchesRepositoryMatrix(changedFiles, [
    `${REPOSITORY_MODULES}elasticsearch/`,
    'gravitee-apim-reporter/gravitee-apim-reporter-common/',
    'gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/',
  ]);
}

export function shouldTestRedisMatrix(changedFiles: string[]): boolean {
  return touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}redis/`]);
}
