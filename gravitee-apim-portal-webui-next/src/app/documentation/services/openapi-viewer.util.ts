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
import { ViewerEnum } from '../../../entities/page/page-configuration';

/**
 * Resolve which OpenAPI renderer to use.
 * Page-level viewer (Configure OpenAPI Viewer) wins; portal defaultType is the fallback.
 */
export function resolveOpenApiViewer(
  pageViewer: string | null | undefined,
  portalDefaultType: string | null | undefined,
): ViewerEnum {
  const configuredViewer = pageViewer ?? portalDefaultType;
  const normalized = configuredViewer?.toLowerCase();

  if (normalized === ViewerEnum.Gravitee.toLowerCase()) {
    return ViewerEnum.Gravitee;
  }
  if (normalized === ViewerEnum.Redoc.toLowerCase()) {
    return ViewerEnum.Redoc;
  }
  if (normalized === ViewerEnum.Scalar.toLowerCase()) {
    return ViewerEnum.Scalar;
  }
  if (normalized === ViewerEnum.RapiDoc.toLowerCase()) {
    return ViewerEnum.RapiDoc;
  }
  if (normalized === ViewerEnum.Stoplight.toLowerCase()) {
    return ViewerEnum.Stoplight;
  }
  return ViewerEnum.Swagger;
}
