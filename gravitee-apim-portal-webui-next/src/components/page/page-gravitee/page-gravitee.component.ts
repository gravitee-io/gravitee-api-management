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
import { NgClass } from '@angular/common';
import {
  afterNextRender,
  Component,
  ElementRef,
  Input,
  NgZone,
  OnDestroy,
  computed,
  effect,
  inject,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

import { Page } from '../../../entities/page/page';
import { ConfigService } from '../../../services/config.service';
import { MarkdownService } from '../../../services/markdown.service';
import { GraviteeSchemaTreeComponent } from './gravitee-schema-tree.component';
import {
  GraviteeOperation,
  GraviteeSchemaNode,
  GraviteeSpecView,
  OPENAPI_DESCRIPTION_OPERATION_ID,
  OPENAPI_DESCRIPTION_SECTION_ID,
  buildRequestUrl,
  downloadSpecContent,
  findOperationSectionElement,
  getDocsScrollContainer,
  getDocsStickyHeaderOffset,
  getOperationSectionId,
  isOpenApiDescriptionOperationId,
  parseGraviteeSpec,
  scrollOperationSectionIntoView,
} from './page-gravitee.models';

interface TryItResponse {
  status: number;
  statusText: string;
  durationMs: number;
  body: string;
  ok: boolean;
}

const CLICK_SCROLL_LOCK_MS = 800;

@Component({
  selector: 'app-page-gravitee',
  standalone: true,
  imports: [FormsModule, NgClass, GraviteeSchemaTreeComponent],
  templateUrl: './page-gravitee.component.html',
  styleUrl: './page-gravitee.component.scss',
})
export class PageGraviteeComponent implements OnDestroy {
  private readonly pageSignal = signal<Page | undefined>(undefined);
  private readonly markdownService = inject(MarkdownService);
  private readonly configService = inject(ConfigService);
  private readonly domSanitizer = inject(DomSanitizer);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly ngZone = inject(NgZone);

  private readonly docsRoot = viewChild<ElementRef<HTMLElement>>('docsRoot');
  private readonly docsHeader = viewChild<ElementRef<HTMLElement>>('docsHeader');
  private readonly descriptionContent = viewChild<ElementRef<HTMLElement>>('descriptionContent');

  private readonly visibleSections = new Map<string, IntersectionObserverEntry>();
  private intersectionObserver?: IntersectionObserver;
  private headerResizeObserver?: ResizeObserver;
  private descriptionResizeObserver?: ResizeObserver;
  private isClickScrolling = false;
  private clickScrollTimeoutId: number | null = null;
  private observedOperationIdsKey = '';
  /** When scroll-spy updates the URL, skip the follow-up forced scroll from selectedOperationId. */
  private suppressNextSelectionScroll = false;

  @Input({ required: true })
  set page(value: Page) {
    this.pageSignal.set(value);
  }

  private readonly selectedOperationIdSignal = signal<string | undefined>(undefined);

  @Input()
  set selectedOperationId(value: string | undefined) {
    this.selectedOperationIdSignal.set(value);
  }

  /** Emitted when scroll-spy activates another operation (submenu nav sync). */
  readonly activeOperationChange = output<string>();

  readonly descriptionExpanded = signal(false);
  readonly descriptionOverflows = signal(false);
  readonly descriptionSectionId = OPENAPI_DESCRIPTION_SECTION_ID;
  readonly descriptionOperationId = OPENAPI_DESCRIPTION_OPERATION_ID;
  readonly endpointSearch = signal('');
  readonly activeOperationId = signal<string | null>(null);
  readonly pathValues = signal<Record<string, string>>({});
  readonly queryValues = signal<Record<string, string>>({});
  readonly headerValues = signal<Record<string, string>>({});
  readonly body = signal('{\n  \n}');
  readonly isSending = signal(false);
  readonly tryItError = signal<string | null>(null);
  readonly tryItResponse = signal<TryItResponse | null>(null);
  readonly copied = signal(false);
  readonly selectedServerUrl = signal('');

  readonly view = computed<GraviteeSpecView | null>(() => {
    const page = this.pageSignal();
    if (!page?.content) {
      return null;
    }
    return parseGraviteeSpec(page.content);
  });

  readonly descriptionHtml = computed<SafeHtml | null>(() => {
    const description = this.view()?.description?.trim();
    if (!description) {
      return null;
    }
    const html = this.markdownService.render(description, this.configService.baseURL, '', []);
    return this.domSanitizer.bypassSecurityTrustHtml(html);
  });

  /** When true, portal nav lists operations; the in-page Endpoints sidebar is hidden. */
  readonly endpointsAsSubmenu = computed(() => {
    const configuration = this.pageSignal()?.configuration as
      | (Page['configuration'] & { showEndpointsAsSubmenu?: boolean })
      | undefined;
    return configuration?.show_endpoints_as_submenu === true || configuration?.showEndpointsAsSubmenu === true;
  });

  readonly activeOperation = computed<GraviteeOperation | null>(() => {
    const spec = this.view();
    if (!spec?.operations.length) {
      return null;
    }
    if (isOpenApiDescriptionOperationId(this.activeOperationId())) {
      return null;
    }
    const matched = spec.operations.find(operation => operation.id === this.activeOperationId());
    if (matched) {
      return matched;
    }
    // Submenu mode: wait for a nav selection instead of defaulting to the first operation.
    if (this.endpointsAsSubmenu()) {
      return null;
    }
    return spec.operations[0];
  });

  /**
   * Always render every operation so scrolling past one endpoint reveals the next
   * (Redoc-style continuous document). Nav selection only scrolls/highlights.
   */
  readonly displayedOperations = computed<GraviteeOperation[]>(() => this.view()?.operations ?? []);

  readonly filteredOperationsByTag = computed(() => {
    const spec = this.view();
    if (!spec) {
      return [];
    }

    const query = this.endpointSearch().trim().toLowerCase();
    if (!query) {
      return spec.operationsByTag;
    }

    return spec.operationsByTag
      .map(group => ({
        tag: group.tag,
        operations: group.operations.filter(operation => {
          const haystack = [operation.summary, operation.path, operation.method, operation.tag, operation.id]
            .join(' ')
            .toLowerCase();
          return haystack.includes(query);
        }),
      }))
      .filter(group => group.operations.length > 0);
  });

  readonly configuredTryItUrl = computed(() => this.pageSignal()?.configuration?.try_it_url?.trim() ?? '');

  readonly serverUrl = computed(() => {
    const override = this.configuredTryItUrl();
    if (override) {
      return override;
    }
    const selected = this.selectedServerUrl().trim();
    if (selected) {
      return selected;
    }
    return this.view()?.servers[0] ?? '';
  });

  readonly requestUrl = computed(() => {
    const operation = this.activeOperation();
    if (!operation) {
      return '';
    }
    return buildRequestUrl(operation, this.serverUrl(), this.pathValues(), this.queryValues());
  });

  readonly codeSample = computed(() => {
    const operation = this.activeOperation();
    if (!operation) {
      return '';
    }
    const url = this.requestUrl() || `${this.serverUrl()}${operation.path}`;
    const method = operation.method;
    const headers = Object.entries(this.headerValues())
      .filter(([, value]) => value)
      .map(([name, value]) => `  -H '${name}: ${value}'`)
      .join(' \\\n');
    const body = operation.hasRequestBody && this.body().trim() ? `  -d '${this.body().replace(/'/g, `'\\''`)}'` : '';
    return [`curl -X ${method} '${url}'`, headers, body].filter(Boolean).join(' \\\n');
  });

  constructor() {
    effect(
      () => {
        const spec = this.view();
        if (!spec?.operations.length) {
          this.activeOperationId.set(null);
          return;
        }
        if (!this.selectedServerUrl() && spec.servers[0]) {
          this.selectedServerUrl.set(spec.servers[0]);
        }
        if (this.endpointsAsSubmenu()) {
          const selectedId = this.selectedOperationIdSignal();
          if (isOpenApiDescriptionOperationId(selectedId)) {
            if (this.activeOperationId() !== OPENAPI_DESCRIPTION_OPERATION_ID) {
              this.activateDescription({ notify: false });
            }
            return;
          }
          const selected = selectedId ? spec.operations.find(operation => operation.id === selectedId) : undefined;
          if (selected) {
            if (this.activeOperationId() !== selected.id) {
              this.applyOperationState(selected, { resetTryIt: true });
            }
          } else if (!this.activeOperationId()) {
            this.applyOperationState(spec.operations[0], { resetTryIt: true });
          }
          return;
        }
        const current = this.activeOperationId();
        if (!current || !spec.operations.some(operation => operation.id === current)) {
          this.applyOperationState(spec.operations[0], { resetTryIt: true });
        }
      },
      { allowSignalWrites: true },
    );

    afterNextRender(() => {
      this.setupHeaderOffsetObserver();
      this.setupScrollSpy();
      this.setupDescriptionOverflowObserver();
    });

    effect(() => {
      const hasDescription = Boolean(this.descriptionHtml());
      const operationIds = [
        hasDescription ? OPENAPI_DESCRIPTION_OPERATION_ID : '',
        ...this.displayedOperations().map(operation => operation.id),
      ].join('|');
      if (operationIds !== this.observedOperationIdsKey) {
        this.observedOperationIdsKey = operationIds;
        queueMicrotask(() => {
          this.setupHeaderOffsetObserver();
          this.setupScrollSpy();
        });
      }
    });

    effect(
      () => {
        // Re-measure when the OpenAPI description content changes.
        this.descriptionHtml();
        this.descriptionExpanded.set(false);
        queueMicrotask(() => this.setupDescriptionOverflowObserver());
      },
      { allowSignalWrites: true },
    );

    effect(
      () => {
        const operationId = this.selectedOperationIdSignal();
        const spec = this.view();
        if (!operationId || !spec) {
          return;
        }

        const isDescription = isOpenApiDescriptionOperationId(operationId);
        const isKnownOperation = spec.operations.some(operation => operation.id === operationId);
        if (!isDescription && !isKnownOperation) {
          return;
        }

        // Scroll-spy already activated this target and pushed the URL — don't yank scroll back.
        if (operationId === this.activeOperationId() && this.suppressNextSelectionScroll) {
          this.suppressNextSelectionScroll = false;
          return;
        }

        queueMicrotask(() => {
          if (isDescription) {
            this.selectDescription();
          } else {
            this.selectOperation(operationId);
          }
        });
      },
      { allowSignalWrites: true },
    );
  }

  ngOnDestroy(): void {
    this.teardownScrollSpy();
    this.headerResizeObserver?.disconnect();
    this.descriptionResizeObserver?.disconnect();
    if (this.clickScrollTimeoutId !== null) {
      window.clearTimeout(this.clickScrollTimeoutId);
    }
  }

  operationSectionId(operationId: string): string {
    return getOperationSectionId(operationId);
  }

  selectOperation(operationId: string): void {
    const spec = this.view();
    const operation = spec?.operations.find(item => item.id === operationId);
    if (!operation) {
      return;
    }

    this.beginClickScroll();
    this.applyOperationState(operation, { resetTryIt: true });

    // In submenu mode the operation section may mount on the next tick after selection.
    const docsRoot = this.docsRoot()?.nativeElement ?? this.host.nativeElement;
    const scrollToOperation = () => {
      const element = findOperationSectionElement(docsRoot, operationId);
      if (!element) {
        return;
      }
      scrollOperationSectionIntoView(element, getDocsScrollContainer(docsRoot));
    };
    requestAnimationFrame(() => {
      scrollToOperation();
      if (this.endpointsAsSubmenu()) {
        queueMicrotask(scrollToOperation);
      }
    });

    this.endClickScrollLater();
  }

  selectDescription(): void {
    if (!this.descriptionHtml()) {
      return;
    }

    this.beginClickScroll();
    this.activateDescription({ notify: false });

    const docsRoot = this.docsRoot()?.nativeElement ?? this.host.nativeElement;
    const scrollToDescription = () => {
      const element =
        (docsRoot.querySelector(`#${CSS.escape(OPENAPI_DESCRIPTION_SECTION_ID)}`) as HTMLElement | null) ??
        document.getElementById(OPENAPI_DESCRIPTION_SECTION_ID);
      if (!element) {
        return;
      }
      scrollOperationSectionIntoView(element, getDocsScrollContainer(docsRoot));
    };
    requestAnimationFrame(() => {
      scrollToDescription();
      queueMicrotask(scrollToDescription);
    });

    this.endClickScrollLater();
  }

  toggleDescription(): void {
    this.descriptionExpanded.update(expanded => !expanded);
    if (!this.descriptionExpanded()) {
      queueMicrotask(() => this.checkDescriptionOverflow());
    }
  }

  updateEndpointSearch(value: string): void {
    this.endpointSearch.set(value);
  }

  updatePathValue(name: string, value: string): void {
    this.pathValues.update(current => ({ ...current, [name]: value }));
  }

  updateQueryValue(name: string, value: string): void {
    this.queryValues.update(current => ({ ...current, [name]: value }));
  }

  updateHeaderValue(name: string, value: string): void {
    this.headerValues.update(current => ({ ...current, [name]: value }));
  }

  updateBody(value: string): void {
    this.body.set(value);
  }

  updateServer(value: string): void {
    this.selectedServerUrl.set(value);
  }

  downloadSpec(): void {
    const spec = this.view();
    if (!spec) {
      return;
    }
    downloadSpecContent(spec.rawContent, spec.title);
  }

  async copyRequestUrl(): Promise<void> {
    const url = this.requestUrl();
    if (!url) {
      return;
    }
    await navigator.clipboard.writeText(url);
    this.copied.set(true);
    setTimeout(() => this.copied.set(false), 2000);
  }

  async copyCodeSample(): Promise<void> {
    await navigator.clipboard.writeText(this.codeSample());
  }

  async sendRequest(): Promise<void> {
    const operation = this.activeOperation();
    if (!operation) {
      return;
    }

    this.isSending.set(true);
    this.tryItError.set(null);
    try {
      const url = this.requestUrl();
      const headers = new Headers(this.headerValues());
      if (operation.hasRequestBody && this.body().trim()) {
        headers.set('Content-Type', 'application/json');
      }

      const startedAt = performance.now();
      const response = await fetch(url, {
        method: operation.method,
        headers,
        body: ['GET', 'HEAD'].includes(operation.method) ? undefined : this.body() || undefined,
      });
      const durationMs = Math.round(performance.now() - startedAt);
      const text = await response.text();
      this.tryItResponse.set({
        status: response.status,
        statusText: response.statusText,
        durationMs,
        body: text || '(empty response)',
        ok: response.ok,
      });
    } catch (error) {
      this.tryItResponse.set(null);
      this.tryItError.set(error instanceof Error ? error.message : 'Request failed');
    } finally {
      this.isSending.set(false);
    }
  }

  parametersFor(operation: GraviteeOperation, location: string) {
    return operation.parameters.filter(parameter => parameter.in === location);
  }

  /** Flatten root object schemas to property rows (Redoc-style); keep wrappers for arrays/unions. */
  schemaNodes(schema: GraviteeSchemaNode | undefined): GraviteeSchemaNode[] {
    if (!schema) {
      return [];
    }
    const isArrayOrUnion =
      schema.type.startsWith('array') || schema.type === 'oneOf' || schema.type === 'anyOf';
    if (!isArrayOrUnion && schema.children?.length) {
      return schema.children;
    }
    return [schema];
  }

  /** Selected response status tab per operation id. */
  private readonly selectedResponseStatusByOperation = signal<ReadonlyMap<string, string>>(new Map());
  readonly showResponseSchema = signal(false);

  selectedResponse(operation: GraviteeOperation) {
    const selectedStatus = this.selectedResponseStatusByOperation().get(operation.id);
    return operation.responses.find(response => response.status === selectedStatus) ?? operation.responses[0];
  }

  selectResponseStatus(operationId: string, status: string): void {
    const next = new Map(this.selectedResponseStatusByOperation());
    next.set(operationId, status);
    this.selectedResponseStatusByOperation.set(next);
    this.showResponseSchema.set(false);
  }

  isResponseStatusSelected(operation: GraviteeOperation, status: string): boolean {
    return this.selectedResponse(operation)?.status === status;
  }

  responseHasSchema(response: { schema?: GraviteeSchemaNode } | undefined): boolean {
    return this.schemaNodes(response?.schema).length > 0;
  }

  toggleShowResponseSchema(): void {
    this.showResponseSchema.update(value => !value);
  }

  private beginClickScroll(): void {
    if (this.clickScrollTimeoutId !== null) {
      window.clearTimeout(this.clickScrollTimeoutId);
    }
    this.isClickScrolling = true;
  }

  private endClickScrollLater(): void {
    this.clickScrollTimeoutId = window.setTimeout(() => {
      this.isClickScrolling = false;
      this.clickScrollTimeoutId = null;
    }, CLICK_SCROLL_LOCK_MS);
  }

  private activateDescription(options: { notify: boolean }): void {
    const alreadyActive = this.activeOperationId() === OPENAPI_DESCRIPTION_OPERATION_ID;
    if (!alreadyActive) {
      this.showResponseSchema.set(false);
    }
    this.activeOperationId.set(OPENAPI_DESCRIPTION_OPERATION_ID);
    this.descriptionExpanded.set(true);
    this.tryItError.set(null);
    this.tryItResponse.set(null);

    if (!alreadyActive && options.notify && this.endpointsAsSubmenu()) {
      this.suppressNextSelectionScroll = true;
      this.activeOperationChange.emit(OPENAPI_DESCRIPTION_OPERATION_ID);
    }
  }

  private applyOperationState(
    operation: GraviteeOperation,
    options: { resetTryIt: boolean; notify?: boolean },
  ): void {
    const alreadyActive = this.activeOperationId() === operation.id;
    if (!alreadyActive) {
      this.showResponseSchema.set(false);
    }
    this.activeOperationId.set(operation.id);

    if (!alreadyActive && options.notify && this.endpointsAsSubmenu()) {
      this.suppressNextSelectionScroll = true;
      this.activeOperationChange.emit(operation.id);
    }

    if (!options.resetTryIt && alreadyActive) {
      return;
    }

    this.tryItError.set(null);
    this.tryItResponse.set(null);
    this.copied.set(false);

    const nextPath: Record<string, string> = {};
    const nextQuery: Record<string, string> = {};
    const nextHeader: Record<string, string> = {};
    operation.parameters.forEach(parameter => {
      const value = parameter.defaultValue ?? '';
      if (parameter.in === 'path') {
        nextPath[parameter.name] = value;
      } else if (parameter.in === 'query') {
        nextQuery[parameter.name] = value;
      } else if (parameter.in === 'header') {
        nextHeader[parameter.name] = value;
      }
    });
    this.pathValues.set(nextPath);
    this.queryValues.set(nextQuery);
    this.headerValues.set(nextHeader);
    this.body.set(operation.hasRequestBody ? operation.requestBody?.example || '{\n  \n}' : '');
  }

  private setupDescriptionOverflowObserver(): void {
    this.descriptionResizeObserver?.disconnect();
    const element = this.descriptionContent()?.nativeElement;
    if (!element) {
      this.descriptionOverflows.set(false);
      return;
    }

    this.checkDescriptionOverflow();
    if (typeof ResizeObserver === 'undefined') {
      return;
    }

    this.descriptionResizeObserver = new ResizeObserver(() => {
      this.ngZone.run(() => this.checkDescriptionOverflow());
    });
    this.descriptionResizeObserver.observe(element);
  }

  private checkDescriptionOverflow(): void {
    if (this.descriptionExpanded()) {
      return;
    }

    const element = this.descriptionContent()?.nativeElement;
    if (!element) {
      this.descriptionOverflows.set(false);
      return;
    }

    this.descriptionOverflows.set(element.scrollHeight > element.clientHeight + 1);
  }

  private setupHeaderOffsetObserver(): void {
    const docsRoot = this.docsRoot()?.nativeElement;
    const header = this.docsHeader()?.nativeElement;
    if (!docsRoot || !header) {
      return;
    }

    const updateOffset = () => {
      docsRoot.style.setProperty('--docs-sticky-header-offset', `${header.offsetHeight}px`);
    };
    updateOffset();
    this.headerResizeObserver?.disconnect();
    this.headerResizeObserver = new ResizeObserver(updateOffset);
    this.headerResizeObserver.observe(header);
  }

  private setupScrollSpy(): void {
    this.teardownScrollSpy();

    const docsRoot = this.docsRoot()?.nativeElement;
    const operations = this.view()?.operations ?? [];
    if (!docsRoot || operations.length === 0) {
      return;
    }

    const scrollContainer = getDocsScrollContainer(docsRoot);
    const headerOffset = getDocsStickyHeaderOffset(docsRoot);

    this.intersectionObserver = new IntersectionObserver(
      entries => {
        this.ngZone.run(() => {
          for (const entry of entries) {
            const operationId = entry.target.getAttribute('data-operation-id');
            if (!operationId) {
              continue;
            }
            if (entry.isIntersecting) {
              this.visibleSections.set(operationId, entry);
            } else {
              this.visibleSections.delete(operationId);
            }
          }

          if (this.isClickScrolling) {
            return;
          }

          const sorted = [...this.visibleSections.entries()].sort(
            (left, right) => left[1].boundingClientRect.top - right[1].boundingClientRect.top,
          );
          const nextId = sorted[0]?.[0];
          if (!nextId || nextId === this.activeOperationId()) {
            return;
          }

          if (isOpenApiDescriptionOperationId(nextId)) {
            this.activateDescription({ notify: true });
            return;
          }

          const nextOperation = operations.find(operation => operation.id === nextId);
          if (nextOperation) {
            this.applyOperationState(nextOperation, { resetTryIt: true, notify: true });
          }
        });
      },
      {
        root: scrollContainer,
        rootMargin: `-${Math.max(headerOffset, 1)}px 0px -55% 0px`,
        threshold: [0, 0.1, 0.25, 0.5, 0.75, 1],
      },
    );

    const descriptionElement = docsRoot.querySelector(
      `#${CSS.escape(OPENAPI_DESCRIPTION_SECTION_ID)}`,
    ) as HTMLElement | null;
    if (descriptionElement) {
      this.intersectionObserver.observe(descriptionElement);
    }

    for (const operation of this.displayedOperations()) {
      const element = findOperationSectionElement(docsRoot, operation.id);
      if (element) {
        this.intersectionObserver.observe(element);
      }
    }
  }

  private teardownScrollSpy(): void {
    this.intersectionObserver?.disconnect();
    this.intersectionObserver = undefined;
    this.visibleSections.clear();
  }
}
