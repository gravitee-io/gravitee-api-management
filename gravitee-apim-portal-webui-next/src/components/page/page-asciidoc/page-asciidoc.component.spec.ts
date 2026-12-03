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
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { PageAsciidocComponent } from './page-asciidoc.component';

describe('PageAsciidocComponent', () => {
  let component: PageAsciidocComponent;
  let fixture: ComponentFixture<PageAsciidocComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PageAsciidocComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(PageAsciidocComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  async function render(content: string): Promise<HTMLElement> {
    fixture.componentRef.setInput('content', content);
    await component.ngOnChanges();
    fixture.detectChanges();
    const root: ParentNode = fixture.nativeElement.shadowRoot ?? fixture.nativeElement;
    return root.querySelector('#asciidoc') as HTMLElement;
  }

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  // setup-jest.ts stubs asciidoctor with the identity, so the content below stands for the HTML that
  // asciidoctor emits (passthrough blocks and `pass:[]` macros are copied to the output as is).
  it('should keep safe HTML', async () => {
    const asciidoc = await render(
      '<h1>Title</h1><h2 id="_images" class="sect1" style="color: red">Images</h2><p>Some <strong>bold</strong> text and a <a href="https://gravitee.io">link</a>.</p>',
    );

    expect(asciidoc.querySelector('h1')?.textContent).toEqual('Title');
    const section = asciidoc.querySelector('h2');
    expect(section?.id).toEqual('_images');
    expect(section?.className).toEqual('sect1');
    expect(section?.getAttribute('style')).toEqual('color: red');
    expect(asciidoc.querySelector('strong')?.textContent).toEqual('bold');
    expect(asciidoc.querySelector('a')?.getAttribute('href')).toEqual('https://gravitee.io');
  });

  it('should keep ids named after document properties', async () => {
    const asciidoc = await render('<h2 id="title">Title</h2><h2 id="images">Images</h2>');

    expect(Array.from(asciidoc.querySelectorAll('h2')).map(heading => heading.id)).toEqual(['title', 'images']);
  });

  it('should keep YouTube and Vimeo embeds', async () => {
    const asciidoc = await render(
      '<iframe src="https://www.youtube.com/embed/abc123?rel=0" frameborder="0" allowfullscreen></iframe>' +
        '<iframe src="https://player.vimeo.com/video/987" frameborder="0" allowfullscreen></iframe>',
    );

    expect(Array.from(asciidoc.querySelectorAll('iframe')).map(iframe => iframe.getAttribute('src'))).toEqual([
      'https://www.youtube.com/embed/abc123?rel=0',
      'https://player.vimeo.com/video/987',
    ]);
  });

  it('should keep link targets and open them without access to the portal', async () => {
    const asciidoc = await render(
      '<a href="https://gravitee.io" target="_blank" rel="noopener">window</a><a href="https://example.com" target="_blank" rel="nofollow">raw</a>',
    );

    const links = Array.from(asciidoc.querySelectorAll('a'));
    expect(links.map(link => link.getAttribute('target'))).toEqual(['_blank', '_blank']);
    expect(links.map(link => link.getAttribute('rel'))).toEqual(['noopener noreferrer', 'nofollow noopener noreferrer']);
  });

  it('should remove iframes from other hosts', async () => {
    const asciidoc = await render('<iframe src="https://example.com/embed"></iframe><iframe srcdoc="<p>x</p>"></iframe>');

    expect(asciidoc.querySelector('iframe')).toBeNull();
  });

  it('should remove event handlers', async () => {
    const asciidoc = await render('<img src="x" onerror="alert(1)"><svg onload="alert(2)"></svg>');

    expect(asciidoc.querySelector('img')?.hasAttribute('onerror')).toBe(false);
    expect(asciidoc.querySelector('svg')?.hasAttribute('onload')).toBe(false);
  });

  it('should remove script tags', async () => {
    const asciidoc = await render('<script>alert(1)</script>');

    expect(asciidoc.querySelector('script')).toBeNull();
  });

  it('should remove javascript links', async () => {
    const asciidoc = await render('<a href="javascript:alert(1)">click me</a>');

    expect(asciidoc.querySelector('a')?.hasAttribute('href')).toBe(false);
  });
});
