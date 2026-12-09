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
import {
    GioAgentManagementIcon,
    GioApiManagementIcon,
    GioAuthorizationIcon,
    GioDeveloperPortalIcon,
    GioEdgeManagementIcon,
    GioEventApiManagementIcon,
    GioHomeIcon,
    GioIamIcon,
    GioPlatformIcon,
    GioProductizeIcon,
} from '@gravitee/graphene-core/icons';
import type { LucideIcon } from '@gravitee/graphene-core/icons';

import { AiHubIcon } from './AiHubIcon';
import type { ModuleId, ProductWithoutModuleId } from './modules.catalog';

/**
 * Canonical mapping from module id to its product icon.
 * Shared by the app switcher (ShellLayout) and the home page cards.
 */
export const HOME_ICON = GioHomeIcon;

/** Every catalog product must have an icon; lookups by an arbitrary module id may miss. */
export const MODULE_ICONS: Record<ModuleId, LucideIcon> & Partial<Record<string, LucideIcon>> = {
    aihub: AiHubIcon,
    aim: GioAgentManagementIcon,
    apim: GioApiManagementIcon,
    platform: GioPlatformIcon,
    portals: GioDeveloperPortalIcon,
    authz: GioAuthorizationIcon,
    esm: GioEventApiManagementIcon,
    edge: GioEdgeManagementIcon,
    account: GioProductizeIcon,
};

/** Every product with no module must have an icon too: the app switcher offers them. */
export const PRODUCT_WITHOUT_MODULE_ICONS: Record<ProductWithoutModuleId, LucideIcon> & Partial<Record<string, LucideIcon>> = {
    iam: GioIamIcon,
};
