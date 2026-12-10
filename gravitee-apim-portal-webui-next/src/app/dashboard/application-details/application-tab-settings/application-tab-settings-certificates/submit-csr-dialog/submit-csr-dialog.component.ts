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
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { map } from 'rxjs';

import { ApplicationCertificateService } from '../../../../../../services/application-certificate.service';
import {
  CSR_FILE_ACCEPT,
  CSR_MAX_LENGTH,
  CsrError,
  CsrFileContent,
  DerCsrFile,
  pemOnlyValidator,
  readCsrFile,
  toCsrError,
} from '../../../../../../utils/certificate-signing-request';

export interface SubmitCsrDialogData {
  applicationId: string;
}

/** Closes with true once the request is stored. */
@Component({
  selector: 'app-submit-csr-dialog',
  imports: [MatDialogModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatIconModule, ReactiveFormsModule],
  templateUrl: './submit-csr-dialog.component.html',
  styleUrl: './submit-csr-dialog.component.scss',
})
export class SubmitCsrDialogComponent {
  private readonly dialogRef = inject<MatDialogRef<SubmitCsrDialogComponent, boolean>>(MatDialogRef);
  private readonly certService = inject(ApplicationCertificateService);
  private readonly destroyRef = inject(DestroyRef);
  readonly data: SubmitCsrDialogData = inject(MAT_DIALOG_DATA);

  readonly csrFileAccept = CSR_FILE_ACCEPT;
  readonly csrControl = new FormControl('', { nonNullable: true, validators: [pemOnlyValidator] });

  readonly derCsrFile = signal<DerCsrFile | null>(null);
  readonly csrError = signal<CsrError | null>(null);
  readonly hasSubmitError = signal(false);
  readonly isSubmitting = signal(false);
  readonly isReadingCsrFile = signal(false);
  /** Counts file selections and removals, so that a read that is no longer the latest is ignored. */
  private csrFileSelection = 0;

  private readonly pastedCsr = toSignal(this.csrControl.valueChanges.pipe(map(value => value.trim())), { initialValue: '' });
  private readonly isPastedCsrValid = toSignal(this.csrControl.statusChanges.pipe(map(status => status === 'VALID')), {
    initialValue: true,
  });
  private readonly csr = computed(() => this.derCsrFile()?.base64 ?? this.pastedCsr());
  readonly canSubmit = computed(
    () => !this.isSubmitting() && !this.isReadingCsrFile() && !!this.csr() && (this.derCsrFile() !== null || this.isPastedCsrValid()),
  );

  async onCsrFileSelected(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    const selection = ++this.csrFileSelection;
    input.value = '';
    this.clearErrors();
    this.isReadingCsrFile.set(true);

    let content: CsrFileContent;
    try {
      content = await readCsrFile(file);
    } catch {
      if (selection === this.csrFileSelection) {
        this.isReadingCsrFile.set(false);
        this.derCsrFile.set(null);
        this.csrControl.setValue('');
        this.csrError.set('unreadable');
      }
      return;
    }
    if (selection !== this.csrFileSelection) return;
    this.isReadingCsrFile.set(false);

    if (content.kind === 'pem') {
      this.derCsrFile.set(null);
      this.csrControl.setValue(content.text);
    } else {
      this.csrControl.setValue('');
      this.derCsrFile.set(content.file);
    }
  }

  removeDerCsrFile(): void {
    this.csrFileSelection++;
    this.isReadingCsrFile.set(false);
    this.derCsrFile.set(null);
    this.clearErrors();
  }

  submit(): void {
    if (!this.canSubmit()) return;
    const csr = this.csr();
    this.clearErrors();

    if (csr.length > CSR_MAX_LENGTH) {
      this.csrError.set('tooLong');
      return;
    }

    this.setSubmitting(true);
    this.certService
      .submitCertificateRequest(this.data.applicationId, csr)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.setSubmitting(false);
          this.dialogRef.close(true);
        },
        error: err => {
          this.setSubmitting(false);
          const csrError = toCsrError(err);
          if (csrError) {
            this.csrError.set(csrError);
          } else {
            this.hasSubmitError.set(true);
          }
        },
      });
  }

  /** Once the server has the request, closing the dialog would hide that it was stored. */
  private setSubmitting(isSubmitting: boolean): void {
    this.isSubmitting.set(isSubmitting);
    this.dialogRef.disableClose = isSubmitting;
  }

  private clearErrors(): void {
    this.csrError.set(null);
    this.hasSubmitError.set(false);
  }
}
