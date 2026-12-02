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

  // asciidoctor copies a passthrough block to the output as is, the way a page author injects raw HTML.
  function render(html: string): HTMLElement {
    fixture.componentRef.setInput('content', `++++\n${html}\n++++`);
    component.ngOnChanges();
    fixture.detectChanges();
    const root: ParentNode = fixture.nativeElement.shadowRoot ?? fixture.nativeElement;
    return root.querySelector('#asciidoc') as HTMLElement;
  }

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('should keep safe HTML', () => {
    const asciidoc = render('<h1>Title</h1><p>Some <strong>bold</strong> text and a <a href="https://gravitee.io">link</a>.</p>');

    expect(asciidoc.querySelector('h1')?.textContent).toEqual('Title');
    expect(asciidoc.querySelector('strong')?.textContent).toEqual('bold');
    expect(asciidoc.querySelector('a')?.getAttribute('href')).toEqual('https://gravitee.io');
  });

  it('should remove event handlers', () => {
    const asciidoc = render('<img src="x" onerror="alert(1)"><svg onload="alert(2)"></svg>');

    expect(asciidoc.querySelector('img')?.hasAttribute('onerror')).toBe(false);
    expect(asciidoc.querySelector('svg')?.hasAttribute('onload')).toBe(false);
  });

  it('should remove script tags', () => {
    const asciidoc = render('<script>alert(1)</script>');

    expect(asciidoc.querySelector('script')).toBeNull();
  });

  it('should remove javascript links', () => {
    const asciidoc = render('<a href="javascript:alert(1)">click me</a>');

    expect(asciidoc.querySelector('a')?.hasAttribute('href')).toBe(false);
  });
});
