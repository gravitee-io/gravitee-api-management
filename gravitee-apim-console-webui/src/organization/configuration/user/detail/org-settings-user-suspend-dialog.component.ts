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
import { Component, inject } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';

export type OrgSettingsUserSuspendDialogData = {
  displayName: string;
  /** The user is suspended already: the dialog suspends it again. */
  again: boolean;
};

export type OrgSettingsUserSuspendDialogResult = {
  haltResources: boolean;
};

@Component({
  selector: 'org-settings-user-suspend-dialog',
  templateUrl: './org-settings-user-suspend-dialog.component.html',
  imports: [ReactiveFormsModule, MatDialogModule, MatButtonModule, MatCheckboxModule],
})
export class OrgSettingsUserSuspendDialogComponent {
  readonly data = inject<OrgSettingsUserSuspendDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef =
    inject<MatDialogRef<OrgSettingsUserSuspendDialogComponent, OrgSettingsUserSuspendDialogResult>>(MatDialogRef);

  // Checked by default, as the API halts the resources unless told otherwise.
  readonly haltResources = new FormControl(true, { nonNullable: true });

  onSuspend() {
    this.dialogRef.close({ haltResources: this.haltResources.value });
  }
}
