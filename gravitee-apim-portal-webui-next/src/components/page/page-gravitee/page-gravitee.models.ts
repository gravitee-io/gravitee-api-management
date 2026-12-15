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
import { readYaml } from '../../../app/helpers/yaml-parser';

export type HttpMethod = 'GET' | 'PUT' | 'POST' | 'DELETE' | 'OPTIONS' | 'HEAD' | 'PATCH' | 'TRACE';

/** Reserved operation query value for the OpenAPI info.description submenu entry. */
export const OPENAPI_DESCRIPTION_OPERATION_ID = '__description__';

export const OPENAPI_DESCRIPTION_SECTION_ID = 'openapi-description';

export function isOpenApiDescriptionOperationId(operationId: string | null | undefined): boolean {
  return operationId === OPENAPI_DESCRIPTION_OPERATION_ID;
}

const HTTP_METHODS = new Set(['get', 'put', 'post', 'delete', 'options', 'head', 'patch', 'trace']);

export interface GraviteeParameter {
  name: string;
  in: 'path' | 'query' | 'header' | 'cookie' | string;
  required: boolean;
  description?: string;
  type: string;
  defaultValue?: string;
  enumValues?: string[];
}

export interface GraviteeSchemaNode {
  name: string;
  type: string;
  required: boolean;
  description?: string;
  enumValues?: string[];
  refName?: string;
  children?: GraviteeSchemaNode[];
}

export interface GraviteeRequestBodyInfo {
  description?: string;
  contentType: string;
  required: boolean;
  schema?: GraviteeSchemaNode;
  example?: string;
}

export interface GraviteeResponseInfo {
  status: string;
  contentType: string;
  description?: string;
  example?: string;
  schema?: GraviteeSchemaNode;
}

export interface GraviteeOperation {
  id: string;
  method: HttpMethod;
  path: string;
  summary: string;
  description?: string;
  tag: string;
  parameters: GraviteeParameter[];
  hasRequestBody: boolean;
  requestBody?: GraviteeRequestBodyInfo;
  /** All documented response status codes for this operation. */
  responses: GraviteeResponseInfo[];
  /** Primary success (or first) response — used for try-it examples. */
  response?: GraviteeResponseInfo;
}

export interface GraviteeSpecView {
  title: string;
  version: string;
  description: string;
  servers: string[];
  operations: GraviteeOperation[];
  operationsByTag: Array<{ tag: string; operations: GraviteeOperation[] }>;
  rawContent: string;
}

type JsonSchema = {
  type?: string | string[];
  format?: string;
  title?: string;
  description?: string;
  default?: unknown;
  example?: unknown;
  enum?: unknown[];
  required?: string[];
  properties?: Record<string, JsonSchema | { $ref?: string }>;
  items?: JsonSchema | { $ref?: string };
  allOf?: Array<JsonSchema | { $ref?: string }>;
  oneOf?: Array<JsonSchema | { $ref?: string }>;
  anyOf?: Array<JsonSchema | { $ref?: string }>;
  $ref?: string;
};

type OpenApiLike = {
  info?: { title?: string; version?: string; description?: string };
  servers?: Array<{ url?: string }>;
  paths?: Record<string, Record<string, unknown>>;
  components?: { schemas?: Record<string, unknown>; parameters?: Record<string, unknown> };
};

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : undefined;
}

function resolveRef(document: OpenApiLike, ref: string): unknown {
  if (!ref.startsWith('#/')) {
    return undefined;
  }
  let current: unknown = document;
  for (const part of ref.slice(2).split('/')) {
    const record = asRecord(current);
    if (!record) {
      return undefined;
    }
    current = record[part];
  }
  return current;
}

function refNameFromPointer(ref: string): string | undefined {
  const match = ref.match(/\/([^/]+)$/);
  return match?.[1];
}

function schemaType(schema: JsonSchema | undefined, refName?: string): string {
  if (!schema) {
    return refName ?? 'object';
  }
  if (schema.enum?.length) {
    return 'enum';
  }
  if (refName && (!schema.type || schema.type === 'object')) {
    return refName;
  }
  const type = Array.isArray(schema.type) ? schema.type.join(' | ') : schema.type;
  if (!type) {
    if (schema.properties || schema.allOf?.length) {
      return refName ?? 'object';
    }
    if (schema.items) {
      return 'array';
    }
    return refName ?? 'object';
  }
  if (type === 'array') {
    return 'array';
  }
  return schema.format ? `${type} (${schema.format})` : type;
}

