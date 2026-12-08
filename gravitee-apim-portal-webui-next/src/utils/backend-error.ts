/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { HttpErrorResponse } from '@angular/common/http';

const BUSINESS_ERROR_CODE_PREFIX = 'errors.';
const SERVER_ERROR_STATUS = 500;
const INTERNAL_ERROR_CODES = ['errors.unexpected', 'errors.queryParam'];

interface BackendError {
  code?: string;
  message?: string;
}

export interface DisplayableError {
  detail: string | null;
}

// Only 4xx codes under `errors.` are written for end users; the rest carry raw exception text.
export function toUserFacingErrorDetail(error: unknown): string | null {
  if (!(error instanceof HttpErrorResponse)) {
    return null;
  }

  const backendError: BackendError | undefined = error.error?.errors?.[0];
  const code = backendError?.code;
  const isServerFault = error.status >= SERVER_ERROR_STATUS;
  const isBusinessCode = !!code && code.startsWith(BUSINESS_ERROR_CODE_PREFIX) && !INTERNAL_ERROR_CODES.includes(code);
  if (isServerFault || !isBusinessCode) {
    return null;
  }

  return backendError?.message?.trim() || null;
}

export function toDisplayableError(error: unknown): DisplayableError {
  return { detail: toUserFacingErrorDetail(error) };
}
