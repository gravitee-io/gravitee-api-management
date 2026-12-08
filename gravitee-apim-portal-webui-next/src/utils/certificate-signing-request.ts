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
import { AbstractControl, ValidatorFn } from '@angular/forms';

/** A CSR read from a binary (DER) file: it is sent as base64. */
export interface DerCsrFile {
  fileName: string;
  base64: string;
}

/** What a CSR file holds: PEM text, for the text field, or a binary request, sent as base64. */
export type CsrFileContent = { kind: 'pem'; text: string } | { kind: 'der'; file: DerCsrFile };

/** `invalid` and `tooLong` come from the Portal API; `unreadable` is a file the browser could not read. */
export type CsrError = 'invalid' | 'tooLong' | 'unreadable';

/** The Portal API refuses a longer request (`maxLength` of the CSR fields). */
export const CSR_MAX_LENGTH = 16_384;

/** The file types offered when uploading a CSR. */
export const CSR_FILE_ACCEPT = '.csr,.req,.pem';

const PEM_BEGIN = '-----BEGIN ';
/** A UTF-8 byte order mark, as read one character per byte. */
const UTF8_BOM = 'ï»¿';

/** The codes the Portal API gives a refused certificate signing request. */
const CSR_ERROR_CODES: Record<string, CsrError> = {
  'errors.clientCertificateRequest.invalid': 'invalid',
  'errors.clientCertificateRequest.tooLong': 'tooLong',
};

/** A pasted CSR must be PEM: binary requests can only be uploaded. */
export const pemOnlyValidator: ValidatorFn = (control: AbstractControl) => {
  const value = ((control.value as string) ?? '').trim();
  return value && !value.startsWith(PEM_BEGIN) ? { notPem: true } : null;
};

/**
 * A PEM file (with or without a byte order mark) is returned as text, where it can be checked; any other file is taken
 * as a DER request, for the server to convert or refuse. Rejects when the browser cannot read the file.
 */
export async function readCsrFile(file: File): Promise<CsrFileContent> {
  const binary = toBinaryString(await readFileBytes(file));
  const text = binary.startsWith(UTF8_BOM) ? binary.slice(UTF8_BOM.length) : binary;
  if (text.trim().startsWith(PEM_BEGIN)) {
    return { kind: 'pem', text };
  }
  return { kind: 'der', file: { fileName: file.name, base64: btoa(binary) } };
}

/** The CSR error of a 400 answer from the Portal API, recognised by its code; null for any other error. */
export function toCsrError(err: unknown): CsrError | null {
  if (!(err instanceof HttpErrorResponse) || err.status !== 400) return null;
  const errors = (err.error?.errors ?? []) as Array<{ code?: string }>;
  return errors.map(e => CSR_ERROR_CODES[e.code ?? '']).find(csrError => !!csrError) ?? null;
}

function readFileBytes(file: File): Promise<Uint8Array> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(new Uint8Array(reader.result as ArrayBuffer));
    reader.onerror = reject;
    reader.readAsArrayBuffer(file);
  });
}

/** One character per byte, as btoa expects. */
function toBinaryString(bytes: Uint8Array): string {
  let binary = '';
  bytes.forEach(byte => (binary += String.fromCharCode(byte)));
  return binary;
}
