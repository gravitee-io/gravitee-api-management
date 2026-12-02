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
import { Component, DestroyRef, OnInit, inject, Inject } from '@angular/core';
import { FormControl, FormGroup } from '@angular/forms';
import { MatDialog } from '@angular/material/dialog';
import { combineLatest, EMPTY, Observable, of, Subject } from 'rxjs';
import { catchError, filter, map, tap } from 'rxjs/operators';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { GioConfirmDialogComponent, GioConfirmDialogData, GioLicenseService } from '@gravitee/ui-particles-angular';
import { isEmpty } from 'lodash';

import { PortalSettingsService } from '../../../services-ngx/portal-settings.service';
import { SnackBarService } from '../../../services-ngx/snack-bar.service';
import { PortalSettings } from '../../../entities/portal/portalSettings';
import { BrandedSender } from '../../../entities/brandedSender';
import { GioPermissionService } from '../../../shared/components/gio-permission/gio-permission.service';
import { CorsUtil } from '../../../shared/utils';
import { unwrapQuotedSender } from '../../../shared/utils/unwrap-quoted-sender.util';
import { Constants } from '../../../entities/Constants';

interface PortalForm {
  company: FormGroup<{
    name: FormControl<string>;
  }>;
  security: FormGroup<{
    keyless: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    apikey: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    customApiKey: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    customApiKeyReuse: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    sharedApiKey: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    oauth2: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    jwt: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    push: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    mtls: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
  }>;
  api: FormGroup<{
    labelsDictionary: FormControl<string[]>;
    primaryOwnerMode: FormControl<string>;
  }>;
  apiProduct: FormGroup<{
    primaryOwnerMode: FormControl<string>;
  }>;
  dashboards: FormGroup<{
    apiStatus: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
  }>;
  kafkaPortRouting: FormGroup<{
    enabled: FormControl<boolean>;
  }>;
  portal: FormGroup<{
    apikeyHeader: FormControl<string>;
    url: FormControl<string>;
    homepageTitle: FormControl<string>;
    homepageTitleToggle: FormControl<string>;
    apis: FormGroup<{
      tilesMode: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
      documentationOnlyMode: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
    }>;
    support: FormGroup<{
      enabled: FormControl<boolean>;
    }>;
    rating: FormGroup<{
      enabled: FormControl<boolean>;
      comment: FormGroup<{
        mandatory: FormControl<boolean>;
      }>;
    }>;
    userCreation: FormGroup<{
      enabled: FormControl<boolean>;
      automaticValidation: FormGroup<{
        enabled: FormControl<boolean>;
      }>;
    }>;
    analytics: FormGroup<{
      enabled: FormControl<boolean>;
      trackingId: FormControl<string>;
    }>;
    uploadMedia: FormGroup<{
      enabled: FormControl<boolean>;
      maxSizeInOctet: FormControl<number>;
    }>;
  }>;
  portalNext: FormGroup<{
    access: FormGroup<{ enabled: FormControl<boolean | null> }>;
    mtls: FormGroup<{ enabled: FormControl<boolean | null> }>;
    analytics: FormGroup<{ enabled: FormControl<boolean | null> }>;
    applications: FormGroup<{
      membership: FormGroup<{
        enabled: FormControl<boolean | null>;
        transferOwnership: FormGroup<{ enabled: FormControl<boolean | null> }>;
        invitations: FormGroup<{ enabled: FormControl<boolean | null> }>;
      }>;
    }>;
    catalog: FormGroup<{ fuzzySearch: FormGroup<{ enabled: FormControl<boolean | null> }> }>;
  }>;
  scheduler: FormGroup<{
    tasks: FormControl<number>;
    notifications: FormControl<string>;
  }>;
  documentation: FormGroup<{
    url: FormControl<string>;
    pageNotFoundMessage: FormControl<string>;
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
      defaultType: FormControl<'Swagger' | 'Redoc' | 'Gravitee' | 'Scalar' | 'RapiDoc' | 'Stoplight'>;
    }>;
  }>;
  cors: FormGroup<{
    allowOrigin: FormControl<string[]>;
    allowMethods: FormControl<string[]>;
    allowHeaders: FormControl<string[]>;
    exposedHeaders: FormControl<string[]>;
    maxAge: FormControl<number>;
  }>;
  email: FormGroup<{
    enabled: FormControl<boolean>;
    host: FormControl<string>;
    port: FormControl<number>;
    username: FormControl<string>;
    password: FormControl<string>;
    protocol: FormControl<string>;
    subject: FormControl<string>;
    from: FormControl<string>;
    brandedSenders: FormControl<BrandedSender[]>;
    properties: FormGroup<{
      auth: FormControl<boolean>;
      startTlsEnable: FormControl<boolean>;
      sslTrust: FormControl<string>;
    }>;
  }>;
}