type ResolvedJsonSchema = JsonSchema & { __refName?: string };

function mergeAllOfSchemas(document: OpenApiLike, parts: Array<JsonSchema | { $ref?: string }>, seen: Set<string>): JsonSchema {
  const merged: JsonSchema = { type: 'object', properties: {}, required: [] };
  for (const part of parts) {
    const { schema: resolved } = resolveSchema(document, part, seen);
    if (!resolved) {
      continue;
    }
    if (resolved.properties) {
      merged.properties = { ...merged.properties, ...resolved.properties };
    }
    if (resolved.required?.length) {
      merged.required = [...new Set([...(merged.required ?? []), ...resolved.required])];
    }
    if (resolved.description && !merged.description) {
      merged.description = resolved.description;
    }
    if (resolved.type && !merged.type) {
      merged.type = resolved.type;
    }
  }
  return merged;
}

function resolveSchema(
  document: OpenApiLike,
  schemaLike: JsonSchema | { $ref?: string } | undefined,
  seen: Set<string>,
): { schema?: ResolvedJsonSchema; nextSeen: Set<string> } {
  if (!schemaLike) {
    return { nextSeen: seen };
  }

  const record = asRecord(schemaLike) as (JsonSchema & { $ref?: string }) | undefined;
  if (!record) {
    return { nextSeen: seen };
  }

  if (typeof record.$ref === 'string') {
    const refName = refNameFromPointer(record.$ref);
    if (seen.has(record.$ref)) {
      return { schema: { type: 'object', __refName: refName }, nextSeen: seen };
    }
    const nextSeen = new Set(seen);
    nextSeen.add(record.$ref);
    const resolved = asRecord(resolveRef(document, record.$ref)) as JsonSchema | undefined;
    if (!resolved) {
      return { schema: { type: 'object', __refName: refName }, nextSeen };
    }
    return { schema: { ...resolved, __refName: refName }, nextSeen };
  }

  if (record.allOf?.length) {
    const merged = mergeAllOfSchemas(document, record.allOf, seen);
    return {
      schema: {
        ...merged,
        description: record.description ?? merged.description,
        title: record.title ?? merged.title,
      },
      nextSeen: seen,
    };
  }

  return { schema: record, nextSeen: seen };
}

function buildSchemaNode(
  document: OpenApiLike,
  name: string,
  schemaLike: JsonSchema | { $ref?: string } | undefined,
  required: boolean,
  seen: Set<string> = new Set(),
): GraviteeSchemaNode | undefined {
  const { schema: resolved, nextSeen } = resolveSchema(document, schemaLike, seen);
  if (!resolved) {
    return undefined;
  }

  const refName = resolved.__refName;
  const type = schemaType(resolved, refName);
  const node: GraviteeSchemaNode = {
    name,
    type,
    required,
    description: typeof resolved.description === 'string' ? resolved.description : undefined,
    enumValues: resolved.enum?.map(String),
    refName,
  };

  if (resolved.properties) {
    const requiredProps = new Set(resolved.required ?? []);
    node.children = Object.entries(resolved.properties)
      .map(([propertyName, propertySchema]) =>
        buildSchemaNode(document, propertyName, propertySchema as JsonSchema, requiredProps.has(propertyName), nextSeen),
      )
      .filter((child): child is GraviteeSchemaNode => Boolean(child));
  } else if (resolved.items) {
    const itemNode = buildSchemaNode(document, 'items', resolved.items as JsonSchema, false, nextSeen);
    if (itemNode) {
      node.type = `array of ${itemNode.refName || itemNode.type}`;
      if (itemNode.children?.length) {
        node.children = itemNode.children;
      }
    }
  } else if (resolved.oneOf?.length || resolved.anyOf?.length) {
    const variants = resolved.oneOf ?? resolved.anyOf ?? [];
    node.type = resolved.oneOf ? 'oneOf' : 'anyOf';
    node.children = variants
      .map((variant, index) => buildSchemaNode(document, `option ${index + 1}`, variant as JsonSchema, false, nextSeen))
      .filter((child): child is GraviteeSchemaNode => Boolean(child));
  }

  return node;
}

