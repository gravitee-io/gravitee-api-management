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
import { GraviteeMarkdownEditorModule, GraviteeMarkdownViewerModule } from '@gravitee/gravitee-markdown';

import { Component, computed, DestroyRef, effect, HostListener, inject, input, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatTabsModule } from '@angular/material/tabs';
import { GioBannerModule, GioLoaderModule } from '@gravitee/ui-particles-angular';
import { EMPTY } from 'rxjs';
import { catchError, startWith, tap } from 'rxjs/operators';

import { catalogConfigFromSettings, CatalogPageConfig } from './catalog-page-config.constants';
import { DEFAULT_CATALOG_CARD_TEMPLATE } from './default-catalog-card-template';
import { DEFAULT_CATALOG_PAGE_CONTENT, resolveCatalogPageContentForEditor } from './default-catalog-page-content';

import { PortalSettings } from '../../entities/portal/portalSettings';
import { PortalSettingsService } from '../../services-ngx/portal-settings.service';
import { SnackBarService } from '../../services-ngx/snack-bar.service';
import { GioPermissionService } from '../../shared/components/gio-permission/gio-permission.service';
import { HasUnsavedChanges } from '../../shared/guards/has-unsaved-changes.guard';
import { normalizeContent } from '../../shared/utils/content.util';

@Component({
  selector: 'portal-catalog-card-template-editor',
  imports: [
    GioBannerModule,
    GioLoaderModule,
    GraviteeMarkdownEditorModule,
    GraviteeMarkdownViewerModule,
    MatButtonModule,
    MatTabsModule,
    ReactiveFormsModule,
  ],
  templateUrl: './catalog-card-template-editor.component.html',
  styleUrl: './catalog-card-template-editor.component.scss',
})
export class CatalogCardTemplateEditorComponent implements HasUnsavedChanges {
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissionService = inject(GioPermissionService);
  private readonly portalSettingsService = inject(PortalSettingsService);
  private readonly snackBarService = inject(SnackBarService);
  private readonly canUpdate = this.permissionService.hasAnyMatching(['environment-settings-u']);

  /** Mirrors Navigation page Preview toggle. */
  readonly showPreview = input(true);

  /** Safe example string for the hint (avoids breaking the template with raw quotes). */
  readonly sidebarGridExample = '<gmd-grid columnTemplate="220px 1fr">';

  private readonly currentSettings = signal<PortalSettings | null>(null);
  private readonly initialConfig = signal<CatalogPageConfig | null>(null);
  readonly editorReady = signal(false);

  readonly pageContentControl = new FormControl({ value: '', disabled: true }, { nonNullable: true });
  private readonly pageContentValue = toSignal(this.pageContentControl.valueChanges.pipe(startWith(this.pageContentControl.value)));

  readonly previewContent = computed(() => this.pageContentValue()?.trim() || DEFAULT_CATALOG_PAGE_CONTENT);

  readonly settingsResource = rxResource({
    stream: () => this.portalSettingsService.get(),
  });

  constructor() {
    effect(() => {
      if (this.settingsResource.hasValue()) {
        this.currentSettings.set(this.settingsResource.value());
      }
    });

    effect(() => {
      const settings = this.currentSettings();
      if (!settings || this.editorReady()) {
        return;
      }
      const config = catalogConfigFromSettings(settings.portalNext?.catalog);
      config.cardTemplate = settings.portalNext?.catalog?.cardTemplate?.trim() || DEFAULT_CATALOG_CARD_TEMPLATE;
      config.pageContent = resolveCatalogPageContentForEditor(settings.portalNext?.catalog);
      this.initialConfig.set(config);
      this.pageContentControl.reset(config.pageContent, { emitEvent: true });
      if (this.canUpdate) {
        this.pageContentControl.enable({ emitEvent: false });
      } else {
        this.pageContentControl.disable({ emitEvent: false });
      }
      this.editorReady.set(true);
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
    if (!this.editorReady() || !this.initialConfig()) {
      return false;
    }
    const current = normalizeContent(this.pageContentValue() ?? '');
    const initial = normalizeContent(this.initialConfig()!.pageContent);
    return current !== initial;
  }

  retry(): void {
    this.editorReady.set(false);
    this.settingsResource.reload();
  }

  reset(): void {
    const initial = this.initialConfig();
    if (!initial) {
      return;
    }
    this.pageContentControl.reset(initial.pageContent, { emitEvent: true });
    this.pageContentControl.markAsPristine();
  }

  save(): void {
    const settings = this.currentSettings();
    if (!settings || !this.hasUnsavedChanges()) {
      return;
    }

    const pageContent = normalizeContent(this.pageContentValue() ?? '') || DEFAULT_CATALOG_PAGE_CONTENT;
    const payload = this.toSettingsPayload(settings, pageContent);
    this.portalSettingsService
      .save(payload)
      .pipe(
        tap(savedSettings => {
          const next = savedSettings ?? payload;
          this.currentSettings.set(next);
          const savedConfig = catalogConfigFromSettings(next.portalNext?.catalog);
          savedConfig.pageContent = next.portalNext?.catalog?.pageContent?.trim() || pageContent;
          savedConfig.cardTemplate = next.portalNext?.catalog?.cardTemplate?.trim() || DEFAULT_CATALOG_CARD_TEMPLATE;
          this.initialConfig.set(savedConfig);
          this.pageContentControl.reset(savedConfig.pageContent, { emitEvent: true });
          this.pageContentControl.markAsPristine();
          this.snackBarService.success('Catalog page configuration saved.');
        }),
        catchError(({ error }) => {
          this.snackBarService.error(error?.message ?? 'Unable to save catalog page configuration.');
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }

  private toSettingsPayload(settings: PortalSettings, pageContent: string): PortalSettings {
    return {
      ...settings,
      email: settings.email
        ? {
            ...settings.email,
            from: unwrapQuotedSender(settings.email.from),
            brandedSenders: settings.email.brandedSenders?.map(sender => ({
              ...sender,
              from: unwrapQuotedSender(sender.from),
            })),
          }
        : settings.email,
      portalNext: {
        ...settings.portalNext,
        access: settings.portalNext?.access ?? { enabled: false },
        catalog: {
          ...settings.portalNext?.catalog,
          pageContent,
        },
      },
    };
  }
}

function unwrapQuotedSender(value: string): string {
  const trimmed = value?.trim();
  if (trimmed && trimmed.length > 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
    const inner = trimmed.slice(1, -1).trim();
    if (inner && !inner.includes('"')) {
      return inner;
    }
  }
  return value;
}
