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
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { PageAsciidocHarness } from './page-asciidoc/page-asciidoc.harness';
import { PageAsyncApiHarness } from './page-async-api/page-async-api.harness';
import { PageMarkdownHarness } from './page-markdown/page-markdown.harness';
import { PageRedocHarness } from './page-redoc/page-redoc.harness';
import { PageSwaggerHarness } from './page-swagger/page-swagger.harness';
import { PageComponent } from './page.component';
import { ViewerEnum } from '../../entities/page/page-configuration';
import { fakePage } from '../../entities/page/page.fixtures';
import { ConfigService } from '../../services/config.service';
import { RedocService } from '../../services/redoc.service';
import { AppTestingModule, ConfigServiceStub } from '../../testing/app-testing.module';

describe('PageComponent', () => {
  let component: PageComponent;
  let fixture: ComponentFixture<PageComponent>;
  let harnessLoader: HarnessLoader;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PageComponent, AppTestingModule],
      providers: [
        {
          provide: RedocService,
          useValue: { init: (_content: string | undefined, _options: unknown, _el: unknown) => {} },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(PageComponent);
    harnessLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    component = fixture.componentInstance;
    component.apiId = 'api-id';
    component.pages = [];
  });

  describe('swagger', () => {
    beforeEach(() => {
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show swagger content', async () => {
      const swagger = await harnessLoader.getHarnessOrNull(PageSwaggerHarness);
      expect(swagger).toBeTruthy();
      expect(await swagger?.getSwagger()).toBeTruthy();
    });
  });

  describe('redoc', () => {
    beforeEach(() => {
      component.page = fakePage({ type: 'SWAGGER', configuration: { viewer: ViewerEnum.Redoc } });
      fixture.detectChanges();
    });

    it('should show redoc content', async () => {
      const redoc = await harnessLoader.getHarnessOrNull(PageRedocHarness);
      expect(redoc).toBeTruthy();
      expect(await redoc?.getRedoc()).toBeTruthy();
    });
  });

  describe('redoc via env default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'redoc' } } };
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show redoc content when env default is lowercase redoc and page has no explicit viewer', async () => {
      const redoc = await harnessLoader.getHarnessOrNull(PageRedocHarness);
      expect(redoc).toBeTruthy();
      expect(await redoc?.getRedoc()).toBeTruthy();
    });
  });

  describe('gravitee via env default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'Gravitee' } } };
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show gravitee content when portal defaultType is Gravitee and page has no viewer', () => {
      expect(component.effectiveViewer).toBe(ViewerEnum.Gravitee);
      expect(fixture.nativeElement.querySelector('app-page-gravitee')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-swagger')).toBeFalsy();
    });
  });

  describe('page viewer wins over portal default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'Gravitee' } } };
    });

    it('should show swagger when page viewer is Swagger', () => {
      component.page = fakePage({ type: 'SWAGGER', configuration: { viewer: ViewerEnum.Swagger } });
      fixture.detectChanges();
      expect(component.effectiveViewer).toBe(ViewerEnum.Swagger);
      expect(fixture.nativeElement.querySelector('app-page-swagger')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-gravitee')).toBeFalsy();
    });

    it('should show scalar when page viewer is Scalar', () => {
      component.page = fakePage({ type: 'SWAGGER', configuration: { viewer: ViewerEnum.Scalar } });
      fixture.detectChanges();
      expect(component.effectiveViewer).toBe(ViewerEnum.Scalar);
      expect(fixture.nativeElement.querySelector('app-scalar-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-gravitee')).toBeFalsy();
    });

    it('should show rapidoc when page viewer is RapiDoc', () => {
      component.page = fakePage({ type: 'SWAGGER', configuration: { viewer: ViewerEnum.RapiDoc } });
      fixture.detectChanges();
      expect(component.effectiveViewer).toBe(ViewerEnum.RapiDoc);
      expect(fixture.nativeElement.querySelector('app-rapidoc-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-gravitee')).toBeFalsy();
    });

    it('should show stoplight when page viewer is Stoplight', () => {
      component.page = fakePage({ type: 'SWAGGER', configuration: { viewer: ViewerEnum.Stoplight } });
      fixture.detectChanges();
      expect(component.effectiveViewer).toBe(ViewerEnum.Stoplight);
      expect(fixture.nativeElement.querySelector('app-stoplight-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-gravitee')).toBeFalsy();
    });
  });

  describe('scalar via env default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'Scalar' } } };
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show scalar content when portal defaultType is Scalar and page has no viewer', () => {
      expect(component.effectiveViewer).toBe(ViewerEnum.Scalar);
      expect(fixture.nativeElement.querySelector('app-scalar-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-swagger')).toBeFalsy();
    });
  });

  describe('rapidoc via env default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'RapiDoc' } } };
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show rapidoc content when portal defaultType is RapiDoc and page has no viewer', () => {
      expect(component.effectiveViewer).toBe(ViewerEnum.RapiDoc);
      expect(fixture.nativeElement.querySelector('app-rapidoc-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-swagger')).toBeFalsy();
    });
  });

  describe('stoplight via env default', () => {
    beforeEach(() => {
      const configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
      configService.configuration = { openAPIDocViewer: { openAPIDocType: { defaultType: 'Stoplight' } } };
      component.page = fakePage({ type: 'SWAGGER' });
      fixture.detectChanges();
    });

    it('should show stoplight content when portal defaultType is Stoplight and page has no viewer', () => {
      expect(component.effectiveViewer).toBe(ViewerEnum.Stoplight);
      expect(fixture.nativeElement.querySelector('app-stoplight-content-viewer')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('app-page-swagger')).toBeFalsy();
    });
  });

  describe('markdown', () => {
    beforeEach(() => {
      component.page = fakePage({ type: 'MARKDOWN' });
      fixture.detectChanges();
    });

    it('should show markdown content', async () => {
      const markdown = await harnessLoader.getHarnessOrNull(PageMarkdownHarness);
      expect(markdown).toBeTruthy();
    });
  });

  describe('asciidoc', () => {
    beforeEach(() => {
      component.page = fakePage({ type: 'ASCIIDOC' });
      fixture.detectChanges();
    });

    it('should show asciidoc content', async () => {
      const asciidoc = await harnessLoader.getHarnessOrNull(PageAsciidocHarness);
      expect(asciidoc).toBeTruthy();
    });
  });

  describe('async api', () => {
    beforeEach(() => {
      component.page = fakePage({ type: 'ASYNCAPI' });
      fixture.detectChanges();
    });

    it('should show async api content', async () => {
      const asyncApi = await harnessLoader.getHarnessOrNull(PageAsyncApiHarness);
      expect(asyncApi).toBeTruthy();
      expect(asyncApi?.schemaIsShown()).toBeTruthy();
    });
  });
});
