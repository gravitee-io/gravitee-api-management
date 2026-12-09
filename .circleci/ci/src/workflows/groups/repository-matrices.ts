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
import { Config, reusable } from '../../circleci-config';
import { ElasticTestContainerJob, JdbcTestContainerJob, MongoTestContainerJob, RedisTestContainerJob } from '../../jobs/test-container';
import { CircleCIEnvironment } from '../../pipelines';
import {
  shouldTestJdbcMatrix,
  shouldTestJdbcStrictPrimaryKey,
  shouldTestMongoMatrix,
  shouldTestRedisMatrix,
  shouldTestSearchMatrix,
} from './changed-files';

/** The engine family a matrix exercises, each run by its own containerised job. */
export type RepositoryEngine = 'jdbc' | 'mongo' | 'search' | 'redis';

export type RepositoryMatrix = {
  engine: RepositoryEngine;
  /** The workflow job name, templated on the matrix parameters. */
  name: string;
  /** Every cell of the matrix: what the scheduled repositories_tests pipeline runs. */
  matrix: Record<string, string[]>;
  /**
   * The cells a pull request runs when it touches what they test: the oldest version of each
   * engine and index mode. The default `Test repository` job runs the newest of the engines it
   * covers, and the scheduled pipeline runs the rest. Absent, the matrix never runs on a pull
   * request.
   */
  pullRequest?: {
    matrix: Record<string, string[]>;
    when: (changedFiles: string[], changedVersionProperties: string[]) => boolean;
  };
};

/**
 * Every engine version the repository modules are tested against, in one place, so that the
 * scheduled pipeline and anything else that runs a part of it read the same list.
 */
export const REPOSITORY_MATRICES: RepositoryMatrix[] = [
  {
    engine: 'jdbc',
    name: 'Management repository tests - JDBC - << matrix.jdbcType >>',
    matrix: {
      jdbcType: [
        'postgresql~14',
        'postgresql~15',
        'postgresql~16',
        'postgresql~17',
        'postgresql~18',
        'mariadb~10.6',
        'mariadb~10.11',
        'mariadb~11.4',
        'mariadb~11.8',
        'mariadb~12.1',
        'mysql~8.0',
        'mysql~8.4',
        'sqlserver~2017-latest',
        'sqlserver~2019-latest',
        'sqlserver~2022-latest',
        'sqlserver~2025-latest',
      ],
    },
    pullRequest: {
      matrix: { jdbcType: ['postgresql~14', 'mariadb~10.6', 'mysql~8.0', 'sqlserver~2017-latest'] },
      when: shouldTestJdbcMatrix,
    },
  },
  // Reproduces MySQL HeatWave / Group Replication strict-PK behaviour so the changelog
  // migrations are exercised against sql_require_primary_key=ON. Scoped to MySQL only —
  // the MariaDB 12.1 testcontainer refused to start with --sql-require-primary-key=ON
  // (container exits 1 before any test runs), and MariaDB strict-PK is not the customer
  // scenario this PR was filed for.
  // Single-cell matrix is intentional. The cleaner `parameters: { … }` form
  // CircleCI's docs suggest is rejected at runtime here with
  // "Unexpected argument(s): parameters" — that form nests the keys under a
  // `parameters:` map, but the runtime expects them at workflow-job level.
  // Matrix is the only form serialised in the shape CircleCI accepts.
  {
    engine: 'jdbc',
    name: 'Management repository tests - JDBC - << matrix.jdbcType >> (strict-PK)',
    matrix: {
      jdbcType: ['mysql~8.4'],
      strictPrimaryKey: ['true'],
    },
    pullRequest: {
      matrix: { jdbcType: ['mysql~8.4'], strictPrimaryKey: ['true'] },
      when: shouldTestJdbcStrictPrimaryKey,
    },
  },
  {
    engine: 'mongo',
    name: 'Management repository tests - Mongo << matrix.mongoVersion >>',
    matrix: {
      mongoVersion: ['4.4', '5.0', '6.0', '7.0', '8.0'],
    },
    pullRequest: { matrix: { mongoVersion: ['4.4'] }, when: shouldTestMongoMatrix },
  },
  {
    engine: 'search',
    name: 'Analytics repository tests - ElasticSearch << matrix.engineVersion >>',
    matrix: {
      engineType: ['elasticsearch'],
      engineVersion: ['7.17.29', '8.19.25', '9.5.6'],
    },
    pullRequest: { matrix: { engineType: ['elasticsearch'], engineVersion: ['7.17.29'] }, when: shouldTestSearchMatrix },
  },
  {
    engine: 'search',
    name: 'Analytics repository tests - OpenSearch << matrix.engineVersion >>',
    matrix: {
      engineType: ['opensearch'],
      engineVersion: ['1', '2', '3'],
    },
    pullRequest: { matrix: { engineType: ['opensearch'], engineVersion: ['1'] }, when: shouldTestSearchMatrix },
  },
  {
    engine: 'search',
    name: 'Analytics repository tests - ElasticSearch << matrix.engineVersion >> - data streams',
    matrix: {
      engineType: ['elasticsearch'],
      engineVersion: ['8.19.25', '9.5.6'],
      indexMode: ['data_stream'],
    },
    pullRequest: {
      matrix: { engineType: ['elasticsearch'], engineVersion: ['8.19.25'], indexMode: ['data_stream'] },
      when: shouldTestSearchMatrix,
    },
  },
  {
    engine: 'search',
    name: 'Analytics repository tests - OpenSearch << matrix.engineVersion >> - data streams',
    matrix: {
      engineType: ['opensearch'],
      engineVersion: ['2', '3'],
      indexMode: ['data_stream'],
    },
    pullRequest: {
      matrix: { engineType: ['opensearch'], engineVersion: ['2'], indexMode: ['data_stream'] },
      when: shouldTestSearchMatrix,
    },
  },
  {
    engine: 'redis',
    name: 'Rate Limit repository tests - Redis << matrix.redisImage >>',
    matrix: {
      redisImage: [
        'redis/redis-stack:6.2.6-v20',
        'redis/redis-stack:7.0.6-RC9',
        'redis/redis-stack:7.2.0-v20',
        'redis/redis-stack:7.4.0-v8',
        'redis:8',
      ],
    },
    pullRequest: { matrix: { redisImage: ['redis/redis-stack:6.2.6-v20'] }, when: shouldTestRedisMatrix },
  },
];

/** The containerised job that runs the repository module of an engine, registered on the config. */
export function repositoryTestJobFor(
  engine: RepositoryEngine,
  dynamicConfig: Config,
  environment: CircleCIEnvironment,
): reusable.ParameterizedJob {
  const job = {
    jdbc: JdbcTestContainerJob,
    mongo: MongoTestContainerJob,
    search: ElasticTestContainerJob,
    redis: RedisTestContainerJob,
  }[engine].create(dynamicConfig, environment);
  dynamicConfig.addJob(job);
  return job;
}

/** The names CircleCI gives the jobs of a matrix, which is what a `requires` has to list. */
export function expandedJobNames(name: string, matrix: Record<string, string[]>): string[] {
  return Object.entries(matrix)
    .filter(([parameter]) => name.includes(`<< matrix.${parameter} >>`))
    .reduce(
      (names, [parameter, values]) =>
        names.flatMap((partial) => values.map((value) => partial.replace(`<< matrix.${parameter} >>`, value))),
      [name],
    );
}
