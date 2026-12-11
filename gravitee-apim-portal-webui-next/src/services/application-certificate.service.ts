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
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { catchError, Observable, of, throwError } from 'rxjs';

import { ConfigService } from './config.service';
import {
  ClientCertificate,
  ClientCertificateDownload,
  ClientCertificateRequest,
  ClientCertificatesResponse,
  CreateClientCertificateInput,
  UpdateClientCertificateInput,
  ValidateCertificateResponse,
} from '../entities/application/client-certificate';

@Injectable({
  providedIn: 'root',
})
export class ApplicationCertificateService {
  constructor(
    private readonly http: HttpClient,
    private readonly configService: ConfigService,
  ) {}

  list(applicationId: string, page = 1, size = 10): Observable<ClientCertificatesResponse> {
    return this.http.get<ClientCertificatesResponse>(
      `${this.configService.baseURL}/applications/${applicationId}/certificates?page=${page}&size=${size}`,
    );
  }

  create(applicationId: string, body: CreateClientCertificateInput): Observable<ClientCertificate> {
    return this.http.post<ClientCertificate>(`${this.configService.baseURL}/applications/${applicationId}/certificates`, body);
  }

  update(applicationId: string, certId: string, body: UpdateClientCertificateInput): Observable<ClientCertificate> {
    return this.http.put<ClientCertificate>(`${this.configService.baseURL}/applications/${applicationId}/certificates/${certId}`, body);
  }

  validate(applicationId: string, certificate: string): Observable<ValidateCertificateResponse> {
    return this.http.post<ValidateCertificateResponse>(
      `${this.configService.baseURL}/applications/${applicationId}/certificates/_validate`,
      { certificate },
    );
  }

  getLatest(applicationId: string): Observable<ClientCertificateDownload> {
    return this.http.get<ClientCertificateDownload>(`${this.configService.baseURL}/applications/${applicationId}/certificates/_latest`);
  }

  /** Null when the application has no request (404). */
  getCertificateRequest(applicationId: string): Observable<ClientCertificateRequest | null> {
    return this.http
      .get<ClientCertificateRequest>(`${this.configService.baseURL}/applications/${applicationId}/certificate-request`)
      .pipe(catchError((err: unknown) => (err instanceof HttpErrorResponse && err.status === 404 ? of(null) : throwError(() => err))));
  }

  /** Replaces the request the application may already have. `csr` is PEM text or the base64 of its DER bytes. */
  submitCertificateRequest(applicationId: string, csr: string): Observable<ClientCertificateRequest> {
    return this.http.post<ClientCertificateRequest>(`${this.configService.baseURL}/applications/${applicationId}/certificate-request`, {
      csr,
    });
  }

  delete(applicationId: string, certId: string): Observable<void> {
    return this.http.delete<void>(`${this.configService.baseURL}/applications/${applicationId}/certificates/${certId}`);
  }
}