@Component({
  selector: 'portal-settings',
  templateUrl: './portal-settings.component.html',
  styleUrls: ['./portal-settings.component.scss'],
  standalone: false,
})
export class PortalSettingsComponent implements OnInit {
  settings: PortalSettings;
  portalForm: FormGroup<PortalForm>;
  private unsubscribe$: Subject<boolean> = new Subject<boolean>();
  private hasEnvironmentSettingsUpdatePermission = false;
  public formInitialValues: unknown;
  public defaultHttpHeaders = CorsUtil.defaultHttpHeaders.map(e => e);
  public httpMethods = CorsUtil.httpMethods;
  public isLoadingData = true;
  private destroyRef = inject(DestroyRef);
  primaryOwnerModeList = [
    {
      id: 'HYBRID',
      label: 'HYBRID: an API primary owner can be either a user or a group (Default)',
    },
    {
      id: 'USER',
      label: 'USER: an API primary owner can only be a user',
    },
    {
      id: `GROUP`,
      label: 'GROUP: an API primary owner can only be a group',
    },
  ];
  apiProductPrimaryOwnerModeList = [
    {
      id: 'HYBRID',
      label: 'HYBRID: an API Product primary owner can be either a user or a group (Default)',
    },
    {
      id: 'USER',
      label: 'USER: an API Product primary owner can only be a user',
    },
    {
      id: 'GROUP',
      label: 'GROUP: an API Product primary owner can only be a group',
    },
  ];
  hasEnterpriseLicense$: Observable<boolean> = of(false);
  portalUrl: string = undefined;
  environmentRootRouterLink: string;
  isPortalNextEnabled: boolean = false;

  constructor(
    private readonly portalSettingsService: PortalSettingsService,
    private readonly snackBarService: SnackBarService,
    private readonly permissionService: GioPermissionService,
    private readonly licenseService: GioLicenseService,
    private readonly matDialog: MatDialog,
    @Inject(Constants) public readonly constants: Constants,
  ) {}

