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

export type ClientCertificateStatus = 'ACTIVE' | 'ACTIVE_WITH_END' | 'SCHEDULED' | 'REVOKED';

export interface ClientCertificate {
  id: string;
  name: string;
  status: ClientCertificateStatus;
  subject?: string;
  issuer?: string;
  fingerprint?: string;
  createdAt?: string;
  startsAt?: string;
  endsAt?: string;
}

export interface ClientCertificateDownload {
  id: string;
  name: string;
  certificate: string;
}

export interface CreateClientCertificateInput {
  name: string;
  certificate: string;
  startsAt?: string;
  endsAt?: string;
}

export interface ValidateCertificateResponse {
  certificateExpiration?: string;
  subject?: string;
  issuer?: string;
}

export interface UpdateClientCertificateInput {
  name?: string;
  startsAt?: string;
  endsAt?: string;
}

export interface PaginateMetaData {
  totalElements: number;
}

export interface ClientCertificatesResponse {
  data?: ClientCertificate[];
  metadata?: {
    paginateMetaData?: PaginateMetaData;
  };
}

export type ClientCertificateRequestStatus = 'PENDING' | 'ISSUED';

export interface ClientCertificateRequest {
  id: string;
  /** PEM, as stored: a DER request is converted by the server. */
  csr: string;
  status: ClientCertificateRequestStatus;
  /** RFC 2253, e.g. `CN=payments.example.test,O=Example,C=CH`; absent when the server cannot read it. */
  subject?: string;
  createdAt?: string;
}
