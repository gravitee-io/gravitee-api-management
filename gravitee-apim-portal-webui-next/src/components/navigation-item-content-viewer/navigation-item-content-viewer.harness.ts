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
import { ComponentHarness } from '@angular/cdk/testing';

import { GraviteeMarkdownViewerHarness } from '@gravitee/gravitee-markdown';

import { DivHarness } from '../../testing/div.harness';
import { PageAsyncApiHarness } from '../page/page-async-api/page-async-api.harness';
import { PageSwaggerHarness } from '../page/page-swagger/page-swagger.harness';
import { RapidocContentViewerHarness } from '../rapidoc-content-viewer/rapidoc-content-viewer.harness';
import { RedocContentViewerHarness } from '../redoc-content-viewer/redoc-content-viewer.harness';
import { ScalarContentViewerHarness } from '../scalar-content-viewer/scalar-content-viewer.harness';
import { StoplightContentViewerHarness } from '../stoplight-content-viewer/stoplight-content-viewer.harness';

export class NavigationItemContentViewerHarness extends ComponentHarness {
  public static hostSelector = 'app-navigation-item-content-viewer';

  private locateGMDViewer = this.locatorForOptional(GraviteeMarkdownViewerHarness);
  private locateAsyncApiViewer = this.locatorForOptional(PageAsyncApiHarness);
  private locateRedocViewer = this.locatorForOptional(RedocContentViewerHarness);
  private locateScalarViewer = this.locatorForOptional(ScalarContentViewerHarness);
  private locateRapidocViewer = this.locatorForOptional(RapidocContentViewerHarness);
  private locateStoplightViewer = this.locatorForOptional(StoplightContentViewerHarness);
  private readonly locateSwaggerViewer = this.locatorForOptional(PageSwaggerHarness);
  private locateEmptyState = this.locatorForOptional(DivHarness.with({ selector: '.empty-state' }));

  public async isShowingMarkdownContent(): Promise<boolean> {
    const gmdViewer = await this.locateGMDViewer();
    return gmdViewer !== null;
  }

  public async getGMDViewer(): Promise<GraviteeMarkdownViewerHarness | null> {
    return this.locateGMDViewer();
  }

  public async getAsyncApiViewer(): Promise<PageAsyncApiHarness | null> {
    return this.locateAsyncApiViewer();
  }

  public async isShowingRedocContent(): Promise<boolean> {
    const redocViewer = await this.locateRedocViewer();
    return redocViewer !== null;
  }

  public async getRedocViewer(): Promise<RedocContentViewerHarness | null> {
    return this.locateRedocViewer();
  }

  public async isShowingScalarContent(): Promise<boolean> {
    return (await this.locateScalarViewer()) !== null;
  }

  public async isShowingRapidocContent(): Promise<boolean> {
    return (await this.locateRapidocViewer()) !== null;
  }

  public async isShowingStoplightContent(): Promise<boolean> {
    return (await this.locateStoplightViewer()) !== null;
  }

  public async getSwaggerViewer(): Promise<PageSwaggerHarness | null> {
    return this.locateSwaggerViewer();
  }

  public async isShowingSwaggerContent(): Promise<boolean> {
    return (await this.locateSwaggerViewer()) !== null;
  }

  public async getEmptyState(): Promise<DivHarness | null> {
    return await this.locateEmptyState();
  }

  public async isShowingEmptyState(): Promise<boolean> {
    const emptyState = await this.getEmptyState();
    return emptyState !== null;
  }
}
