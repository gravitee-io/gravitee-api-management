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
import {
  shouldTestJdbcMatrix,
  shouldTestJdbcStrictPrimaryKey,
  shouldTestMongoMatrix,
  shouldTestRedisMatrix,
  shouldTestSearchMatrix,
} from '../repository-matrix-triggers';

describe('repository matrices on pull requests', () => {
  const repository = (module: string, file: string) => `gravitee-apim-repository/gravitee-apim-repository-${module}/${file}`;
  const jdbcCode = repository('jdbc', 'src/main/java/io/gravitee/repository/jdbc/management/JdbcTokenRepository.java');
  const jdbcChangelog = repository('jdbc', 'src/main/resources/liquibase/changelogs/v4_15_0/01_token.yml');
  const sharedTest = repository('test', 'src/test/java/io/gravitee/repository/management/TokenRepositoryTest.java');
  const sharedFixture = repository('test', 'src/test/resources/data/token-tests/tokens.json');
  const repositoryApi = repository('api', 'src/main/java/io/gravitee/repository/management/api/TokenRepository.java');
  const matrixDefinition = '.circleci/ci/src/workflows/repository-matrices.ts';
  const testContainerJob = '.circleci/ci/src/jobs/test-container/job-jdbc-test-container.ts';

  const matrices: Record<string, (changedFiles: string[], changedVersionProperties?: string[]) => boolean> = {
    shouldTestJdbcMatrix,
    shouldTestMongoMatrix,
    shouldTestSearchMatrix,
    shouldTestRedisMatrix,
  };

  it.each`
    files                                                                                                  | woken
    ${[jdbcCode]}                                                                                          | ${['shouldTestJdbcMatrix']}
    ${[jdbcChangelog]}                                                                                     | ${['shouldTestJdbcMatrix']}
    ${[repository('mongodb', 'src/main/java/M.java')]}                                                     | ${['shouldTestMongoMatrix']}
    ${[repository('elasticsearch', 'src/main/java/E.java')]}                                               | ${['shouldTestSearchMatrix']}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-common/src/main/resources/es8x/index-template.ftl']} | ${['shouldTestSearchMatrix']}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/pom.xml']}                             | ${['shouldTestSearchMatrix']}
    ${[repository('redis', 'src/main/java/R.java')]}                                                       | ${['shouldTestRedisMatrix']}
    ${[sharedTest]}                                                                                        | ${Object.keys(matrices)}
    ${[sharedFixture]}                                                                                     | ${Object.keys(matrices)}
    ${[repositoryApi]}                                                                                     | ${Object.keys(matrices)}
    ${['gravitee-apim-repository/pom.xml']}                                                                | ${Object.keys(matrices)}
    ${[matrixDefinition]}                                                                                  | ${Object.keys(matrices)}
    ${[testContainerJob]}                                                                                  | ${Object.keys(matrices)}
    ${[repository('noop', 'src/main/java/N.java'), repository('hazelcast', 'pom.xml')]}                    | ${[]}
    ${['gravitee-apim-rest-api/gravitee-apim-rest-api-service/src/main/java/TokenServiceImpl.java']}       | ${[]}
    ${['gravitee-apim-definition/gravitee-apim-definition-model/src/A.java']}                              | ${[]}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-file/src/main/java/D.java']}                         | ${[]}
    ${['pom.xml', '.circleci/ci/src/a.ts']}                                                                | ${[]}
    ${['gravitee-apim-repository']}                                                                        | ${[]}
  `('$files wakes $woken', ({ files, woken }) => {
    Object.entries(matrices).forEach(([predicate, matrix]) => {
      expect([predicate, matrix(files)]).toEqual([predicate, woken.includes(predicate)]);
    });
  });

  it.each`
    property                                   | woken
    ${'postgresql.version'}                    | ${'shouldTestJdbcMatrix'}
    ${'mariadb-java-client.version'}           | ${'shouldTestJdbcMatrix'}
    ${'mssql-jdbc.version'}                    | ${'shouldTestJdbcMatrix'}
    ${'mongo.version'}                         | ${'shouldTestMongoMatrix'}
    ${'spring-data-mongodb.version'}           | ${'shouldTestMongoMatrix'}
    ${'gravitee-common-elasticsearch.version'} | ${'shouldTestSearchMatrix'}
    ${'vertx.version'}                         | ${'shouldTestRedisMatrix'}
  `('a bump of $property in the root pom wakes $woken alone', ({ property, woken }) => {
    Object.entries(matrices).forEach(([predicate, matrix]) => {
      expect([predicate, matrix(['pom.xml'], [property])]).toEqual([predicate, predicate === woken]);
    });
  });

  it('a bump of an unrelated property wakes no matrix', () => {
    Object.values(matrices).forEach((matrix) => expect(matrix(['pom.xml'], ['lucene.version'])).toBe(false));
  });

  describe('strict primary key', () => {
    it('is woken by a changelog', () => {
      expect(shouldTestJdbcStrictPrimaryKey([jdbcChangelog])).toBe(true);
    });

    it('is not woken by JDBC code that leaves the schema alone', () => {
      expect(shouldTestJdbcStrictPrimaryKey([jdbcCode, sharedTest])).toBe(false);
    });

    it('is woken by a change to the matrix itself', () => {
      expect(shouldTestJdbcStrictPrimaryKey([matrixDefinition])).toBe(true);
    });
  });
});
