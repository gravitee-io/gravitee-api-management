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
import { Component, Input, OnChanges, ViewEncapsulation } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import purify from 'dompurify';

import { InnerLinkDirective } from '../../../directives/inner-link.directive';
import { Page } from '../../../entities/page/page';
import { ConfigService } from '../../../services/config.service';
import { MarkdownService } from '../../../services/markdown.service';

// A dedicated instance, so that the link hook does not apply to other DOMPurify users.
const sanitizer = purify(window);
sanitizer.addHook('afterSanitizeAttributes', node => {
  // A page opened in a new tab must not reach the portal through `window.opener`.
  if (node.hasAttribute('target')) {
    const rel = new Set((node.getAttribute('rel') ?? '').split(/\s+/).filter(Boolean));
    rel.add('noopener').add('noreferrer');
    node.setAttribute('rel', Array.from(rel).join(' '));
  }
});

@Component({
  selector: 'app-page-markdown',
  imports: [InnerLinkDirective],
  template: `<div id="#markdown" [innerHTML]="markdownHtml" appInnerLink></div>`,
  encapsulation: ViewEncapsulation.ShadowDom,
  styleUrl: './page-markdown.component.scss',
})
export class PageMarkdownComponent implements OnChanges {
  @Input() content!: string | undefined;
  @Input() pages: Page[] = [];
  @Input() apiId?: string;
  markdownHtml!: SafeHtml;

  constructor(
    private markdownService: MarkdownService,
    private configuration: ConfigService,
    private domSanitizer: DomSanitizer,
  ) {}

  ngOnChanges(): void {
    // DOMPurify drops scripts and event handlers; the bypass then keeps the ids and styles that
    // Angular's own sanitizer would strip from the rendered page. The page renders in a shadow root,
    // where ids cannot clobber `document` properties, so heading ids such as `title` or `images` are
    // kept for the anchors.
    this.markdownHtml = this.domSanitizer.bypassSecurityTrustHtml(
      sanitizer.sanitize(this.getRenderedContent(), { ADD_ATTR: ['target'], SANITIZE_DOM: false }),
    );
  }

  private getRenderedContent(): string {
    if (!this.content) {
      return '';
    }
    if (this.apiId) {
      return this.markdownService.render(this.content, this.configuration.baseURL, `/catalog/api/${this.apiId}/documentation`, this.pages);
    }

    return '';
  }
}