function extractMediaSchema(
  document: OpenApiLike,
  content: Record<string, unknown> | undefined,
): { contentType: string; schema?: GraviteeSchemaNode; example?: string } {
  const contentType = content?.['application/json']
    ? 'application/json'
    : Object.keys(content ?? {})[0] ?? 'application/json';
  const media = asRecord(content?.[contentType]) ?? {};
  let example: string | undefined;

  if (media['example'] !== undefined) {
    example = JSON.stringify(media['example'], null, 2);
  } else {
    const examples = asRecord(media['examples']);
    const firstExample = examples ? Object.values(examples)[0] : undefined;
    const firstExampleRecord = asRecord(firstExample);
    if (firstExampleRecord && firstExampleRecord['value'] !== undefined) {
      example = JSON.stringify(firstExampleRecord['value'], null, 2);
    }
  }

  const schema = buildSchemaNode(document, 'schema', media['schema'] as JsonSchema | undefined, false);
  if (!example && media['schema']) {
    example = JSON.stringify(schemaToExample(document, media['schema'] as JsonSchema, new Set()), null, 2);
  }

  return { contentType, schema, example };
}

function schemaToExample(document: OpenApiLike, schema: JsonSchema | undefined, seen: Set<string>): unknown {
  const { schema: resolved, nextSeen } = resolveSchema(document, schema, seen);
  if (!resolved) {
    return {};
  }
  if (resolved.example !== undefined) {
    return resolved.example;
  }
  if (resolved.enum?.length) {
    return resolved.enum[0];
  }
  if (resolved.type === 'string') {
    return resolved.format === 'date-time' ? '2024-01-01T00:00:00Z' : 'string';
  }
  if (resolved.type === 'integer' || resolved.type === 'number') {
    return 0;
  }
  if (resolved.type === 'boolean') {
    return true;
  }
  if (resolved.type === 'array' || resolved.items) {
    return [schemaToExample(document, resolved.items as JsonSchema | undefined, nextSeen)];
  }
  if (resolved.properties) {
    const result: Record<string, unknown> = {};
    Object.entries(resolved.properties).forEach(([key, value]) => {
      result[key] = schemaToExample(document, value as JsonSchema, nextSeen);
    });
    return result;
  }
  return resolved.__refName ? { $ref: resolved.__refName } : {};
}

function getRequestBodyInfo(document: OpenApiLike, requestBody: Record<string, unknown> | undefined): GraviteeRequestBodyInfo | undefined {
  if (!requestBody) {
    return undefined;
  }

  let body = requestBody;
  if (typeof body['$ref'] === 'string') {
    const resolved = asRecord(resolveRef(document, body['$ref'] as string));
    if (!resolved) {
      return undefined;
    }
    body = resolved;
  }

  const content = asRecord(body['content']) as Record<string, unknown> | undefined;
  const { contentType, schema, example } = extractMediaSchema(document, content);

  return {
    description: typeof body['description'] === 'string' ? body['description'] : undefined,
    contentType,
    required: Boolean(body['required']),
    schema,
    example,
  };
}

function normalizeParameter(document: OpenApiLike, parameter: unknown): GraviteeParameter | undefined {
  let param = asRecord(parameter);
  if (!param) {
    return undefined;
  }
  if (typeof param['$ref'] === 'string') {
    param = asRecord(resolveRef(document, param['$ref'] as string));
    if (!param) {
      return undefined;
    }
  }

  const schemaRaw = param['schema'];
  let schema = asRecord(schemaRaw) as JsonSchema | undefined;
  if (schema?.$ref) {
    schema = asRecord(resolveRef(document, schema.$ref)) as JsonSchema | undefined;
  }

  return {
    name: String(param['name'] ?? ''),
    in: String(param['in'] ?? 'query'),
    required: Boolean(param['required']),
    description: typeof param['description'] === 'string' ? param['description'] : undefined,
    type: schemaType(schema),
    defaultValue:
      schema?.default !== undefined
        ? String(schema.default)
        : param['example'] !== undefined
          ? String(param['example'])
          : undefined,
    enumValues: schema?.enum?.map(String),
  };
}

