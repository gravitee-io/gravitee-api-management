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
    this.asciidoc = this.domSanitizer.bypassSecurityTrustHtml(purify.sanitize(content));
  }
}
