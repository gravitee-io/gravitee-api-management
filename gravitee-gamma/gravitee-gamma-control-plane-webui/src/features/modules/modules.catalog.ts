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
import type { GammaModule } from './modules.types';

interface ModuleProduct {
    /** Must match `plugin.properties#id` of the corresponding Gamma module (`gravitee-gamma-module-<id>`). */
    readonly id: string;
    readonly label: string;
    /** One line for the app switcher; the Home page card carries its own, longer description. */
    readonly tagline: string;
}

interface CatalogProduct extends ModuleProduct {
    /** Where the app switcher sends an organization that does not have the product: its overview page, once it has one. */
    readonly overviewUrl?: string;
}

/** Where the app switcher sends an organization for a product that has no overview page of its own yet. */
const FALLBACK_OVERVIEW_URL = 'https://www.gravitee.io';

/** A product the app switcher offers to an organization that does not have it, on its overview page. */
export interface OfferedProduct {
    readonly id: string;
    readonly label: string;
    readonly tagline: string;
    readonly overviewUrl: string;
}

/** Module id for AI Gateway, which an organization can have alone, on a plan of its own. */
export const AI_GATEWAY_MODULE_ID = 'aihub' as const;

/** Module id for the Developer Portals module. Portal editor in classic console is used until Gamma owns the editor. */
export const PORTALS_MODULE_ID = 'portals' as const;

/**
 * Gravitee products, in the order the app switcher and the home page present them: AI Gateway, then the products of the
 * gravitee.io Platform menu, in its order, then the other modules.
 * `GET /organizations/{orgId}/modules` returns modules in plugin-registry (hash) order, so the UI owns the order.
 */
export const MODULE_CATALOG = [
    { id: AI_GATEWAY_MODULE_ID, label: 'AI Gateway', tagline: 'One endpoint for models and MCP tools, with access and budgets' },
    {
        id: 'aim',
        label: 'Agent Management',
        tagline: 'Govern AI agents, MCPs, and LLMs',
        overviewUrl:
            'https://www.gravitee.io/platform/ai-agent-management?utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product&utm_content=agent-management',
    },
    {
        id: 'apim',
        label: 'API Management',
        tagline: 'Design, deploy, and govern HTTP APIs',
        overviewUrl:
            'https://www.gravitee.io/platform/api-management?utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product&utm_content=apim',
    },
    {
        id: 'esm',
        label: 'Event Stream Management',
        tagline: 'Manage Kafka and MQTT services, clusters, and event mesh',
        overviewUrl:
            'https://www.gravitee.io/platform/kafka-gateway?utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product&utm_content=kafkagateway',
    },
    {
        id: 'authz',
        label: 'Authorization Management',
        tagline: 'Fine-grained authorization policies',
        overviewUrl:
            'https://www.gravitee.io/platform/authorization-management?utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product&utm_content=auth-management',
    },
    { id: PORTALS_MODULE_ID, label: 'Developer Portals', tagline: 'Design and manage developer portal experiences' },
    {
        id: 'edge',
        label: 'Edge Management',
        tagline: 'Monitor and manage Edge Daemons',
        overviewUrl: 'https://documentation.gravitee.io/edge-management/get-started/edge-management-overview',
    },
    { id: 'platform', label: 'Platform Management', tagline: 'Apps, subscriptions, and usage' },
] as const satisfies readonly CatalogProduct[];

export type ModuleId = (typeof MODULE_CATALOG)[number]['id'];

/**
 * Gravitee products that have no Gamma module, so no organization has them in the console: the app switcher offers them
 * along with the catalog products an organization does not have. They are not in the catalog, which lists modules.
 */
export const PRODUCTS_WITHOUT_MODULE = [
    {
        id: 'iam',
        label: 'Identity and Access Management',
        tagline: 'Sign-in and access for people and AI agents',
        overviewUrl:
            'https://www.gravitee.io/platform/ai-identity-access-management?utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product&utm_content=iam',
    },
] as const satisfies readonly OfferedProduct[];

export type ProductWithoutModuleId = (typeof PRODUCTS_WITHOUT_MODULE)[number]['id'];

/**
 * Account Management manages the account the environments belong to, so it is not one of the products: the app switcher
 * pins it in place of Home and the home page has no card for it.
 */
export const ACCOUNT_MANAGEMENT = {
    id: 'account',
    label: 'Account Management',
    tagline: 'Organizations, environments, and installations',
} as const satisfies ModuleProduct;

const CATALOG_POSITION = new Map<string, number>(MODULE_CATALOG.map((product, index) => [product.id, index]));

export function findModuleProduct(moduleId: string): ModuleProduct | undefined {
    return moduleId === ACCOUNT_MANAGEMENT.id ? ACCOUNT_MANAGEMENT : MODULE_CATALOG.find(product => product.id === moduleId);
}

function toOfferedProduct({ id, label, tagline, overviewUrl }: CatalogProduct): OfferedProduct {
    return { id, label, tagline, overviewUrl: overviewUrl ?? FALLBACK_OVERVIEW_URL };
}

/**
 * The products to offer an organization that has the listed modules: the catalog products it does not have, in catalog
 * order, then the products with no module. None when it has every catalog product, so that the products with no module
 * alone never split the app switcher into sections.
 */
export function findProductsToOffer(modules: readonly Pick<GammaModule, 'id'>[]): OfferedProduct[] {
    const listed = new Set(modules.map(module => module.id));
    const missing = MODULE_CATALOG.filter(product => !listed.has(product.id));
    return missing.length > 0 ? [...missing.map(toOfferedProduct), ...PRODUCTS_WITHOUT_MODULE] : [];
}

/** The products to offer an organization that has AI Gateway alone: those it does not have, with an overview page of their own. */
export function findProductsToOfferWithAiGateway(modules: readonly Pick<GammaModule, 'id'>[]): OfferedProduct[] {
    const listed = new Set(modules.map(module => module.id));
    return MODULE_CATALOG.filter(product => 'overviewUrl' in product && !listed.has(product.id)).map(toOfferedProduct);
}

/**
 * The overview URL with its `utm_source` replaced by `source`, so that a click is credited to the app it comes from; a URL
 * without one, which carries no tracking tags, is returned as it is.
 */
export function replaceUtmSource(overviewUrl: string, source: string): string {
    const url = new URL(overviewUrl);
    if (!url.searchParams.has('utm_source')) {
        return overviewUrl;
    }
    url.searchParams.set('utm_source', source);
    // URLSearchParams writes a space as '+' (and a '+' as '%2B'): keep the '%20' of the other tags as given.
    url.search = url.searchParams.toString().replaceAll('+', '%20');
    return url.href;
}

/** Modules missing from the catalog go last, by id, so a newly deployed module stays reachable at a stable position. */
export function orderByCatalog(modules: readonly GammaModule[]): GammaModule[] {
    const position = (moduleId: string) => CATALOG_POSITION.get(moduleId) ?? MODULE_CATALOG.length;
    return [...modules].sort((a, b) => position(a.id) - position(b.id) || a.id.localeCompare(b.id));
}

export function getModuleLabel(moduleId: string, fallbackName?: string): string {
    return findModuleProduct(moduleId)?.label ?? fallbackName ?? moduleId;
}