function compareResponseStatus(a: string, b: string): number {
  if (a === 'default') {
    return 1;
  }
  if (b === 'default') {
    return -1;
  }
  const aNum = Number.parseInt(a, 10);
  const bNum = Number.parseInt(b, 10);
  if (!Number.isNaN(aNum) && !Number.isNaN(bNum) && aNum !== bNum) {
    return aNum - bNum;
  }
  return a.localeCompare(b);
}

function getResponseInfoForStatus(
  document: OpenApiLike,
  responses: Record<string, unknown>,
  status: string,
): GraviteeResponseInfo {
  let response = asRecord(responses[status]);
  if (response && typeof response['$ref'] === 'string') {
    response = asRecord(resolveRef(document, response['$ref'] as string));
  }
  if (!response) {
    return { status, contentType: 'application/json' };
  }

  const content = asRecord(response['content']) as Record<string, unknown> | undefined;
  const { contentType, schema, example } = extractMediaSchema(document, content);

  return {
    status,
    contentType,
    description: typeof response['description'] === 'string' ? response['description'] : undefined,
    example,
    schema,
  };
}

function getResponsesInfo(document: OpenApiLike, responses: Record<string, unknown> | undefined): GraviteeResponseInfo[] {
  if (!responses) {
    return [];
  }
  return Object.keys(responses)
    .sort(compareResponseStatus)
    .map(status => getResponseInfoForStatus(document, responses, status));
}

function getPrimaryResponse(responses: GraviteeResponseInfo[]): GraviteeResponseInfo | undefined {
  return responses.find(response => response.status.startsWith('2')) ?? responses.find(response => response.status === 'default') ?? responses[0];
}

function createOperationId(method: string, path: string, operation: Record<string, unknown>): string {
  if (typeof operation['operationId'] === 'string' && operation['operationId']) {
    return operation['operationId'];
  }
  return `${method}_${path}`.replace(/[{}/:]/g, '_');
}

export function parseGraviteeSpec(content: string): GraviteeSpecView | null {
  try {
    const trimmed = content.trim();
    const parsed = (trimmed.startsWith('{') || trimmed.startsWith('[') ? JSON.parse(trimmed) : readYaml(trimmed)) as OpenApiLike;
    if (!parsed || typeof parsed !== 'object') {
      return null;
    }

    const operations: GraviteeOperation[] = [];
    Object.entries(parsed.paths ?? {}).forEach(([path, pathItem]) => {
      const pathRecord = asRecord(pathItem);
      if (!pathRecord) {
        return;
      }

      const pathParameters = ((pathRecord['parameters'] as unknown[]) ?? [])
        .map(parameter => normalizeParameter(parsed, parameter))
        .filter((parameter): parameter is GraviteeParameter => Boolean(parameter?.name));

      Object.entries(pathRecord).forEach(([method, operationValue]) => {
        if (!HTTP_METHODS.has(method.toLowerCase())) {
          return;
        }
        const operation = asRecord(operationValue);
        if (!operation) {
          return;
        }

        const operationParameters = ((operation['parameters'] as unknown[]) ?? [])
          .map(parameter => normalizeParameter(parsed, parameter))
          .filter((parameter): parameter is GraviteeParameter => Boolean(parameter?.name));

        const merged = [...pathParameters];
        operationParameters.forEach(parameter => {
          const index = merged.findIndex(existing => existing.name === parameter.name && existing.in === parameter.in);
          if (index >= 0) {
            merged[index] = parameter;
          } else {
            merged.push(parameter);
          }
        });

        const tags = Array.isArray(operation['tags']) ? (operation['tags'] as string[]) : [];
        const tag = tags[0] ?? 'Endpoints';
        const requestBody = getRequestBodyInfo(parsed, asRecord(operation['requestBody']));
        const methodUpper = method.toUpperCase() as HttpMethod;
        const responseList = getResponsesInfo(parsed, asRecord(operation['responses']) as Record<string, unknown> | undefined);

        operations.push({
          id: createOperationId(method, path, operation),
          method: methodUpper,
          path,
          summary: String(operation['summary'] || operation['operationId'] || path),
          description: typeof operation['description'] === 'string' ? operation['description'] : undefined,
          tag,
          parameters: merged,
          hasRequestBody: Boolean(requestBody),
          requestBody,
          responses: responseList,
          response: getPrimaryResponse(responseList),
        });
      });
    });

    const tags = [...new Set(operations.map(operation => operation.tag))];
    const servers = (parsed.servers ?? []).map(server => server.url).filter((url): url is string => Boolean(url));

    return {
      title: parsed.info?.title ?? 'OpenAPI',
      version: parsed.info?.version ?? '',
      description: parsed.info?.description ?? '',
      servers,
      operations,
      operationsByTag: tags.map(tag => ({
        tag,
        operations: operations.filter(operation => operation.tag === tag),
      })),
      rawContent: content,
    };
  } catch {
    return null;
  }
}

