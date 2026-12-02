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
import { PortalPageContent } from '../../../entities/portal-navigation/portal-page-content';
import { TreeNode } from './tree.service';
import {
  OPENAPI_DESCRIPTION_OPERATION_ID,
  attachOpenApiEndpointChildren,
  buildOpenApiOperationGroupNodeId,
  buildOpenApiOperationNodeId,
  formatOpenApiPathGroupLabel,
  getOpenApiPathGroupKey,
} from './openapi-endpoint-nav.util';

describe('attachOpenApiEndpointChildren', () => {
  const pageId = 'page-1';

  function openApiContent(
    spec: string,
    showSubmenu: boolean,
    groupByPath: boolean | undefined = undefined,
  ): PortalPageContent {
    return {
      type: 'OPENAPI',
      content: spec,
      configuration: {
        show_endpoints_as_submenu: showSubmenu,
        ...(groupByPath === undefined ? {} : { group_endpoints_by_path: groupByPath }),
      },
    } as PortalPageContent;
  }

  it('adds Description as the first submenu item when description exists and submenu is enabled', () => {
    const spec = `
openapi: 3.0.3
info:
  title: Pets
  version: 1.0.0
  description: Friendly pets API
paths:
  /pets:
    get:
      summary: List pets
      responses:
        '200':
          description: ok
`;
    const nodes: TreeNode[] = [{ id: pageId, label: 'Pets API', type: 'PAGE' }];
    const contentByPageId = new Map([[pageId, openApiContent(spec, true)]]);

    const result = attachOpenApiEndpointChildren(nodes, contentByPageId);
    const children = result[0].children ?? [];

    expect(children[0]).toEqual(
      expect.objectContaining({
        id: buildOpenApiOperationNodeId(pageId, OPENAPI_DESCRIPTION_OPERATION_ID),
        label: 'Description',
        type: 'DESCRIPTION',
        operationId: OPENAPI_DESCRIPTION_OPERATION_ID,
      }),
    );
    expect(children[1]).toEqual(
      expect.objectContaining({
        type: 'OPERATION_GROUP',
        label: 'Pets',
        id: buildOpenApiOperationGroupNodeId(pageId, 'pets'),
      }),
    );
    expect(children[1].children?.[0]).toEqual(
      expect.objectContaining({
        type: 'OPERATION',
        label: 'List pets',
      }),
    );
  });

  it('groups endpoints by first path segment when enabled', () => {
    const spec = `
openapi: 3.0.3
info:
  title: Commerce
  version: 1.0.0
paths:
  /products:
    get:
      summary: List products
      responses:
        '200':
          description: ok
  /products/{id}:
    get:
      summary: Get product
      responses:
        '200':
          description: ok
  /inventory:
    get:
      summary: List inventory
      responses:
        '200':
          description: ok
  /inventory/reservations:
    post:
      summary: Reserve stock
      responses:
        '201':
          description: created
`;
    const nodes: TreeNode[] = [{ id: pageId, label: 'Commerce API', type: 'PAGE' }];
    const contentByPageId = new Map([[pageId, openApiContent(spec, true, true)]]);

    const children = attachOpenApiEndpointChildren(nodes, contentByPageId)[0].children ?? [];
    expect(children.map(child => child.label)).toEqual(['Products', 'Inventory']);
    expect(children[0].children?.map(child => child.label)).toEqual(['List products', 'Get product']);
    expect(children[1].children?.map(child => child.label)).toEqual(['List inventory', 'Reserve stock']);
  });

  it('lists endpoints flat when path grouping is disabled', () => {
    const spec = `
openapi: 3.0.3
info:
  title: Commerce
  version: 1.0.0
paths:
  /products:
    get:
      summary: List products
      responses:
        '200':
          description: ok
  /inventory:
    get:
      summary: List inventory
      responses:
        '200':
          description: ok
`;
    const nodes: TreeNode[] = [{ id: pageId, label: 'Commerce API', type: 'PAGE' }];
    const contentByPageId = new Map([[pageId, openApiContent(spec, true, false)]]);

    const children = attachOpenApiEndpointChildren(nodes, contentByPageId)[0].children ?? [];
    expect(children.map(child => ({ type: child.type, label: child.label }))).toEqual([
      { type: 'OPERATION', label: 'List products' },
      { type: 'OPERATION', label: 'List inventory' },
    ]);
  });

  it('omits Description when the OpenAPI info description is empty', () => {
    const spec = `
openapi: 3.0.3
info:
  title: Pets
  version: 1.0.0
paths:
  /pets:
    get:
      summary: List pets
      responses:
        '200':
          description: ok
`;
    const nodes: TreeNode[] = [{ id: pageId, label: 'Pets API', type: 'PAGE' }];
    const contentByPageId = new Map([[pageId, openApiContent(spec, true)]]);

    const children = attachOpenApiEndpointChildren(nodes, contentByPageId)[0].children ?? [];
    expect(children.every(child => child.type !== 'DESCRIPTION')).toBe(true);
    expect(children).toHaveLength(1);
    expect(children[0].type).toBe('OPERATION_GROUP');
  });

  it('does not attach submenu children when the flag is disabled', () => {
    const spec = `
openapi: 3.0.3
info:
  title: Pets
  version: 1.0.0
  description: Friendly pets API
paths:
  /pets:
    get:
      summary: List pets
      responses:
        '200':
          description: ok
`;
    const nodes: TreeNode[] = [{ id: pageId, label: 'Pets API', type: 'PAGE' }];
    const contentByPageId = new Map([[pageId, openApiContent(spec, false)]]);

    expect(attachOpenApiEndpointChildren(nodes, contentByPageId)[0].children).toBeUndefined();
  });
});

describe('path group helpers', () => {
  it('extracts the first path segment as the group key', () => {
    expect(getOpenApiPathGroupKey('/products/{id}/variants')).toBe('products');
    expect(getOpenApiPathGroupKey('/inventory/reservations')).toBe('inventory');
    expect(getOpenApiPathGroupKey('/')).toBe('endpoints');
  });

  it('title-cases path group labels', () => {
    expect(formatOpenApiPathGroupLabel('products')).toBe('Products');
    expect(formatOpenApiPathGroupLabel('webhook-endpoints')).toBe('Webhook Endpoints');
  });
});
