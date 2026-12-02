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
import { Component, DestroyRef, effect, HostListener, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTooltipModule } from '@angular/material/tooltip';
import { GioBannerModule, GioFormSlideToggleModule, GioLoaderModule, GioSaveBarModule } from '@gravitee/ui-particles-angular';
import { isEqual } from 'lodash';
import { EMPTY, merge } from 'rxjs';
import { catchError, tap } from 'rxjs/operators';

import { PortalHeaderComponent } from '../components/header/portal-header.component';
import { PortalSettings, PortalSettingsOpenAPIDocViewer } from '../../entities/portal/portalSettings';
import { PortalSettingsService } from '../../services-ngx/portal-settings.service';
import { SnackBarService } from '../../services-ngx/snack-bar.service';
import { GioPermissionService } from '../../shared/components/gio-permission/gio-permission.service';
import { HasUnsavedChanges } from '../../shared/guards/has-unsaved-changes.guard';

type OpenApiViewer = PortalSettingsOpenAPIDocViewer['openAPIDocType']['defaultType'];

interface PortalSettingsPageForm {
  portal: FormGroup<{
    apikeyHeader: FormControl<string>;
    kafkaSaslMechanisms: FormControl<string[]>;
    url: FormControl<string>;
    userCreation: FormGroup<{
      enabled: FormControl<boolean>;
      automaticValidation: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
    }>;
  }>;
  openAPIDocViewer: FormGroup<{
    openAPIDocType: FormGroup<{
      swagger: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      redoc: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      gravitee: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      scalar: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      rapidoc: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      stoplight: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      defaultType: FormControl<OpenApiViewer>;
    }>;
  }>;
}

type PortalSettingsPageFormValue = ReturnType<FormGroup<PortalSettingsPageForm>['getRawValue']>;

@Component({
  selector: 'portal-settings-page',
  imports: [
    GioBannerModule,
    GioFormSlideToggleModule,
    GioLoaderModule,
    GioSaveBarModule,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    MatSelectModule,
    MatSlideToggleModule,
    MatTooltipModule,
    PortalHeaderComponent,
    ReactiveFormsModule,
  ],
  templateUrl: './portal-settings-page.component.html',
  styleUrl: './portal-settings-page.component.scss',
})
export class PortalSettingsPageComponent implements HasUnsavedChanges {
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissionService = inject(GioPermissionService);
  private readonly portalSettingsService = inject(PortalSettingsService);
  private readonly snackBarService = inject(SnackBarService);
  private readonly canUpdate = this.permissionService.hasAnyMatching(['environment-settings-u']);

  private readonly currentSettings = signal<PortalSettings | null>(null);
  readonly settingsForm = signal<FormGroup<PortalSettingsPageForm> | null>(null);
  readonly formInitialValues = signal<PortalSettingsPageFormValue | null>(null);

  readonly settingsResource = rxResource({
    stream: () => this.portalSettingsService.get(),
  });

  readonly availableKafkaMechanisms = ['PLAIN', 'SCRAM-SHA-256', 'SCRAM-SHA-512'];

  constructor() {
    effect(() => {
      if (!this.settingsResource.hasValue()) {
        return;
      }
      this.currentSettings.set(this.settingsResource.value());
    });

    effect(onCleanup => {
      const settings = this.currentSettings();
      if (!settings) {
        return;
      }

      const form = this.createForm(settings);
      const registrationControl = form.controls.portal.controls.userCreation.controls.enabled;
      const registrationSubscription = registrationControl.valueChanges.subscribe(enabled => {
        this.updateAutomaticValidationState(form, settings, enabled);
      });

      const openApiType = form.controls.openAPIDocViewer.controls.openAPIDocType;
      const viewerSyncSubscription = merge(
        openApiType.controls.swagger.controls.enabled.valueChanges,
        openApiType.controls.redoc.controls.enabled.valueChanges,
        openApiType.controls.gravitee.controls.enabled.valueChanges,
        openApiType.controls.scalar.controls.enabled.valueChanges,
        openApiType.controls.rapidoc.controls.enabled.valueChanges,
        openApiType.controls.stoplight.controls.enabled.valueChanges,
      ).subscribe(() => this.syncOpenApiViewerControls(form));
      this.syncOpenApiViewerControls(form);

      this.settingsForm.set(form);
      this.formInitialValues.set(form.getRawValue());

      onCleanup(() => {
        registrationSubscription.unsubscribe();
        viewerSyncSubscription.unsubscribe();
      });
    });
  }

