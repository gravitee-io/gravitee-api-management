/*
 * Copyright (C) 2025 The Gravitee team (http://gravitee.io)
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
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GraviteeMarkdownViewerHarness } from './gravitee-markdown-viewer.harness';
import { GraviteeMarkdownViewerModule } from './gravitee-markdown-viewer.module';
import { GMD_FORM_STATE_STORE, provideGmdFormStore } from '../services/gmd-form-state.store';

@Component({
  selector: 'gmd-test-component',
  imports: [GraviteeMarkdownViewerModule],
  template: `<gmd-viewer [content]="content" />`,
})
class TestComponent {
  public content = '';
}

describe('GraviteeMarkdownViewerComponent', () => {
  let component: TestComponent;
  let fixture: ComponentFixture<TestComponent>;
  let harness: GraviteeMarkdownViewerHarness;
  let loader: HarnessLoader;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TestComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(TestComponent);
    component = fixture.componentInstance;
    loader = TestbedHarnessEnvironment.loader(fixture);
    harness = await loader.getHarness(GraviteeMarkdownViewerHarness);

    fixture.detectChanges();
  });

  it('should create', async () => {
    expect(component).toBeTruthy();
    expect(await harness.getRenderedHtml()).toBe('');
  });

  describe('Markdown rendering', () => {
    it('should render markdown content', async () => {
      component.content = '# Hello, World!';
      fixture.detectChanges();

      expect(await harness.getRenderedHtml()).toContain('<h1 id="hello-world">Hello, World!</h1>');
    });

    it('should render images', async () => {
      component.content = '![Gravitee Logo](https://example.com/gravitee-logo.png)';
      fixture.detectChanges();

      expect(await harness.getRenderedHtml()).toContain('<p><img src="https://example.com/gravitee-logo.png" alt="Gravitee Logo"></p>');
    });

    it('should render links', async () => {
      component.content = '[Links](https://gravitee.io)';
      fixture.detectChanges();

      expect(await harness.getRenderedHtml()).toContain('<p><a href="https://gravitee.io">Links</a></p>');
    });

    it('should render anchor', async () => {
      component.content = '[anchor](#anchor)';
      fixture.detectChanges();

      expect(await harness.getRenderedHtml()).toContain('<p><a class="anchor" href="#anchor">anchor</a></p>');
    });
  });

  describe('Custom components rendering', () => {
    it('should render grid', async () => {
      component.content = '<gmd-grid columns="2">Grid content</gmd-grid>';
      fixture.detectChanges();

      const renderedHtml = await harness.getRenderedHtml();
      expect(renderedHtml).toContain('grid');
      expect(renderedHtml).toContain('Grid content');
    });

    it('should render cell', async () => {
      component.content = '<gmd-cell>Cell content</gmd-cell>';
      fixture.detectChanges();

      const renderedHtml = await harness.getRenderedHtml();
      expect(renderedHtml).toContain('cell');
      expect(renderedHtml).toContain('Cell content');
    });
  });

  describe('DOM sanitization', () => {
    const xssAttackCases = [
      {
        name: 'script tag injection',
        payload: '<script>alert(123)</script>',
        expectedToBeSanitized: true,
      },
      {
        name: 'img onerror injection',
        payload: '<img src=a onerror=alert(document.domain)>',
        expectedToBeSanitized: true,
      },
      {
        name: 'javascript: protocol in href',
        payload: '<a href="javascript:alert(1)">Click me</a>',
        expectedToBeSanitized: true,
      },
      {
        name: 'onclick event handler',
        payload: '<div onclick="alert(1)">Click me</div>',
        expectedToBeSanitized: true,
      },
      {
        name: 'onload event handler',
        payload: '<img src="x" onload="alert(1)">',
        expectedToBeSanitized: true,
      },
      {
        name: 'iframe with javascript src',
        payload: '<iframe src="javascript:alert(1)"></iframe>',
        expectedToBeSanitized: true,
      },
      {
        name: 'form with javascript action',
        payload: '<form action="javascript:alert(1)"><input type="submit"></form>',
        expectedToBeSanitized: true,
      },
      {
        name: 'object with javascript data',
        payload: '<object data="javascript:alert(1)"></object>',
        expectedToBeSanitized: true,
      },
      {
        name: 'embed with javascript src',
        payload: '<embed src="javascript:alert(1)">',
        expectedToBeSanitized: true,
      },
      {
        name: 'svg with script',
        payload: '<svg><script>alert(1)</script></svg>',
        expectedToBeSanitized: true,
      },
      {
        name: 'data URI with javascript',
        payload: '<iframe src="data:text/html,<script>alert(1)</script>"></iframe>',
        expectedToBeSanitized: true,
      },
      {
        name: 'legitimate content should not be sanitized',
        payload: '<div>Hello World</div>',
        expectedToBeSanitized: false,
      },
      {
        name: 'legitimate img tag should not be sanitized',
        payload: '<img src="https://example.com/image.jpg" alt="Test">',
        expectedToBeSanitized: false,
      },
      {
        name: 'legitimate link should not be sanitized',
        payload: '<a href="https://example.com">Test Link</a>',
        expectedToBeSanitized: false,
      },
    ];

    xssAttackCases.forEach(({ name, payload, expectedToBeSanitized }) => {
      it(`should ${expectedToBeSanitized ? 'sanitize' : 'preserve'} ${name}`, async () => {
        const content = `<div>Hello</div>${payload}<div>World</div>`;
        component.content = content;
        fixture.detectChanges();

        const renderedHtml = await harness.getRenderedHtml();

        if (expectedToBeSanitized) {
          // The malicious payload should be sanitized/removed
          expect(renderedHtml).not.toContain(payload);
          expect(renderedHtml).toContain('<div>Hello</div>');
          expect(renderedHtml).toContain('<div>World</div>');
        } else {
          // Legitimate content should be preserved
          expect(renderedHtml).toContain(payload);
        }
      });
    });
  });

  describe('Text written as entities or code', () => {
    const TAG = '<img src="x" title="y">';
    const ENTITIES = '&lt;img src="x" title="y"&gt;';

    it.each([
      { case: 'entities', content: `a ${ENTITIES} b`, expected: `a ${TAG} b` },
      { case: 'numeric entities', content: 'a &#60;img src="x" title="y"&#x3e; b', expected: `a ${TAG} b` },
      { case: 'entities in a gmd-md', content: `<gmd-md>\n${ENTITIES}\n</gmd-md>`, expected: TAG },
      { case: 'inline code', content: `\`${TAG}\``, expected: TAG },
      { case: 'inline code in a gmd-md', content: `<gmd-md>\n\`${TAG}\`\n</gmd-md>`, expected: TAG },
      { case: 'a code block', content: `\`\`\`html\n${TAG}\n\`\`\``, expected: TAG },
      { case: 'a tag after a backslash', content: `a \\${TAG} b`, expected: `a ${TAG} b` },
      { case: 'a component in entities', content: '&lt;gmd-input name="a"&gt;', expected: '<gmd-input name="a">' },
    ])('should keep $case as text', ({ content, expected }) => {
      component.content = content;
      fixture.detectChanges();

      const viewer = fixture.nativeElement.querySelector('gmd-viewer').shadowRoot.querySelector('ngx-dynamic-hooks');
      expect(viewer.querySelector('img, gmd-input')).toBeNull();
      expect(viewer.textContent.trim()).toEqual(expected);
    });
  });

  describe('Form field attributes', () => {
    beforeEach(() => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ imports: [TestComponent], providers: [provideGmdFormStore()] });
      fixture = TestBed.createComponent(TestComponent);
      component = fixture.componentInstance;
      loader = TestbedHarnessEnvironment.loader(fixture);
    });

    async function render(content: string): Promise<{ html: string; values: Record<string, string> }> {
      component.content = content;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      const html = await (await loader.getHarness(GraviteeMarkdownViewerHarness)).getRenderedHtml();
      const store = TestBed.inject(GMD_FORM_STATE_STORE);
      const values = Object.fromEntries(store.fieldValues().map(field => [field.fieldKey, field.value]));
      return { html, values };
    }

    it('should pass the kebab-case and bare select attributes to the component', async () => {
      const { html, values } = await render(
        `<gmd-select fieldKey="airport" multiple searchable add-tag value="KLAX,KJFK" options="{#api.metadata['airports']}:KJFK,KLAX"></gmd-select>`,
      );

      expect(html).toContain('aria-autocomplete="list"');
      expect(html).toContain('data-testid="gmd-select-tag-KLAX"');
      expect(values['airport']).toBe('KJFK,KLAX');
    });

    it('should pass the kebab-case add-tag attribute to the component', async () => {
      const { html } = await render(`<gmd-select fieldKey="airport" add-tag options="KJFK"></gmd-select>`);

      expect(html).toContain('placeholder="Search or add a value"');
    });

    it('should pass the camelCase select attribute to the component', async () => {
      const { html } = await render(`<gmd-select fieldKey="airport" addTag="true" options="KJFK"></gmd-select>`);

      expect(html).toContain('placeholder="Search or add a value"');
    });

    it.each([
      ['<gmd-select', '></gmd-select>'],
      ['<gmd-select', ' />'],
    ])('should pass a pattern with special characters unchanged to the select (%s … %s)', async (start, end) => {
      const pattern = '^[^>\\/\\x00*!]*[*]?$';

      await render(
        ['x00', 'a*', '>', 'a/b', 'a!b', 'a*b']
          .map((value, index) => `${start} fieldKey="field${index}" add-tag pattern="${pattern}" value="${value}"${end}`)
          .join('\n\n'),
      );

      const store = TestBed.inject(GMD_FORM_STATE_STORE);
      expect(store.fieldValues()).toHaveLength(6);
      expect(store.invalidFields().map(field => field.fieldKey)).toEqual(['field2', 'field3', 'field4', 'field5']);
    });

    it('should keep the double quotes of the attributes', async () => {
      const { values } = await render(
        [
          `<gmd-input fieldKey="input" value='a "b" c'></gmd-input>`,
          `<gmd-select fieldKey="select" options="a &quot;b&quot;,other" value="a &quot;b&quot;"></gmd-select>`,
        ].join('\n\n'),
      );

      expect(values).toEqual({ input: 'a "b" c', select: 'a "b"' });
    });

    it('should keep the double quotes of the attributes of a plain HTML element', async () => {
      component.content = `<span title='a "b" c'>text</span>`;
      fixture.detectChanges();

      const viewer: HTMLElement = fixture.nativeElement.querySelector('gmd-viewer');
      expect(viewer.shadowRoot?.querySelector('span')?.title).toEqual('a "b" c');
    });

    it('should keep the backslashes of the pattern of an input', async () => {
      await render(
        ['42', 'd']
          .map((value, index) => `<gmd-input fieldKey="field${index}" pattern="^\\d+$" value="${value}"></gmd-input>`)
          .join('\n\n'),
      );

      const store = TestBed.inject(GMD_FORM_STATE_STORE);
      expect(store.fieldValues()).toHaveLength(2);
      expect(store.invalidFields().map(field => field.fieldKey)).toEqual(['field1']);
    });

    it('should keep the backslashes of the values of the other fields', async () => {
      const { values } = await render(
        [
          String.raw`<gmd-radio fieldKey="radio" options="D\x,other" value="D\x"></gmd-radio>`,
          String.raw`<gmd-checkbox-group fieldKey="group" options="D\x,other" value="D\x"></gmd-checkbox-group>`,
          String.raw`<gmd-textarea fieldKey="textarea" value="D\x"></gmd-textarea>`,
          String.raw`<gmd-checkbox fieldKey="checkbox" false-value="D\x"></gmd-checkbox>`,
        ].join('\n\n'),
      );

      expect(values).toEqual({ radio: 'D\\x', group: 'D\\x', textarea: 'D\\x', checkbox: 'D\\x' });
    });

    it('should keep stripping the kebab-case form of the other inputs', async () => {
      const { html } = await render(`<gmd-input fieldKey="name" max-length="3" min-length="1"></gmd-input>`);

      expect(html).not.toContain('max-length');
      expect(html).not.toContain('min-length');
      expect(html).not.toContain('maxlength="3"');
    });

    it('should pass an empty false-value to the checkbox', async () => {
      const { values } = await render(`<gmd-checkbox fieldKey="internal" false-value=""></gmd-checkbox>`);

      expect(values['internal']).toBe('');
    });

    it('should keep the native select and the "false" checkbox value by default', async () => {
      const { html, values } = await render(
        `<gmd-select fieldKey="plan" options="Basic,Pro" value="Pro"></gmd-select><gmd-checkbox fieldKey="internal"></gmd-checkbox>`,
      );

      expect(html).not.toContain('role="combobox"');
      expect(values).toEqual({ plan: 'Pro', internal: 'false' });
    });
  });
});
