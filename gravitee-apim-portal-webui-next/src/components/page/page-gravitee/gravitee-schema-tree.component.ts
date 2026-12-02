/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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
import { Component, computed, input } from '@angular/core';

import { GraviteeSchemaNode } from './page-gravitee.models';

interface FlatSchemaRow {
  node: GraviteeSchemaNode;
  depth: number;
  key: string;
}

function flattenSchemaNodes(nodes: GraviteeSchemaNode[], depth = 0, parentKey = ''): FlatSchemaRow[] {
  const rows: FlatSchemaRow[] = [];
  nodes.forEach((node, index) => {
    const key = `${parentKey}/${node.name}-${node.type}-${index}`;
    const hideName = depth === 0 && (node.name === 'schema' || node.name === 'items');
    rows.push({
      node: hideName ? { ...node, name: '' } : node,
      depth,
      key,
    });
    if (node.children?.length) {
      rows.push(...flattenSchemaNodes(node.children, depth + 1, key));
    }
  });
  return rows;
}

@Component({
  selector: 'app-gravitee-schema-tree',
  standalone: true,
  template: `
    @if (rows().length) {
      <ul class="schema-tree">
        @for (row of rows(); track row.key) {
          <li class="schema-tree__item" [style.padding-left.px]="16 + row.depth * 16">
            <div class="schema-tree__header">
              @if (row.node.name) {
                <span class="schema-tree__name">{{ row.node.name }}</span>
              }
              <span class="schema-tree__type">{{ row.node.type }}</span>
              @if (row.node.required) {
                <span class="schema-tree__required">required</span>
              }
            </div>
            @if (row.node.enumValues?.length) {
              <p class="schema-tree__meta">Allowed values: {{ row.node.enumValues?.join(', ') }}</p>
            }
            @if (row.node.description) {
              <p class="schema-tree__description">{{ row.node.description }}</p>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .schema-tree {
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .schema-tree__item {
      padding-top: 10px;
      padding-right: 16px;
      padding-bottom: 10px;
      border-top: 1px solid #f3f4f6;
    }

    .schema-tree__header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
      margin-bottom: 2px;
    }

    .schema-tree__name {
      font-size: 14px;
      font-weight: 600;
      color: var(--gio-app-primary-main-color, #1d4ed8);
    }

    .schema-tree__type {
      padding: 2px 6px;
      border-radius: 4px;
      background: #f3f4f6;
      font-size: 11px;
      font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
      color: #6b7280;
    }

    .schema-tree__required {
      font-size: 11px;
      font-weight: 600;
      color: #dc2626;
    }

    .schema-tree__meta,
    .schema-tree__description {
      margin: 0 0 2px;
      font-size: 13px;
      line-height: 1.5;
      color: #4b5563;
    }

    .schema-tree__meta {
      font-size: 12px;
      color: #6b7280;
    }
  `,
})
export class GraviteeSchemaTreeComponent {
  readonly nodes = input.required<GraviteeSchemaNode[]>();
  readonly rows = computed(() => flattenSchemaNodes(this.nodes()));
}