  @HostListener('window:beforeunload', ['$event'])
  beforeUnloadHandler(event: BeforeUnloadEvent): string | void {
    if (this.hasUnsavedChanges()) {
      event.preventDefault();
      event.returnValue = '';
      return '';
    }
  }

  hasUnsavedChanges(): boolean {
    const form = this.settingsForm();
    const initialValues = this.formInitialValues();
    return !!form && !!initialValues && !isEqual(form.getRawValue(), initialValues);
  }

  isSystemReadonly(property: string): boolean {
    const settings = this.currentSettings();
    return settings ? PortalSettingsService.isReadonly(settings, property) : false;
  }

  retry(): void {
    this.settingsResource.reload();
  }

  reset(): void {
    const form = this.settingsForm();
    const initialValues = this.formInitialValues();
    if (!form || !initialValues) {
      return;
    }

    form.reset(initialValues);
    const settings = this.currentSettings();
    if (settings) {
      this.updateAutomaticValidationState(form, settings, initialValues.portal.userCreation.enabled);
      this.syncOpenApiViewerControls(form);
    }
    form.markAsPristine();
  }

  save(): void {
    const form = this.settingsForm();
    const settings = this.currentSettings();
    if (!form || !settings || form.invalid || !this.hasUnsavedChanges()) {
      return;
    }

    const payload = this.toSettingsPayload(settings, form.getRawValue());
    this.portalSettingsService
      .save(payload)
      .pipe(
        tap(savedSettings => {
          this.currentSettings.set(savedSettings ?? payload);
          this.snackBarService.success('Portal settings saved successfully.');
        }),
        catchError(({ error }) => {
          this.snackBarService.error(error?.message ?? 'Unable to save portal settings.');
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  private createForm(settings: PortalSettings): FormGroup<PortalSettingsPageForm> {
    const portal = settings.portal;
    const openApiDocType = settings.openAPIDocViewer?.openAPIDocType;
    const form = new FormGroup<PortalSettingsPageForm>({
      portal: new FormGroup({
        apikeyHeader: new FormControl(
          {
            value: portal?.apikeyHeader ?? '',
            disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'portal.apikey.header'),
          },
          { nonNullable: true },
        ),
        kafkaSaslMechanisms: new FormControl(
          {
            value: portal?.kafkaSaslMechanisms ?? [],
            disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'portal.kafka.saslMechanisms'),
          },
          { nonNullable: true },
        ),
        url: new FormControl(
          {
            value: portal?.url ?? '',
            disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'portal.url'),
          },
          { nonNullable: true },
        ),
        userCreation: new FormGroup({
          enabled: new FormControl(
            {
              value: portal?.userCreation?.enabled ?? false,
              disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'portal.userCreation.enabled'),
            },
            { nonNullable: true },
          ),
          automaticValidation: new FormGroup({
            enabled: new FormControl(
              {
                value: portal?.userCreation?.automaticValidation?.enabled ?? false,
                disabled:
                  !this.canUpdate ||
                  PortalSettingsService.isReadonly(settings, 'portal.userCreation.automaticValidation.enabled') ||
                  !portal?.userCreation?.enabled,
              },
              { nonNullable: true },
            ),
          }),
        }),
      }),
      openAPIDocViewer: new FormGroup({
        openAPIDocType: new FormGroup({
          swagger: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.swagger?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.swagger.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          redoc: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.redoc?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.redoc.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          gravitee: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.gravitee?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.gravitee.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          scalar: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.scalar?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.scalar.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          rapidoc: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.rapidoc?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.rapidoc.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          stoplight: new FormGroup({
            enabled: new FormControl(
              {
                value: openApiDocType?.stoplight?.enabled ?? true,
                disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.stoplight.enabled'),
              },
              { nonNullable: true },
            ),
          }),
          defaultType: new FormControl(
            {
              value: openApiDocType?.defaultType ?? 'Swagger',
              disabled: !this.canUpdate || PortalSettingsService.isReadonly(settings, 'open.api.doc.type.default'),
            },
            { nonNullable: true },
          ),
        }),
      }),
    });

    if (!this.canUpdate) {
      form.disable();
    }
    return form;
  }

