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
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatInputModule } from '@angular/material/input';

export interface DeclareSelfHostedDialogData {
  messagingServiceId: string;
}

/** Closes with the acceptance as typed, or with nothing when it is cancelled. */
@Component({
  selector: 'declare-self-hosted-dialog',
  templateUrl: './declare-self-hosted-dialog.component.html',
  styleUrls: ['./declare-self-hosted-dialog.component.scss'],
  imports: [MatButtonModule, MatDialogModule, MatInputModule, ReactiveFormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DeclareSelfHostedDialogComponent {
  protected readonly messagingServiceId = inject<DeclareSelfHostedDialogData>(MAT_DIALOG_DATA).messagingServiceId;
  protected readonly acceptance = new FormControl('', [Validators.required, Validators.pattern(/\S/), Validators.maxLength(2000)]);
}
