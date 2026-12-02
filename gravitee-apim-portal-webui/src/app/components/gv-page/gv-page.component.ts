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
import {
  Component,
  ComponentFactoryResolver,
  EventEmitter,
  Input,
  OnChanges,
  OnDestroy,
  Output,
  SimpleChanges,
  ViewChild,
  inject,
} from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ApiService, Page, PageConfiguration, PortalService } from '../../../../projects/portal-webclient-sdk/src/lib';
import { GvPageContentSlotDirective } from '../../directives/gv-page-content-slot.directive';
import { PageService } from '../../services/page.service';
import { ConfigurationService } from '../../services/configuration.service';

@Component({
  selector: 'app-gv-page',
  templateUrl: './gv-page.component.html',
  styleUrls: ['./gv-page.component.css'],
  imports: [GvPageContentSlotDirective],
})
export class GvPageComponent implements OnChanges, OnDestroy {
  private componentFactoryResolver = inject(ComponentFactoryResolver);
  private portalService = inject(PortalService);
  private apiService = inject(ApiService);
  private route = inject(ActivatedRoute);
  private pageService = inject(PageService);
  private configurationService = inject(ConfigurationService);

  @ViewChild(GvPageContentSlotDirective, { static: true }) appGvPageContentSlot: GvPageContentSlotDirective;

  @Output() loaded = new EventEmitter<boolean>();

  @Input() page: Page;

  @Input() withToc: boolean;

  @Input() fragment: string;

  @Input() pageBaseUrl: string;

  @Input() pages: Page[];

  @Input() apiId?: any;

  ngOnChanges(changes: SimpleChanges) {
    if (changes.page) {
      this._loadViewer();
    }
  }

  ngOnDestroy() {
    this.pageService.disposePage();
  }

  private async _loadViewer() {
    if (this.page) {
      let componentFactory;
      if (this.page.type.toUpperCase() === Page.TypeEnum.MARKDOWN) {
        const { GvPageMarkdownComponent } = await import('../gv-page-markdown/gv-page-markdown.component');
        componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageMarkdownComponent);
      } else if (this.page.type.toUpperCase() === Page.TypeEnum.SWAGGER) {
        // Prefer portal-level defaultType at runtime (portal-gamma behavior); page viewer is an authoring preference.
        const documentationViewer =
          this.configurationService.get('openAPIDocViewer.openAPIDocType.defaultType', '') ||
          (this.page.configuration ? this.page.configuration.viewer : '') ||
          'Swagger';
        if (documentationViewer.toUpperCase() === PageConfiguration.ViewerEnum.Gravitee.toUpperCase()) {
          // Gravitee Renderer is available in the next-gen portal; classic portal falls back to Redoc.
          const { GvPageRedocComponent } = await import('../gv-page-redoc/gv-page-redoc.component');
          componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageRedocComponent);
        } else if (documentationViewer.toUpperCase() === PageConfiguration.ViewerEnum.Redoc.toUpperCase()) {
          const { GvPageRedocComponent } = await import('../gv-page-redoc/gv-page-redoc.component');
          componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageRedocComponent);
        } else {
          // Swagger, Scalar, and RapiDoc: classic portal uses Swagger UI (Scalar/RapiDoc are next-portal embeds).
          const { GvPageSwaggerUIComponent } = await import('../gv-page-swaggerui/gv-page-swaggerui.component');
          componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageSwaggerUIComponent);
        }
      } else if (this.page.type.toUpperCase() === Page.TypeEnum.ASCIIDOC) {
        const { GvPageAsciiDocComponent } = await import('../gv-page-asciidoc/gv-page-asciidoc.component');
        componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageAsciiDocComponent);
      } else if (this.page.type.toUpperCase() === Page.TypeEnum.ASYNCAPI) {
        const { GvPageAsyncApiComponent } = await import('../gv-page-asyncapi/gv-page-asyncapi.component');
        componentFactory = this.componentFactoryResolver.resolveComponentFactory(GvPageAsyncApiComponent);
      }
      this.appGvPageContentSlot.viewContainerRef.clear();
      if (componentFactory) {
        this._loadPageWithContent(this.page).then(page => {
          this.pageService.disposePage();
          const viewerPage: any = this.appGvPageContentSlot.viewContainerRef.createComponent(componentFactory);
          this.pageService.set(page);
          viewerPage.instance.fragment = this.fragment;
          viewerPage.instance.withToc = this.withToc;
          viewerPage.instance.pageBaseUrl = this.pageBaseUrl;
          viewerPage.instance.pages = this.pages;
          this.loaded.emit(true);
        });
      }
    }
  }

  private _loadPageWithContent(page: Page): Promise<Page> {
    const apiId = this.getApiId();
    if (apiId) {
      return this.apiService.getPageByApiIdAndPageId({ apiId, pageId: page.id, include: ['content'] }).toPromise();
    } else {
      return this.portalService.getPageByPageId({ pageId: page.id, include: ['content'] }).toPromise();
    }
  }

  private getApiId() {
    return this.route.snapshot.params.apiId ?? this.apiId;
  }
}
