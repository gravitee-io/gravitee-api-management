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
import { animate, state, style, transition, trigger } from '@angular/animations';
import { CommonModule } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, ElementRef, input, linkedSignal, output, viewChild } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';

import { PortalNavigationLink } from '../../../../../entities/portal-navigation/portal-navigation-item';
import { TreeNode } from '../../../services/tree.service';

@Component({
  selector: 'app-tree-node',
  standalone: true,
  imports: [CommonModule, MatIconModule, MatButtonModule],
  templateUrl: './tree-node.component.html',
  styleUrls: ['./tree-node.component.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  animations: [
    trigger('expandAnimation', [
      state('false', style({ height: 0, opacity: 0 })),
      state('true', style({ height: '*', opacity: 1 })),
      transition('false <=> true', [animate('300ms cubic-bezier(0.4, 0.0, 0.2, 1)')]),
    ]),
  ],
})
export class TreeNodeComponent {
  node = input.required<TreeNode>();
  level = input(0);
  selectedId = input<string | null>(null);
  /** Container ids that should start open. Everything else stays collapsed until the user toggles it. */
  expandedIds = input<ReadonlySet<string>>(new Set());

  nodeSelected = output<string>();

  isSelected = computed(() => this.selectedId() === this.node().id);
  /** OpenAPI pages that expose endpoint children behave like folders in the nav tree. */
  isOpenApiSubmenuPage = computed(() => this.node().type === 'PAGE' && !!this.node().children?.length);
  isContainer = computed(
    () =>
      this.node().type === 'FOLDER' ||
      this.node().type === 'API' ||
      this.node().type === 'API_PRODUCT' ||
      this.node().type === 'OPERATION_GROUP' ||
      this.isOpenApiSubmenuPage(),
  );

  /**
   * Containers open only when their own id is in expandedIds (or the user toggles them).
   * OpenAPI path groups stay minimized by default when the parent Gravitee page is selected.
   */
  isExpanded = linkedSignal(() => this.expandedIds().has(this.node().id));

  link = viewChild<ElementRef>('link');

  get linkUrl() {
    return (this.node().data as PortalNavigationLink)?.url;
  }

  selectNode(): void {
    this.nodeSelected.emit(this.node().id);
  }

  toggleNode(): void {
    this.isExpanded.update(v => !v);
  }

  redirectToLink(): void {
    this.link()?.nativeElement.click();
  }

  onClick(): void {
    switch (this.node().type) {
      case 'FOLDER':
      case 'API':
      case 'API_PRODUCT':
      case 'OPERATION_GROUP':
        this.toggleNode();
        break;
      case 'PAGE':
        if (this.isOpenApiSubmenuPage()) {
          // Match folder behavior: expand/collapse only; content comes from Description/operations.
          this.toggleNode();
          break;
        }
        this.selectNode();
        break;
      case 'OPERATION':
      case 'DESCRIPTION':
        this.selectNode();
        break;
      case 'LINK': {
        this.redirectToLink();
        break;
      }
    }
  }
}
