/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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
import { parseGraviteeSpec } from './page-gravitee.models';

describe('parseGraviteeSpec schemas', () => {
  const spec = `
openapi: 3.0.3
info:
  title: Pets
  version: 1.0.0
paths:
  /pets:
    post:
      summary: Create pet
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/Pet'
      responses:
        '200':
          description: ok
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/Pet'
        '400':
          description: bad request
          content:
            application/json:
              schema:
                type: object
                properties:
                  message:
                    type: string
        '500':
          description: server error
components:
  schemas:
    Pet:
      type: object
      required: [name]
      properties:
        name:
          type: string
          description: Pet name
        tag:
          type: string
        nested:
          $ref: '#/components/schemas/Tag'
    Tag:
      type: object
      properties:
        id:
          type: integer
`;

  it('attaches request and response schema trees on operations', () => {
    const view = parseGraviteeSpec(spec);
    expect(view).toBeTruthy();
    expect(view?.operations).toHaveLength(1);

    const operation = view!.operations[0];
    expect(operation.requestBody?.required).toBe(true);
    expect(operation.requestBody?.contentType).toBe('application/json');
    expect(operation.requestBody?.schema?.refName).toBe('Pet');
    expect(operation.requestBody?.schema?.children?.map(child => child.name)).toEqual(['name', 'tag', 'nested']);
    expect(operation.requestBody?.schema?.children?.[0]).toEqual(
      expect.objectContaining({ name: 'name', type: 'string', required: true, description: 'Pet name' }),
    );
    expect(operation.requestBody?.schema?.children?.[2]?.children?.[0]).toEqual(
      expect.objectContaining({ name: 'id', type: 'integer' }),
    );

    expect(operation.response?.schema?.refName).toBe('Pet');
    expect(operation.response?.schema?.children?.some(child => child.name === 'name')).toBe(true);

    expect(operation.responses.map(response => response.status)).toEqual(['200', '400', '500']);
    expect(operation.responses[0].description).toBe('ok');
    expect(operation.responses[1].schema?.children?.some(child => child.name === 'message')).toBe(true);
    expect(operation.responses[2].description).toBe('server error');
    expect(operation.response?.status).toBe('200');
  });

  it('does not expose a top-level schemaNames sidebar list', () => {
    const view = parseGraviteeSpec(spec);
    expect(view && 'schemaNames' in view).toBe(false);
  });
});
