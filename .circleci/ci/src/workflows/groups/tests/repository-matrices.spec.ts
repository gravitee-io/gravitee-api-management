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
import { expandedJobNames, REPOSITORY_MATRICES } from '../repository-matrices';

describe('expandedJobNames', () => {
  it('names every cell of the matrix', () => {
    expect(
      expandedJobNames('Tests - << matrix.engineType >> << matrix.engineVersion >>', {
        engineType: ['elasticsearch', 'opensearch'],
        engineVersion: ['1', '2'],
      }),
    ).toEqual(['Tests - elasticsearch 1', 'Tests - elasticsearch 2', 'Tests - opensearch 1', 'Tests - opensearch 2']);
  });

  it('ignores the parameters the name does not mention', () => {
    expect(expandedJobNames('Tests - << matrix.jdbcType >>', { jdbcType: ['mysql~8.4'], strictPrimaryKey: ['true'] })).toEqual([
      'Tests - mysql~8.4',
    ]);
  });
});

describe('the pull request subsets', () => {
  it.each(REPOSITORY_MATRICES.filter((matrix) => matrix.pullRequest).map((matrix) => [matrix.name, matrix]))(
    '%s only takes cells of the scheduled matrix',
    (_, { matrix, pullRequest }) => {
      Object.entries(pullRequest!.matrix).forEach(([parameter, values]) => {
        expect(matrix[parameter]).toEqual(expect.arrayContaining(values));
      });
      expect(Object.keys(pullRequest!.matrix).sort()).toEqual(Object.keys(matrix).sort());
    },
  );
});