  private syncOpenApiViewerControls(form: FormGroup<PortalSettingsPageForm>): void {
    const settings = this.currentSettings();
    if (!settings) {
      return;
    }

    const openApiType = form.controls.openAPIDocViewer.controls.openAPIDocType;
    const viewers: Array<{
      control: FormControl<boolean>;
      value: OpenApiViewer;
      readonlyKey: string;
    }> = [
      {
        control: openApiType.controls.swagger.controls.enabled,
        value: 'Swagger',
        readonlyKey: 'open.api.doc.type.swagger.enabled',
      },
      {
        control: openApiType.controls.redoc.controls.enabled,
        value: 'Redoc',
        readonlyKey: 'open.api.doc.type.redoc.enabled',
      },
      {
        control: openApiType.controls.gravitee.controls.enabled,
        value: 'Gravitee',
        readonlyKey: 'open.api.doc.type.gravitee.enabled',
      },
      {
        control: openApiType.controls.scalar.controls.enabled,
        value: 'Scalar',
        readonlyKey: 'open.api.doc.type.scalar.enabled',
      },
      {
        control: openApiType.controls.rapidoc.controls.enabled,
        value: 'RapiDoc',
        readonlyKey: 'open.api.doc.type.rapidoc.enabled',
      },
      {
        control: openApiType.controls.stoplight.controls.enabled,
        value: 'Stoplight',
        readonlyKey: 'open.api.doc.type.stoplight.enabled',
      },
    ];

    const enabledViewers = viewers.filter(viewer => viewer.control.value);
    viewers.forEach(viewer => {
      if (!this.canUpdate || PortalSettingsService.isReadonly(settings, viewer.readonlyKey)) {
        return;
      }
      if (enabledViewers.length === 1 && viewer.control.value) {
        viewer.control.disable({ emitEvent: false });
      } else {
        viewer.control.enable({ emitEvent: false });
      }
    });

    const defaultType = openApiType.controls.defaultType;
    if (!enabledViewers.some(viewer => viewer.value === defaultType.value) && enabledViewers.length > 0) {
      defaultType.setValue(enabledViewers[0].value, { emitEvent: false });
    }
  }

  private updateAutomaticValidationState(
    form: FormGroup<PortalSettingsPageForm>,
    settings: PortalSettings,
    registrationEnabled: boolean,
  ): void {
    const automaticValidationControl = form.controls.portal.controls.userCreation.controls.automaticValidation.controls.enabled;
    const isReadonly = PortalSettingsService.isReadonly(settings, 'portal.userCreation.automaticValidation.enabled');
    if (this.canUpdate && registrationEnabled && !isReadonly) {
      automaticValidationControl.enable({ emitEvent: false });
    } else {
      automaticValidationControl.disable({ emitEvent: false });
    }
  }

  private toSettingsPayload(settings: PortalSettings, formValue: PortalSettingsPageFormValue): PortalSettings {
    return {
      ...settings,
      portal: {
        ...settings.portal,
        apikeyHeader: formValue.portal.apikeyHeader,
        kafkaSaslMechanisms: formValue.portal.kafkaSaslMechanisms,
        url: formValue.portal.url,
        userCreation: {
          ...settings.portal?.userCreation,
          enabled: formValue.portal.userCreation.enabled,
          automaticValidation: {
            ...settings.portal?.userCreation?.automaticValidation,
            enabled: formValue.portal.userCreation.automaticValidation.enabled,
          },
        },
      },
      openAPIDocViewer: {
        ...settings.openAPIDocViewer,
        openAPIDocType: {
          ...settings.openAPIDocViewer?.openAPIDocType,
          defaultType: formValue.openAPIDocViewer.openAPIDocType.defaultType,
          swagger: { enabled: formValue.openAPIDocViewer.openAPIDocType.swagger.enabled },
          redoc: { enabled: formValue.openAPIDocViewer.openAPIDocType.redoc.enabled },
          gravitee: { enabled: formValue.openAPIDocViewer.openAPIDocType.gravitee.enabled },
          scalar: { enabled: formValue.openAPIDocViewer.openAPIDocType.scalar.enabled },
          rapidoc: { enabled: formValue.openAPIDocViewer.openAPIDocType.rapidoc.enabled },
          stoplight: { enabled: formValue.openAPIDocViewer.openAPIDocType.stoplight.enabled },
        },
      },
    };
  }
}
