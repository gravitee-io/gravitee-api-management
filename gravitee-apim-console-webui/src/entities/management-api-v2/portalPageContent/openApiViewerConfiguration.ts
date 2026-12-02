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
export enum OpenApiViewer {
  Swagger = 'SWAGGER',
  Redoc = 'REDOC',
  Gravitee = 'GRAVITEE',
  Scalar = 'SCALAR',
  RapiDoc = 'RAPIDOC',
  Stoplight = 'STOPLIGHT',
}

export enum OpenApiDocExpansion {
  List = 'list',
  Full = 'full',
  None = 'none',
}

export interface OpenApiViewerConfiguration {
  viewer: OpenApiViewer;
  tryItURL: string;
  /**
   * When true, OpenAPI operations are listed as submenu items under this page in the portal docs tree.
   */
  showEndpointsAsSubmenu?: boolean;
  /**
   * When true (and endpoints are shown as a submenu), group operations by the first path segment.
   * Used by the Gravitee OpenAPI renderer. Defaults to true.
   */
  groupEndpointsByPath?: boolean;
  /** Swagger UI only — omit for Redoc / Scalar / RapiDoc / Gravitee / Stoplight payloads. */
  tryIt?: boolean;
  disableSyntaxHighlight?: boolean;
  tryItAnonymous?: boolean;
  showURL?: boolean;
  entrypointsAsServers?: boolean;
  contextPathAsServerPath?: boolean;
  displayOperationId?: boolean;
  usePkce?: boolean;
  docExpansion?: OpenApiDocExpansion;
  enableFiltering?: boolean;
  showExtensions?: boolean;
  showCommonExtensions?: boolean;
  maxDisplayedTags?: number;
}