  public ngOnInit() {
    this.isLoadingData = true;
    this.hasEnterpriseLicense$ = this.licenseService.getLicense$().pipe(map(license => license.tier !== 'oss'));
    this.environmentRootRouterLink = '/' + this.constants.org.currentEnv.id;

    combineLatest([this.portalSettingsService.get()])
      .pipe(
        tap(([portalSettings]) => {
          this.settings = portalSettings;
          this.initialPortalForm();
          this.isPortalNextEnabled = portalSettings?.portalNext?.access?.enabled;
          this.portalUrl = isEmpty(portalSettings.portal.url)
            ? undefined
            : this.constants.env.baseURL.replace('{:envId}', this.constants.org.currentEnv.id) +
              '/portal/redirect' +
              (this.isPortalNextEnabled && (!this.constants.defaultPortal || this.constants.defaultPortal === 'classic')
                ? '?version=next'
                : '');
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => {
        this.isLoadingData = false;
      });
  }

  ngOnDestroy() {
    this.unsubscribe$.next(true);
    this.unsubscribe$.unsubscribe();
  }

  initialPortalForm() {
    this.hasEnvironmentSettingsUpdatePermission = this.permissionService.hasAnyMatching(['environment-settings-u']);
    const isPortalNextEnabled = !!this.settings.portalNext?.access?.enabled;
    const isPortalNextApplicationMembershipEnabled = !!this.settings.portalNext?.applications?.membership?.enabled;

    this.portalForm = new FormGroup<PortalForm>({
      company: new FormGroup({
        name: new FormControl({
          value: this.settings.company.name,
          disabled: this.isReadonly('company.name'),
        }),
      }),
      security: new FormGroup({
        keyless: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.keyless.enabled,
            disabled: this.isReadonly('plan.security.keyless.enabled'),
          }),
        }),
        apikey: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.apikey.enabled,
            disabled: this.isReadonly('plan.security.apikey.enabled'),
          }),
        }),
        customApiKey: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.customApiKey.enabled,
            disabled: this.isReadonly('plan.security.apikey.allowCustom.enabled') || !this.settings.plan.security.apikey.enabled,
          }),
        }),
        customApiKeyReuse: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.customApiKeyReuse.enabled,
            disabled:
              this.isReadonly('plan.security.apikey.allowCustomReuse.enabled') ||
              !this.settings.plan.security.apikey.enabled ||
              !this.settings.plan.security.customApiKey.enabled,
          }),
        }),
        sharedApiKey: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.sharedApiKey.enabled,
            disabled: this.isReadonly('plan.security.apikey.sharedApiKey.enabled') || !this.settings.plan.security.apikey.enabled,
          }),
        }),
        oauth2: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.oauth2.enabled,
            disabled: this.isReadonly('plan.security.oauth2.enabled'),
          }),
        }),
        jwt: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.jwt.enabled,
            disabled: this.isReadonly('plan.security.jwt.enabled'),
          }),
        }),
        push: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.push.enabled,
            disabled: this.isReadonly('plan.security.push.enabled'),
          }),
        }),
        mtls: new FormGroup({
          enabled: new FormControl({
            value: this.settings.plan.security.mtls.enabled,
            disabled: this.isReadonly('plan.security.mtls.enabled'),
          }),
        }),
      }),
      api: new FormGroup({
        labelsDictionary: new FormControl({
          value: this.settings.api.labelsDictionary,
          disabled: this.isReadonly('api.labelsDictionary'),
        }),
        primaryOwnerMode: new FormControl({
          value: this.settings.api.primaryOwnerMode,
          disabled: this.isReadonly('api.primaryOwnerMode'),
        }),
      }),
      apiProduct: new FormGroup({
        primaryOwnerMode: new FormControl({
          value: this.settings.apiProduct?.primaryOwnerMode ?? 'HYBRID',
          disabled: this.isReadonly('apiProduct.primaryOwnerMode'),
        }),
      }),
      dashboards: new FormGroup({
        apiStatus: new FormGroup({
          enabled: new FormControl({
            value: this.settings.dashboards.apiStatus.enabled,
            disabled: this.isReadonly('console.dashboards.apiStatus.enabled'),
          }),
        }),
      }),
      kafkaPortRouting: new FormGroup({
        enabled: new FormControl({
          value: this.settings.kafkaPortRouting?.enabled ?? false,
          disabled: this.isReadonly('console.kafka.portRouting.enabled'),
        }),
      }),
      portal: new FormGroup({
        apikeyHeader: new FormControl({
          value: this.settings.portal.apikeyHeader,
          disabled: this.isReadonly('portal.apikey.header'),
        }),
        url: new FormControl({
          value: this.settings.portal.url,
          disabled: this.isReadonly('portal.url'),
        }),
        homepageTitle: new FormControl({
          value: this.settings.portal.homepageTitle,
          disabled: this.isReadonly('portal.homepageTitle'),
        }),
        homepageTitleToggle: new FormControl(this.settings.portal.homepageTitle),
        apis: new FormGroup({
          tilesMode: new FormGroup({
            enabled: new FormControl({
              value: this.settings.portal.apis.tilesMode.enabled,
              disabled: this.isReadonly('portal.apis.tilesMode.enabled'),
            }),
          }),
          documentationOnlyMode: new FormGroup({
            enabled: new FormControl({
              value: this.settings.portal.apis.documentationOnlyMode.enabled,
              disabled: this.isReadonly('portal.apis.documentationOnlyMode.enabled'),
            }),
          }),
        }),
        support: new FormGroup({
          enabled: new FormControl({
            value: this.settings.portal.support.enabled,
            disabled: this.isReadonly('portal.support.enabled'),
          }),
        }),
        rating: new FormGroup({
          enabled: new FormControl({
            value: this.settings.portal.rating.enabled,
            disabled: this.isReadonly('portal.rating.enabled'),
          }),
          comment: new FormGroup({
            mandatory: new FormControl({
              value: this.settings.portal.rating.comment.mandatory,
              disabled: this.isReadonly('portal.rating.comment.mandatory'),
            }),
          }),
        }),
        userCreation: new FormGroup({
          enabled: new FormControl({
            value: this.settings.portal.userCreation.enabled,
            disabled: this.isReadonly('portal.userCreation.enabled'),
          }),
          automaticValidation: new FormGroup({
            enabled: new FormControl({
              value: this.settings.portal.userCreation.automaticValidation.enabled,
              disabled: this.isReadonly('portal.userCreation.automaticValidation.enabled') || !this.settings.portal.userCreation.enabled,
            }),
          }),
        }),
        analytics: new FormGroup({
          enabled: new FormControl({
            value: this.settings.portal.analytics.enabled,
            disabled: this.isReadonly('portal.analytics.enabled'),
          }),
          trackingId: new FormControl({
            value: this.settings.portal.analytics.trackingId,
            disabled: this.isReadonly('portal.analytics.trackingId'),
          }),
        }),
        uploadMedia: new FormGroup({
          enabled: new FormControl({
            value: this.settings.portal.uploadMedia.enabled,
            disabled: this.isReadonly('portal.uploadMedia.enabled'),
          }),
          maxSizeInOctet: new FormControl({
            value: this.settings.portal.uploadMedia.maxSizeInOctet,
            disabled: this.isReadonly('portal.uploadMedia.maxSizeInOctet'),
          }),
        }),
      }),
      portalNext: new FormGroup({
        access: new FormGroup({
          enabled: new FormControl({
            value: !!this.settings.portalNext?.access?.enabled,
            disabled: this.isReadonly('portal.next.access.enabled'),
          }),
        }),
        mtls: new FormGroup({
          enabled: new FormControl({
            value: !!this.settings.portalNext?.mtls?.enabled,
            disabled: this.isReadonly('portal.next.mtls.enabled') || !isPortalNextEnabled,
          }),
        }),
        analytics: new FormGroup({
          enabled: new FormControl({
            value: !!this.settings.portalNext?.analytics?.enabled,
            disabled: this.isReadonly('portal.next.analytics.enabled') || !isPortalNextEnabled,
          }),
        }),
        applications: new FormGroup({
          membership: new FormGroup({
            enabled: new FormControl({
              value: !!this.settings.portalNext?.applications?.membership?.enabled,
              disabled: this.isReadonly('portal.next.applications.membership.enabled') || !isPortalNextEnabled,
            }),
            transferOwnership: new FormGroup({
              enabled: new FormControl({
                value: !!this.settings.portalNext?.applications?.membership?.transferOwnership?.enabled,
                disabled:
                  this.isReadonly('portal.next.applications.membership.transferOwnership.enabled') ||
                  !isPortalNextEnabled ||
                  !isPortalNextApplicationMembershipEnabled,
              }),
            }),
            invitations: new FormGroup({
              enabled: new FormControl({
                value: !!this.settings.portalNext?.applications?.membership?.invitations?.enabled,
                disabled:
                  this.isReadonly('portal.next.applications.membership.invitations.enabled') ||
                  !isPortalNextEnabled ||
                  !isPortalNextApplicationMembershipEnabled,
              }),
            }),
          }),
        }),
        catalog: new FormGroup({
          fuzzySearch: new FormGroup({
            enabled: new FormControl({
              value: !!this.settings.portalNext?.catalog?.fuzzySearch?.enabled,
              disabled: this.isReadonly('portal.next.catalog.fuzzySearch.enabled'),
            }),
          }),
        }),
      }),
      scheduler: new FormGroup({
        tasks: new FormControl({
          value: this.settings.scheduler.tasks,
          disabled: this.isReadonly('portal.scheduler.tasks'),
        }),
        notifications: new FormControl({
          value: this.settings.scheduler.notifications,
          disabled: this.isReadonly('portal.scheduler.notifications'),
        }),
      }),
      documentation: new FormGroup({
        url: new FormControl({
          value: this.settings.documentation.url,
          disabled: this.isReadonly('documentation.url'),
        }),
        pageNotFoundMessage: new FormControl({
          value: this.settings.documentation.pageNotFoundMessage,
          disabled: this.isReadonly('documentation.pageNotFoundMessage'),
        }),
      }),
      openAPIDocViewer: new FormGroup({
        openAPIDocType: new FormGroup({
          swagger: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.swagger.enabled,
              disabled: this.isReadonly('open.api.doc.type.swagger.enabled'),
            }),
          }),
          redoc: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.redoc.enabled,
              disabled: this.isReadonly('open.api.doc.type.redoc.enabled'),
            }),
          }),
          gravitee: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.gravitee?.enabled ?? true,
              disabled: this.isReadonly('open.api.doc.type.gravitee.enabled'),
            }),
          }),
          scalar: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.scalar?.enabled ?? true,
              disabled: this.isReadonly('open.api.doc.type.scalar.enabled'),
            }),
          }),
          rapidoc: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.rapidoc?.enabled ?? true,
              disabled: this.isReadonly('open.api.doc.type.rapidoc.enabled'),
            }),
          }),
          stoplight: new FormGroup({
            enabled: new FormControl({
              value: this.settings.openAPIDocViewer.openAPIDocType.stoplight?.enabled ?? true,
              disabled: this.isReadonly('open.api.doc.type.stoplight.enabled'),
            }),
          }),
          defaultType: new FormControl({
            value: this.settings.openAPIDocViewer.openAPIDocType.defaultType,
            disabled: this.isReadonly('open.api.doc.type.default'),
          }),
        }),
      }),
      cors: new FormGroup({
        allowOrigin: new FormControl({
          value: this.settings.cors.allowOrigin,
          disabled: this.isReadonly('http.api.portal.cors.allow-origin'),
        }),
        allowMethods: new FormControl({
          value: this.settings.cors.allowMethods,
          disabled: this.isReadonly('http.api.portal.cors.allow-methods'),
        }),
        allowHeaders: new FormControl({
          value: this.settings.cors.allowHeaders,
          disabled: this.isReadonly('http.api.portal.cors.allow-headers'),
        }),
        exposedHeaders: new FormControl({
          value: this.settings.cors.exposedHeaders,
          disabled: this.isReadonly('http.api.portal.cors.exposed-headers'),
        }),
        maxAge: new FormControl({
          value: this.settings.cors.maxAge,
          disabled: this.isReadonly('http.api.portal.cors.maxAge'),
        }),
      }),
      email: new FormGroup({
        enabled: new FormControl({
          value: this.settings.email.enabled,
          disabled: this.isReadonly('email.enabled'),
        }),
        host: new FormControl({
          value: this.settings.email.host,
          disabled: this.isReadonly('email.host'),
        }),
        port: new FormControl({
          value: this.settings.email.port,
          disabled: this.isReadonly('email.port'),
        }),
        username: new FormControl({
          value: this.settings.email.username,
          disabled: this.isReadonly('email.username'),
        }),
        password: new FormControl({
          value: this.settings.email.password,
          disabled: this.isReadonly('email.password') || !this.settings.email.enabled,
        }),
        protocol: new FormControl({
          value: this.settings.email.protocol,
          disabled: this.isReadonly('email.protocol') || !this.settings.email.enabled,
        }),
        subject: new FormControl({
          value: unwrapQuotedSender(this.settings.email.subject),
          disabled: this.isReadonly('email.subject') || !this.settings.email.enabled,
        }),
        from: new FormControl({
          value: unwrapQuotedSender(this.settings.email.from),
          disabled: this.isReadonly('email.from') || !this.settings.email.enabled,
        }),
        brandedSenders: new FormControl({
          value: (this.settings.email.brandedSenders ?? []).map(sender => ({
            ...sender,
            from: unwrapQuotedSender(sender.from),
            subject: unwrapQuotedSender(sender.subject),
          })),
          disabled: this.isReadonly('email.branded_senders') || !this.settings.email.enabled,
        }),
        properties: new FormGroup({
          auth: new FormControl({
            value: this.settings.email.properties.auth,
            disabled: this.isReadonly('email.properties.auth') || !this.settings.email.enabled,
          }),
          startTlsEnable: new FormControl({
            value: this.settings.email.properties.startTlsEnable,
            disabled: this.isReadonly('email.properties.starttls.enable') || !this.settings.email.enabled,
          }),
          sslTrust: new FormControl({
            value: this.settings.email.properties.sslTrust,
            disabled: this.isReadonly('email.properties.ssl.trust') || !this.settings.email.enabled,
          }),
        }),
      }),
    });

    if (!this.hasEnvironmentSettingsUpdatePermission) {
      this.portalForm.disable();
    }

    this.formInitialValues = this.portalForm.getRawValue();

    this.portalForm
      .get('security.apikey.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(selectedValue => {
        if (!selectedValue) {
          this.portalForm.get('security.customApiKey.enabled').setValue(false);
          this.portalForm.get('security.sharedApiKey.enabled').setValue(false);
          this.portalForm.get('security.customApiKeyReuse.enabled').setValue(false);
        }
        if (selectedValue) {
          this.portalForm.get('security.customApiKey.enabled').enable();
          this.portalForm.get('security.sharedApiKey.enabled').enable();
        }
      });

    // Reusing a custom API Key only makes sense when custom API Keys are allowed
    this.portalForm
      .get('security.customApiKey.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(selectedValue => {
        if (!selectedValue) {
          this.portalForm.get('security.customApiKeyReuse.enabled').setValue(false);
          this.portalForm.get('security.customApiKeyReuse.enabled').disable();
        } else if (!this.isReadonly('plan.security.apikey.allowCustomReuse.enabled')) {
          this.portalForm.get('security.customApiKeyReuse.enabled').enable();
        }
      });

    this.portalForm
      .get('portal.homepageTitleToggle')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(selectedValue => {
        if (!selectedValue) {
          this.portalForm.get('portal.homepageTitle').setValue(null);
        }
      });

    this.portalForm
      .get('portal.userCreation.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(selectedValue => {
        if (!selectedValue) {
          this.portalForm.get('portal.userCreation.automaticValidation.enabled').disable();
        }
        if (selectedValue) {
          this.portalForm.get('portal.userCreation.automaticValidation.enabled').enable();
        }
      });

    this.portalForm
      .get('portalNext.access.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.updatePortalNextDependentControls();
      });

    this.portalForm
      .get('portalNext.applications.membership.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.updatePortalNextDependentControls();
      });

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.swagger.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.redoc.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.gravitee.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.scalar.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.rapidoc.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.portalForm
      .get('openAPIDocViewer.openAPIDocType.stoplight.enabled')
      .valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.syncOpenApiViewerControls());

    this.syncOpenApiViewerControls();
  }

  private syncOpenApiViewerControls(): void {
    const swagger = this.portalForm.get('openAPIDocViewer.openAPIDocType.swagger.enabled');
    const redoc = this.portalForm.get('openAPIDocViewer.openAPIDocType.redoc.enabled');
    const gravitee = this.portalForm.get('openAPIDocViewer.openAPIDocType.gravitee.enabled');
    const scalar = this.portalForm.get('openAPIDocViewer.openAPIDocType.scalar.enabled');
    const rapidoc = this.portalForm.get('openAPIDocViewer.openAPIDocType.rapidoc.enabled');
    const stoplight = this.portalForm.get('openAPIDocViewer.openAPIDocType.stoplight.enabled');
    const defaultType = this.portalForm.get('openAPIDocViewer.openAPIDocType.defaultType');

    const viewers: Array<{
      control: typeof swagger;
      value: 'Swagger' | 'Redoc' | 'Gravitee' | 'Scalar' | 'RapiDoc' | 'Stoplight';
      readonlyKey: string;
    }> = [
      { control: swagger, value: 'Swagger', readonlyKey: 'open.api.doc.type.swagger.enabled' },
      { control: redoc, value: 'Redoc', readonlyKey: 'open.api.doc.type.redoc.enabled' },
      { control: gravitee, value: 'Gravitee', readonlyKey: 'open.api.doc.type.gravitee.enabled' },
      { control: scalar, value: 'Scalar', readonlyKey: 'open.api.doc.type.scalar.enabled' },
      { control: rapidoc, value: 'RapiDoc', readonlyKey: 'open.api.doc.type.rapidoc.enabled' },
      { control: stoplight, value: 'Stoplight', readonlyKey: 'open.api.doc.type.stoplight.enabled' },
    ];

    const enabledViewers = viewers.filter(viewer => viewer.control.value);
    viewers.forEach(viewer => {
      if (this.isReadonly(viewer.readonlyKey)) {
        return;
      }
      if (enabledViewers.length === 1 && viewer.control.value) {
        viewer.control.disable({ emitEvent: false });
      } else {
        viewer.control.enable({ emitEvent: false });
      }
    });

    if (!enabledViewers.some(viewer => viewer.value === defaultType.value) && enabledViewers.length > 0) {
      defaultType.setValue(enabledViewers[0].value, { emitEvent: false });
    }
  }

  onSubmit() {
    delete this.portalForm.value.portal.homepageTitleToggle;
    const portalNextFormValue = this.portalForm.controls.portalNext.getRawValue();

    const updatedSettingsPayload = {
      ...this.settings,
      company: {
        ...this.settings.company,
        ...this.portalForm.get('company').value,
      },
      plan: {
        security: {
          ...this.settings.plan.security,
          ...this.portalForm.get('security').value,
        },
      },
      api: {
        ...this.settings.api,
        ...this.portalForm.get('api').value,
      },
      apiProduct: {
        ...this.settings.apiProduct,
        ...this.portalForm.get('apiProduct').value,
      },
      dashboards: {
        ...this.settings.dashboards,
        ...this.portalForm.get('dashboards').value,
      },
      kafkaPortRouting: {
        ...this.settings.kafkaPortRouting,
        ...this.portalForm.get('kafkaPortRouting').value,
      },
      portal: {
        ...this.settings.portal,
        ...this.portalForm.get('portal').value,
        apis: {
          ...this.settings.portal.apis,
          ...this.portalForm.get('portal.apis').value,
        },
      },
      scheduler: {
        ...this.settings.scheduler,
        ...this.portalForm.get('scheduler').value,
      },
      documentation: {
        ...this.settings.documentation,
        ...this.portalForm.get('documentation').value,
      },
      openAPIDocViewer: {
        ...this.settings.openAPIDocViewer,
        ...this.portalForm.get('openAPIDocViewer').value,
        openAPIDocType: {
          ...this.settings.openAPIDocViewer.openAPIDocType,
          ...this.portalForm.get('openAPIDocViewer.openAPIDocType').value,
        },
      },
      cors: {
        ...this.settings.cors,
        ...this.portalForm.get('cors').value,
      },
      email: {
        ...this.settings.email,
        ...this.portalForm.get('email').getRawValue(),
        from: unwrapQuotedSender(this.portalForm.get('email.from').getRawValue() ?? this.settings.email.from),
        subject: unwrapQuotedSender(this.portalForm.get('email.subject').getRawValue() ?? this.settings.email.subject),
        brandedSenders: (
          this.portalForm.get('email.brandedSenders').getRawValue() ??
          this.settings.email.brandedSenders ??
          []
        ).map((sender: BrandedSender) => ({
          ...sender,
          from: unwrapQuotedSender(sender.from),
          subject: unwrapQuotedSender(sender.subject),
        })),
        properties: {
          ...this.settings.email.properties,
          ...this.portalForm.get('email.properties').getRawValue(),
        },
      },
      portalNext: {
        ...this.settings.portalNext,
        ...portalNextFormValue,
        access: {
          ...this.settings.portalNext?.access,
          ...portalNextFormValue.access,
        },
        mtls: portalNextFormValue.mtls,
        analytics: portalNextFormValue.analytics,
        applications: {
          ...this.settings.portalNext?.applications,
          ...portalNextFormValue.applications,
          membership: {
            ...this.settings.portalNext?.applications?.membership,
            ...portalNextFormValue.applications.membership,
            enabled: portalNextFormValue.applications.membership.enabled,
            transferOwnership: portalNextFormValue.applications.membership.transferOwnership,
            invitations: portalNextFormValue.applications.membership.invitations,
          },
        },
        catalog: {
          ...this.settings.portalNext?.catalog,
          ...this.portalForm.controls.portalNext.controls.catalog.value,
        },
      },
    };

    this.portalSettingsService
      .save(updatedSettingsPayload)
      .pipe(
        tap(() => this.snackBarService.success('Settings successfully updated!')),
        catchError(({ error }) => {
          this.snackBarService.error(error?.message ?? 'An error occurred while saving the settings.');
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.ngOnInit());
  }

  isReadonly(property: string): boolean {
    return PortalSettingsService.isReadonly(this.settings, property);
  }

  // Reset is only offered when there is an Environment-level override to drop (not inherited), the field is editable
  // (not system-locked, email enabled) and the user may update settings — mirroring the branded-senders control's own
  // enablement. Deleting all cards and saving would persist an empty override; this is the explicit "fall back to Org".
  // The inherited check is strict (=== false): an absent flag means "unknown", so the reset action is hidden rather
  // than offered against an endpoint that may not resolve.
  get canResetBrandedSenders(): boolean {
    const email = this.settings?.email;
    // Strict === false: an absent flag means "unknown", so the reset action is hidden rather than offered.
    const hasEnvironmentOverride = email?.brandedSendersInherited === false;
    const isEditable = !!email?.enabled && !this.isReadonly('email.branded_senders');
    return this.hasEnvironmentSettingsUpdatePermission && isEditable && hasEnvironmentOverride;
  }

  resetBrandedSenders(): void {
    // Reset re-fetches and rebuilds the whole form (via ngOnInit), so confirm first when there are unsaved edits
    // elsewhere on the page that would otherwise be discarded silently.
    if (!this.portalForm.dirty) {
      this.performBrandedSendersReset();
      return;
    }
    this.confirmDiscardUnsavedChanges()
      .pipe(
        filter(confirmed => confirmed),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.performBrandedSendersReset());
  }

  private confirmDiscardUnsavedChanges(): Observable<boolean> {
    return this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
        width: '500px',
        data: {
          title: 'Reset branded senders',
          content:
            'You have unsaved changes on this page that will be discarded. Do you want to reset the branded senders to the organization configuration?',
          confirmButton: 'Reset',
        },
        role: 'alertdialog',
        id: 'resetBrandedSendersConfirmDialog',
      })
      .afterClosed()
      .pipe(map(confirmed => confirmed === true));
  }

  private performBrandedSendersReset(): void {
    this.portalSettingsService
      .resetBrandedSenders()
      .pipe(
        tap(() => this.snackBarService.success('Branded senders reset to the organization configuration.')),
        catchError(({ error }) => {
          this.snackBarService.error(error?.message ?? 'An error occurred while resetting the branded senders.');
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.ngOnInit());
  }

  get isPortalNextAccessEnabled(): boolean {
    return !!this.portalForm?.controls.portalNext.controls.access.controls.enabled.value;
  }

  private updatePortalNextDependentControls(): void {
    const portalNextControls = this.portalForm.controls.portalNext.controls;
    const applicationMembershipControls = portalNextControls.applications.controls.membership.controls;
    const isPortalNextEnabled = portalNextControls.access.controls.enabled.value;
    const isApplicationMembershipEnabled = applicationMembershipControls.enabled.value;

    this.updatePortalNextControlDisabledState(portalNextControls.mtls.controls.enabled, 'portal.next.mtls.enabled', !isPortalNextEnabled);
    this.updatePortalNextControlDisabledState(
      portalNextControls.analytics.controls.enabled,
      'portal.next.analytics.enabled',
      !isPortalNextEnabled,
    );
    this.updatePortalNextControlDisabledState(
      applicationMembershipControls.enabled,
      'portal.next.applications.membership.enabled',
      !isPortalNextEnabled,
    );
    this.updatePortalNextControlDisabledState(
      applicationMembershipControls.transferOwnership.controls.enabled,
      'portal.next.applications.membership.transferOwnership.enabled',
      !isPortalNextEnabled || !isApplicationMembershipEnabled,
    );
    this.updatePortalNextControlDisabledState(
      applicationMembershipControls.invitations.controls.enabled,
      'portal.next.applications.membership.invitations.enabled',
      !isPortalNextEnabled || !isApplicationMembershipEnabled,
    );
  }

  private updatePortalNextControlDisabledState(control: FormControl<boolean>, readonlyProperty: string, shouldDisable: boolean): void {
    if (!this.hasEnvironmentSettingsUpdatePermission || this.isReadonly(readonlyProperty) || shouldDisable) {
      control.disable({ emitEvent: false });
      return;
    }

    control.enable({ emitEvent: false });
  }
}
