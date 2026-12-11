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

import { toUserFacingErrorDetail } from './backend-error';

describe('toUserFacingErrorDetail', () => {
  const responseWith = (code: string | undefined, message: string | undefined, status = 400) =>
    new HttpErrorResponse({ status, error: { errors: [{ code, message }] } });

  it('should return the message of a business error', () => {
    expect(toUserFacingErrorDetail(responseWith('errors.plan.subscribed', 'Already subscribed.'))).toEqual('Already subscribed.');
  });

  it('should ignore the message of an unexpected error', () => {
    expect(toUserFacingErrorDetail(responseWith('errors.unexpected', 'java.lang.NullPointerException'))).toBeNull();
  });

  it('should ignore a server fault, whatever its code', () => {
    const technical = responseWith('errors.technical', 'An error occurred while trying to get a plan by id: plan-1', 500);
    expect(toUserFacingErrorDetail(technical)).toBeNull();
  });

  it('should ignore a query parameter error, which carries the parse failure', () => {
    expect(toUserFacingErrorDetail(responseWith('errors.queryParam', 'For input string: "abc"'))).toBeNull();
  });

  it('should ignore a constraint violation, which is coded by property path and echoes the submitted value', () => {
    expect(toUserFacingErrorDetail(responseWith('subscribe.arg1.plan', 'must not be null\nsecret-value'))).toBeNull();
  });

  it('should ignore an error without a code', () => {
    expect(toUserFacingErrorDetail(responseWith(undefined, 'Some message'))).toBeNull();
  });

  it('should ignore a business error with a blank message', () => {
    expect(toUserFacingErrorDetail(responseWith('errors.plan.subscribed', '   '))).toBeNull();
  });

  it('should ignore a response without an error body', () => {
    expect(toUserFacingErrorDetail(new HttpErrorResponse({ status: 500 }))).toBeNull();
  });

  it('should ignore anything that is not an http error', () => {
    expect(toUserFacingErrorDetail(new Error('boom'))).toBeNull();
  });
});
