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
import { HttpErrorResponse } from '@angular/common/http';
import { MatDialog } from '@angular/material/dialog';
import { GIO_DIALOG_WIDTH, GioConfirmDialogComponent, GioConfirmDialogData } from '@gravitee/ui-particles-angular';
import { escape } from 'lodash';
import { Observable, of, throwError } from 'rxjs';
import { catchError, filter, map, switchMap } from 'rxjs/operators';

import { DeletionOutcome, FederatedAccessRequest } from '../../../../../entities/management-api-v2';

/**
 * Sends a deletion that may leave access behind in Solace. When the API asks for an acknowledgement, shows its message and
 * sends again once confirmed. Shows what remains before handing over the answer. Completes without a value when cancelled.
 * When Solace cannot confirm a close, offers `sendInGraviteeOnly`: give it only to a user who may close in Gravitee only.
 */
export function withAcknowledgement<T extends DeletionOutcome | null | void>(
  matDialog: MatDialog,
  send: (acknowledged: boolean) => Observable<T>,
  sendInGraviteeOnly?: (acknowledged: boolean) => Observable<T>,
): Observable<T> {
  return acknowledge(matDialog, send).pipe(
    catchError((err: HttpErrorResponse) =>
      sendInGraviteeOnly && err.error?.technicalCode === 'subscription.closeRefusedByProvider'
        ? openDialog(matDialog, {
            title: 'Solace cannot confirm the close',
            content: `<p>${escape(err.error.message)}</p><p>You can close in Gravitee only: the access may stay in Solace until you remove it there.</p>`,
            confirmButton: 'Close in Gravitee only',
          }).pipe(
            filter(confirm => confirm === true),
            switchMap(() => acknowledge(matDialog, sendInGraviteeOnly)),
          )
        : throwError(() => err),
    ),
    switchMap(outcome => {
      const content = describeOutcome(outcome || {});
      return content
        ? openDialog(matDialog, { title: 'Check what remains', content, confirmButton: 'Dismiss', disableCancel: true }).pipe(
            map(() => outcome),
          )
        : of(outcome);
    }),
  );
}

function acknowledge<T>(matDialog: MatDialog, send: (acknowledged: boolean) => Observable<T>): Observable<T> {
  return send(false).pipe(
    catchError((err: HttpErrorResponse) =>
      err.error?.technicalCode === 'subscription.acknowledgementRequired'
        ? openDialog(matDialog, {
            title: 'Access may remain in Solace',
            content: `<p>${escape(err.error.message)}</p><p>This list is as of now. It is computed again when the action runs.</p>`,
            confirmButton: 'Continue anyway',
          }).pipe(
            filter(confirm => confirm === true),
            switchMap(() => send(true)),
          )
        : throwError(() => err),
    ),
  );
}

function openDialog(matDialog: MatDialog, data: GioConfirmDialogData): Observable<boolean> {
  return matDialog
    .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
      width: GIO_DIALOG_WIDTH.MEDIUM,
      data,
      disableClose: data.disableCancel,
      role: 'alertdialog',
    })
    .afterClosed();
}

function describeOutcome({ deletionWarning, accessRequestsToRemove, skippedApis, failedApis }: DeletionOutcome): string {
  const parts: string[] = [];
  if (deletionWarning) {
    const vpns = deletionWarning.computed ? deletionWarning.messageVpns?.join(', ') || 'none known' : 'could not be computed';
    parts.push(`<p>${escape(deletionWarning.message)}</p><p>Message VPNs: ${escape(vpns)}</p>`);
  }
  if (accessRequestsToRemove?.length) {
    parts.push(`<p>Access requests to remove in Solace:</p>${list(accessRequestsToRemove.map(describeAccessRequest))}`);
  }
  if (skippedApis?.length) {
    parts.push(`<p>Not deleted, because they are published: ${escape(skippedApis.map(api => api.name).join(', '))}</p>`);
  }
  if (failedApis?.length) {
    parts.push(`<p>Failed:</p>${list(failedApis.map(api => `${api.name}: ${api.reason || 'reason not given'}`))}`);
  }
  return parts.join('');
}

export const list = (items: string[]) => `<ul>${items.map(item => `<li>${escape(item)}</li>`).join('')}</ul>`;

export const describeAccessRequest = ({ subscriptionId, registrationId, accessRequestId, identityConfirmed }: FederatedAccessRequest) =>
  identityConfirmed
    ? `${subscriptionId} (registration ${registrationId}, access request ${accessRequestId})`
    : `${subscriptionId} (search Solace for this subscription id)`;
