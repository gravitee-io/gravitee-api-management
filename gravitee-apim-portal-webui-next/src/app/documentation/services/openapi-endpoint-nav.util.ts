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
import {
  GraviteeOperation,
  HttpMethod,
  OPENAPI_DESCRIPTION_OPERATION_ID,
  isOpenApiDescriptionOperationId,
  parseGraviteeSpec,
} from '../../../components/page/page-gravitee/page-gravitee.models';
import { PortalPageContent } from '../../../entities/portal-navigation/portal-page-content';
import { TreeNode } from './tree.service';

export const OPENAPI_OPERATION_ID_SEPARATOR = '::op::';
export const OPENAPI_OPERATION_GROUP_ID_SEPARATOR = '::group::';

export { OPENAPI_DESCRIPTION_OPERATION_ID, isOpenApiDescriptionOperationId };
export { OPENAPI_DESCRIPTION_SECTION_ID } from '../../../components/page/page-gravitee/page-gravitee.models';

export function buildOpenApiOperationNodeId(pageId: string, operationId: string): string {
  return `${pageId}${OPENAPI_OPERATION_ID_SEPARATOR}${operationId}`;
}

export function buildOpenApiOperationGroupNodeId(pageId: string, groupKey: string): string {
  return `${pageId}${OPENAPI_OPERATION_GROUP_ID_SEPARATOR}${groupKey}`;
}

export function parseOpenApiOperationNodeId(
  nodeId: string,
): { pageId: string; operationId: string } | null {
  const index = nodeId.indexOf(OPENAPI_OPERATION_ID_SEPARATOR);
  if (index < 0) {
    return null;
  }
  return {
    pageId: nodeId.slice(0, index),
    operationId: nodeId.slice(index + OPENAPI_OPERATION_ID_SEPARATOR.length),
  };
}

export function shouldShowEndpointsAsSubmenu(content: PortalPageContent | null | undefined): boolean {
  if (!content || content.type !== 'OPENAPI') {
    return false;
  }
  const configuration = content.configuration as
    | (PortalPageContent['configuration'] & { showEndpointsAsSubmenu?: boolean })
    | undefined;
  return configuration?.show_endpoints_as_submenu === true || configuration?.showEndpointsAsSubmenu === true;
}

/** When unset, defaults to true so existing Gravitee submenu pages keep path grouping. */
export function shouldGroupEndpointsByPath(content: PortalPageContent | null | undefined): boolean {
  if (!content || content.type !== 'OPENAPI') {
    return true;
  }
  const configuration = content.configuration as
    | (PortalPageContent['configuration'] & { groupEndpointsByPath?: boolean })
    | undefined;
  return !(configuration?.group_endpoints_by_path === false || configuration?.groupEndpointsByPath === false);
}

/** First non-empty path segment used to group submenu endpoints (e.g. /products/{id} → products). */
export function getOpenApiPathGroupKey(path: string): string {
  const segment = path.split('/').find(part => part.length > 0);
  return (segment ?? 'endpoints').toLowerCase();
}

export function formatOpenApiPathGroupLabel(groupKey: string): string {
  return groupKey
    .split(/[-_]/)
    .filter(Boolean)
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ');
}

function buildOperationNodes(pageId: string, operations: GraviteeOperation[]): TreeNode[] {
  return operations.map(operation => ({
    id: buildOpenApiOperationNodeId(pageId, operation.id),
    label: operation.summary || `${operation.method} ${operation.path}`,
    type: 'OPERATION' as const,
    parentPageId: pageId,
    operationId: operation.id,
    method: operation.method as HttpMethod,
  }));
}

/** Group operations under path-prefix folders while preserving first-seen path order. */
export function groupOperationsByPath(pageId: string, operations: GraviteeOperation[]): TreeNode[] {
  const groups = new Map<string, GraviteeOperation[]>();

  for (const operation of operations) {
    const groupKey = getOpenApiPathGroupKey(operation.path);
    const existing = groups.get(groupKey);
    if (existing) {
      existing.push(operation);
    } else {
      groups.set(groupKey, [operation]);
    }
  }

  return [...groups.entries()].map(([groupKey, groupedOperations]) => ({
    id: buildOpenApiOperationGroupNodeId(pageId, groupKey),
    label: formatOpenApiPathGroupLabel(groupKey),
    type: 'OPERATION_GROUP' as const,
    parentPageId: pageId,
    children: buildOperationNodes(pageId, groupedOperations),
  }));
}

/** Attach virtual DESCRIPTION / OPERATION children under OpenAPI pages that opted into the submenu. */
export function attachOpenApiEndpointChildren(
  nodes: TreeNode[],
  contentByPageId: ReadonlyMap<string, PortalPageContent | null>,
): TreeNode[] {
  return nodes.map(node => {
    const children = node.children ? attachOpenApiEndpointChildren(node.children, contentByPageId) : undefined;

    if (node.type !== 'PAGE') {
      return children ? { ...node, children } : node;
    }

    const content = contentByPageId.get(node.id);
    if (!shouldShowEndpointsAsSubmenu(content) || !content?.content) {
      return children?.length ? { ...node, children } : node;
    }

    const spec = parseGraviteeSpec(content.content);
    if (!spec) {
      return children?.length ? { ...node, children } : node;
    }

    const submenuChildren: TreeNode[] = [];

    if (spec.description?.trim()) {
      submenuChildren.push({
        id: buildOpenApiOperationNodeId(node.id, OPENAPI_DESCRIPTION_OPERATION_ID),
        label: 'Description',
        type: 'DESCRIPTION',
        parentPageId: node.id,
        operationId: OPENAPI_DESCRIPTION_OPERATION_ID,
      });
    }

    submenuChildren.push(
      ...(shouldGroupEndpointsByPath(content)
        ? groupOperationsByPath(node.id, spec.operations)
        : buildOperationNodes(node.id, spec.operations)),
    );

    if (!submenuChildren.length) {
      return children?.length ? { ...node, children } : node;
    }

    return {
      ...node,
      children: [...(children ?? []), ...submenuChildren],
    };
  });
}