export function buildRequestUrl(
  operation: GraviteeOperation,
  serverUrl: string,
  pathValues: Record<string, string>,
  queryValues: Record<string, string>,
): string {
  let path = operation.path;
  Object.entries(pathValues).forEach(([name, value]) => {
    path = path.replace(`{${name}}`, encodeURIComponent(value));
  });

  const query = new URLSearchParams();
  Object.entries(queryValues).forEach(([name, value]) => {
    if (value) {
      query.set(name, value);
    }
  });

  const normalizedServer = (serverUrl || '').replace(/\/$/, '');
  const queryString = query.toString();
  return `${normalizedServer}${path}${queryString ? `?${queryString}` : ''}`;
}

export function downloadSpecContent(specContent: string, title: string): void {
  const trimmed = specContent.trim();
  const isYaml = !trimmed.startsWith('{');
  const extension = isYaml ? 'yaml' : 'json';
  const mimeType = isYaml ? 'application/yaml' : 'application/json';
  const blob = new Blob([specContent], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = `${title.replace(/[^a-z0-9-_]+/gi, '-').toLowerCase() || 'openapi'}.${extension}`;
  anchor.click();
  URL.revokeObjectURL(url);
}

export function getOperationSectionId(operationId: string): string {
  return `operation-${operationId}`;
}

function isScrollableElement(element: HTMLElement): boolean {
  const style = getComputedStyle(element);
  const overflowY = style.overflowY;
  return overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay';
}

export function getDocsScrollContainer(docsRoot: HTMLElement): HTMLElement | null {
  let parent = docsRoot.parentElement;
  const scrollables: HTMLElement[] = [];

  while (parent) {
    if (isScrollableElement(parent)) {
      scrollables.push(parent);
    }
    parent = parent.parentElement;
  }

  const scrollingAncestor = [...scrollables].reverse().find(element => element.scrollHeight > element.clientHeight + 1);
  if (scrollingAncestor) {
    return scrollingAncestor;
  }

  const outermostScrollable = scrollables.at(-1);
  if (outermostScrollable) {
    return outermostScrollable;
  }

  return document.scrollingElement instanceof HTMLElement ? document.scrollingElement : null;
}

export function getDocsStickyHeaderOffset(element: HTMLElement): number {
  const shell = element.closest('[data-testid="gravitee-renderer"]');
  if (!(shell instanceof HTMLElement)) {
    return 0;
  }

  const raw = getComputedStyle(shell).getPropertyValue('--docs-sticky-header-offset').trim();
  const parsed = Number.parseFloat(raw);
  return Number.isFinite(parsed) ? parsed : 0;
}

export function findOperationSectionElement(docsRoot: HTMLElement | null | undefined, operationId: string): HTMLElement | null {
  const sectionId = getOperationSectionId(operationId);
  const scoped = docsRoot?.querySelector<HTMLElement>(`#${CSS.escape(sectionId)}`);
  return scoped ?? document.getElementById(sectionId);
}

export function scrollOperationSectionIntoView(element: HTMLElement, scrollContainer?: HTMLElement | null): void {
  const container = scrollContainer ?? getDocsScrollContainer(element);
  const headerOffset = getDocsStickyHeaderOffset(element);

  if (container) {
    const top =
      element.getBoundingClientRect().top - container.getBoundingClientRect().top + container.scrollTop - headerOffset;
    container.scrollTo({ top: Math.max(0, top), behavior: 'smooth' });
    return;
  }

  element.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
}
