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
import { EventEmitter } from 'node:events';
import { spawn } from 'node:child_process';
import {
  changedFiles,
  changedVersionProperties,
  diffRef,
  refsUnder,
  toChangedPaths,
  toBumpedVersions,
  toChangedVersionProperties,
  toChangesOnlyVersionProperties,
} from '../git';

jest.mock('node:child_process', () => ({ spawn: jest.fn() }));

class FakeChild extends EventEmitter {
  stdout = new EventEmitter();
  stderr = new EventEmitter();
}

const runWithChunks = (chunks: string[], code = 0): Promise<string[]> => {
  const child = new FakeChild();
  (spawn as jest.Mock).mockReturnValue(child);

  const promise = changedFiles('a-sha');

  chunks.forEach((chunk) => child.stdout.emit('data', Buffer.from(chunk)));
  child.emit('close', code);

  return promise;
};

describe('changedFiles', () => {
  it('should keep the paths of every chunk, not only the first one', async () => {
    // A pipe hands over 64 KB at a time, so a wide diff arrives in several chunks.
    const files = await runWithChunks(['gravitee-apim-console-webui/src/a.ts\ngravitee-apim-gate', 'way/src/b.java\nhelm/values.yaml\n']);

    expect(files).toEqual(['gravitee-apim-console-webui/src/a.ts', 'gravitee-apim-gateway/src/b.java', 'helm/values.yaml']);
  });

  it('should diff from the merge base', async () => {
    const child = new FakeChild();
    (spawn as jest.Mock).mockReturnValue(child);

    const promise = changedFiles('a-sha', 'a-ref');
    child.emit('close', 0);
    await promise;

    expect(spawn).toHaveBeenCalledWith('git', ['--no-pager', 'diff', '--name-only', 'a-sha...a-ref']);
  });

  it('should reject when git fails', async () => {
    const child = new FakeChild();
    (spawn as jest.Mock).mockReturnValue(child);

    const promise = changedFiles('a-sha');
    child.stderr.emit('data', Buffer.from('fatal: bad revision'));
    child.emit('close', 128);

    await expect(promise).rejects.toThrow('fatal: bad revision');
  });
});

describe('toChangedPaths', () => {
  it('should keep the full path of each file, once', () => {
    expect(toChangedPaths('a/b/c.ts\na/d.ts\na/d.ts\nb/e.ts\n')).toEqual(['a/b/c.ts', 'a/d.ts', 'b/e.ts']);
  });

  it('should drop empty lines', () => {
    expect(toChangedPaths('\n\na/b.ts\n\n')).toEqual(['a/b.ts']);
  });
});

describe('diffRef', () => {
  it('should use the common commit when there is one', () => {
    expect(diffRef('a-sha', 'origin/master')).toEqual('a-sha');
  });

  it('should fall back to the base branch when the common commit is empty', () => {
    // `jq -r '.base.sha // ""'` yields an empty string when the GitHub API answers without it,
    // so the fallback has to treat empty as absent, not just undefined.
    expect(diffRef('', 'origin/master')).toEqual('origin/master');
  });
});

describe('refsUnder', () => {
  // `git ls-remote --tags --refs origin`, as it comes: one `<sha>\t<ref>` per line.
  const TAGS = [
    '6e63f853294a0c66a671bf9d24c4c1e7ae7c1cab\trefs/tags/0.1.0',
    '6e1fa64e00aefc17fd2ff24c17c4646791cd9aef\trefs/tags/4.12.0',
    '11937c094dbaee4fb094fa4d5cd190ed8c9e66e3\trefs/tags/core_4.13.0',
  ].join('\n');

  it('should name the refs under the prefix', () => {
    expect(refsUnder(TAGS, 'refs/tags/')).toStrictEqual(['0.1.0', '4.12.0', 'core_4.13.0']);
  });

  it('should read heads the same way', () => {
    const heads =
      'eae3a8ab7687f7aa543539757a39ae6f2b7bb315\trefs/heads/3.10.x\ndf67ea7ace37b20f03b38ed67751197708b5805c\trefs/heads/4.12.x';

    expect(refsUnder(heads, 'refs/heads/')).toStrictEqual(['3.10.x', '4.12.x']);
  });

  // The callers ask which versions exist: a line they cannot name is a line they must not count.
  it('should drop what does not sit under the prefix', () => {
    expect(refsUnder(TAGS, 'refs/heads/')).toStrictEqual([]);
  });

  it('should answer nothing on an empty output', () => {
    expect(refsUnder('', 'refs/tags/')).toStrictEqual([]);
  });
});

