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
import { convert } from '@asciidoctor/core';
import purify from 'dompurify';

// asciidoctor renders `video::…[youtube]` and `video::…[vimeo]` as iframes on these hosts.
const VIDEO_EMBED_SOURCE = /^https:\/\/(www\.youtube\.com\/embed\/|player\.vimeo\.com\/video\/)/;

// A dedicated instance, so that the iframe hook does not apply to other DOMPurify users.
const sanitizer = purify(window);
sanitizer.addHook('uponSanitizeElement', (node, data) => {
  if (data.tagName === 'iframe' && !VIDEO_EMBED_SOURCE.test((node as Element).getAttribute('src') ?? '')) {
    node.parentNode?.removeChild(node);
  }
});
sanitizer.addHook('afterSanitizeAttributes', node => {
  // A page opened in a new tab must not reach the portal through `window.opener`.
  if (node.hasAttribute('target')) {
    const rel = new Set((node.getAttribute('rel') ?? '').split(/\s+/).filter(Boolean));
    rel.add('noopener').add('noreferrer');
    node.setAttribute('rel', Array.from(rel).join(' '));
  }
});

@Component({
  selector: 'app-page-asciidoc',
  imports: [],
  styleUrl: './page-asciidoc.component.scss',
  encapsulation: ViewEncapsulation.ShadowDom,
  template: ` <div id="asciidoc" [innerHTML]="asciidoc"></div>`,
})
export class PageAsciidocComponent implements OnChanges {
  @Input() content!: string | undefined;
  asciidoc!: SafeHtml;

  constructor(private domSanitizer: DomSanitizer) {}

  // asciidoctor 4 drops the processor factory in favour of module-level functions, and `convert`
  // became asynchronous.
  async ngOnChanges(): Promise<void> {
    const content = (await convert(this.content ?? '', { attributes: { showtitle: true } })) as string;
    // asciidoctor copies passthrough blocks and `pass:[]` macros to the output as raw HTML. DOMPurify
    // drops scripts and event handlers; the bypass then keeps the styles Angular's sanitizer would strip.
    // The page renders in a shadow root, where ids cannot clobber `document` properties, so ids such as
    // `title` or `images` are kept for the section anchors.
    this.asciidoc = this.domSanitizer.bypassSecurityTrustHtml(
      sanitizer.sanitize(content, {
        ADD_TAGS: ['iframe'],
        ADD_ATTR: ['allowfullscreen', 'frameborder', 'target'],
        SANITIZE_DOM: false,
      }),
    );
  }
}
