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
import { Component, computed, inject, input, output } from '@angular/core';

import { GraviteeMarkdownViewerModule } from '@gravitee/gravitee-markdown';

import { resolveOpenApiViewer } from '../../app/documentation/services/openapi-viewer.util';
import { InnerLinkDirective } from '../../directives/inner-link.directive';
import { Page } from '../../entities/page/page';
import { ViewerEnum } from '../../entities/page/page-configuration';
import { PortalPageContent } from '../../entities/portal-navigation/portal-page-content';
import { ConfigService } from '../../services/config.service';
import { PageAsyncApiComponent } from '../page/page-async-api/page-async-api.component';
import { PageGraviteeComponent } from '../page/page-gravitee/page-gravitee.component';
import { PageSwaggerComponent } from '../page/page-swagger/page-swagger.component';
import { RapidocContentViewerComponent } from '../rapidoc-content-viewer/rapidoc-content-viewer.component';
import { RedocContentViewerComponent } from '../redoc-content-viewer/redoc-content-viewer.component';
import { ScalarContentViewerComponent } from '../scalar-content-viewer/scalar-content-viewer.component';
import { StoplightContentViewerComponent } from '../stoplight-content-viewer/stoplight-content-viewer.component';

@Component({
  selector: 'app-navigation-item-content-viewer',
  imports: [
    GraviteeMarkdownViewerModule,
    InnerLinkDirective,
    PageAsyncApiComponent,
    PageGraviteeComponent,
    RapidocContentViewerComponent,
    RedocContentViewerComponent,
    ScalarContentViewerComponent,
    StoplightContentViewerComponent,
    PageSwaggerComponent,
  ],
  templateUrl: './navigation-item-content-viewer.component.html',
  styleUrl: './navigation-item-content-viewer.component.scss',
})
export class NavigationItemContentViewerComponent {
  pageContent = input.required<PortalPageContent | null>();
  selectedOperationId = input<string | undefined>();
  activeOperationChange = output<string>();
  protected readonly viewerEnum = ViewerEnum;

  private readonly configService = inject(ConfigService);

  readonly effectiveViewer = computed(() =>
    resolveOpenApiViewer(
      this.pageContent()?.configuration?.viewer,
      this.configService.configuration.openAPIDocViewer?.openAPIDocType?.defaultType,
    ),
  );

  private readonly backendResolvedServerUrls = computed(() => {
    const configuration = this.pageContent()?.configuration;
    return Boolean(configuration?.entrypoints_as_servers || configuration?.context_path_as_server_path);
  });

  private readonly pageConfiguration = computed(() => {
    const configuration = this.pageContent()?.configuration;
    if (!configuration || !this.backendResolvedServerUrls()) {
      return configuration;
    }

    const configurationWithoutTryItUrl = { ...configuration };
    delete configurationWithoutTryItUrl.try_it_url;
    return configurationWithoutTryItUrl;
  });

  tryItUrl = computed(() => this.pageConfiguration()?.try_it_url);

  swaggerPage = computed<Page | null>(() => {
    const pageContent = this.pageContent();
    if (pageContent?.type !== 'OPENAPI') {
      return null;
    }

    return {
      id: '',
      name: '',
      type: 'SWAGGER',
      order: 0,
      content: pageContent.content,
      configuration: this.pageConfiguration(),
    };
  });
}
