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

import { PageMarkdownComponent } from './page-markdown.component';
import { AppTestingModule } from '../../../testing/app-testing.module';

describe('PageMarkdownComponent', () => {
  let component: PageMarkdownComponent;
  let fixture: ComponentFixture<PageMarkdownComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PageMarkdownComponent, AppTestingModule],
    }).compileComponents();

    fixture = TestBed.createComponent(PageMarkdownComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  function render(content: string): HTMLElement {
    fixture.componentRef.setInput('content', content);
    fixture.componentRef.setInput('apiId', 'api-id');
    component.ngOnChanges();
    fixture.detectChanges();
    const root: ParentNode = fixture.nativeElement.shadowRoot ?? fixture.nativeElement;
    return root.querySelector('div') as HTMLElement;
  }

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('should render the Markdown content', () => {
    const markdown = render('# Title\n\nSome **bold** text and a [link](https://gravitee.io).');

    expect(markdown.querySelector('h1')?.textContent).toEqual('Title');
    expect(markdown.querySelector('h1')?.id).toEqual('title');
    expect(markdown.querySelector('strong')?.textContent).toEqual('bold');
    expect(markdown.querySelector('a[href="https://gravitee.io"]')?.textContent).toEqual('link');
  });

  it('should keep styles of inline HTML', () => {
    const markdown = render('<p style="color: red" class="note">Styled</p>');

    const paragraph = markdown.querySelector('p.note');
    expect(paragraph?.getAttribute('style')).toEqual('color: red');
  });

  it('should keep link targets of inline HTML and open them without access to the portal', () => {
    const markdown = render('<a href="https://gravitee.io" target="_blank">link</a>');

    const link = markdown.querySelector('a');
    expect(link?.getAttribute('target')).toEqual('_blank');
    expect(link?.getAttribute('rel')).toEqual('noopener noreferrer');
  });

  it('should remove event handlers from inline HTML', () => {
    const markdown = render('<img src="x" onerror="alert(1)">\n\n<svg onload="alert(2)"></svg>');

    expect(markdown.querySelector('img')?.hasAttribute('onerror')).toBe(false);
    expect(markdown.querySelector('svg')?.hasAttribute('onload')).toBe(false);
  });

  it('should remove script tags from inline HTML', () => {
    const markdown = render('<script>alert(1)</script>');

    expect(markdown.querySelector('script')).toBeNull();
  });

  it('should remove javascript links', () => {
    const markdown = render('[click me](javascript:alert(1))');

    const link = markdown.querySelector('a');
    expect(link?.textContent).toEqual('click me');
    expect(link?.getAttribute('href') ?? '').not.toContain('javascript:');
  });
});