describe('toChangedVersionProperties', () => {
  it('names the version properties a diff of the root pom adds or removes', () => {
    const stdout = [
      'diff --git a/pom.xml b/pom.xml',
      '--- a/pom.xml',
      '+++ b/pom.xml',
      '@@ -152 +152 @@',
      '-    <mariadb-java-client.version>3.5.10</mariadb-java-client.version>',
      '+    <mariadb-java-client.version>3.5.11</mariadb-java-client.version>',
      '@@ -155 +155 @@',
      '-    <mongo.version>5.11.1</mongo.version>',
      '+    <mongo.version>5.12.0</mongo.version>',
      '@@ -300,0 +301 @@',
      '+        <artifactId>postgresql</artifactId>',
      '',
    ].join('\n');

    expect(toChangedVersionProperties(stdout)).toEqual(['mariadb-java-client.version', 'mongo.version']);
  });

  it('ignores a property whose line moved without changing its value', () => {
    const stdout = [
      '@@ -150 +0,0 @@',
      '-    <lucene.version>10.5.1</lucene.version>',
      '@@ -160,0 +159 @@',
      '+    <lucene.version>10.5.1</lucene.version>',
      '@@ -170,0 +171 @@',
      '+    <tika.version>3.2.0</tika.version>',
      '',
    ].join('\n');

    expect(toChangedVersionProperties(stdout)).toEqual(['tika.version']);
  });
});

describe('toChangesOnlyVersionProperties', () => {
  const header = ['diff --git a/pom.xml b/pom.xml', 'index 1..2 100644', '--- a/pom.xml', '+++ b/pom.xml', '@@ -152 +152 @@'];
  const bump = ['-    <kafka.version>4.3.0</kafka.version>', '+    <kafka.version>4.4.0</kafka.version>'];
  const diff = (...lines: string[]) => [...header, ...lines, ''].join('\n');

  it('is true when every line is a version property', () => {
    expect(toChangesOnlyVersionProperties(diff(...bump))).toBe(true);
  });

  it.each([
    ['a dependency', '+        <artifactId>postgresql</artifactId>'],
    ['another property', '+    <skipTests>true</skipTests>'],
    ['the project version', '-    <version>1.0</version>'],
    ['a comment that opens like a diff header', '---- >'],
  ])('is false as soon as %s changes too', (_, line) => {
    expect(toChangesOnlyVersionProperties(diff(...bump, line))).toBe(false);
  });

  it('is false when the root pom does not change', () => {
    expect(toChangesOnlyVersionProperties('')).toBe(false);
  });
});

describe('toBumpedVersions', () => {
  const bump = [
    '-    <gravitee-policy-jwt.version>8.1.0</gravitee-policy-jwt.version>',
    '+    <gravitee-policy-jwt.version>8.2.0</gravitee-policy-jwt.version>',
  ];

  it('names the bumped versions', () => {
    expect(toBumpedVersions([...bump, ''].join('\n'))).toEqual(['gravitee-policy-jwt.version']);
  });

  it('names nothing when the pom changes in any other way', () => {
    expect(toBumpedVersions([...bump, '+        <artifactId>gravitee-policy-new</artifactId>', ''].join('\n'))).toEqual([]);
  });
});

describe('changedVersionProperties', () => {
  it('should diff the root pom from the merge base, without context lines', async () => {
    const child = new FakeChild();
    (spawn as jest.Mock).mockReturnValue(child);

    const promise = changedVersionProperties('a-sha', 'a-ref');
    child.emit('close', 0);
    await promise;

    expect(spawn).toHaveBeenCalledWith('git', ['--no-pager', 'diff', '-U0', 'a-sha...a-ref', '--', ':(top)pom.xml']);
  });
});
