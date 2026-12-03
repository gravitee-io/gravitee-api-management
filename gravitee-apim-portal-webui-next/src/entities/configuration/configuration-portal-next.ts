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
export class ConfigurationPortalNext {
  siteTitle?: string;
  access?: {
    enabled?: boolean;
  };
  mtls?: {
    enabled?: boolean;
  };
  banner?: {
    enabled?: boolean;
    title?: string;
    subtitle?: string;
    primaryButton?: BannerButton;
    secondaryButton?: BannerButton;
  };
  catalog?: {
    viewMode?: 'TABS' | 'CATEGORIES';
    /** Full catalog page GMD (gmd-category-list, gmd-api-catalog, …). */
    pageContent?: string;
    cardTemplate?: string;
    published?: { enabled?: boolean };
    topContent?: string;
    bottomContent?: string;
    categoryFilter?: { enabled?: boolean; label?: string };
    cardsView?: { enabled?: boolean; label?: string };
    listView?: { enabled?: boolean; label?: string };
    defaultDisplayMode?: 'grid' | 'list' | string;
    listColumns?: string;
    tile?: PortalCatalogTileSettings;
  };
  analytics?: {
    enabled?: boolean;
  };
  applications?: {
    membership?: {
      enabled?: boolean;
      transferOwnership?: { enabled?: boolean };
      invitations?: { enabled?: boolean };
    };
  };
}

export interface PortalCatalogTileSettings {
  name?: { enabled?: boolean };
  type?: { enabled?: boolean };
  image?: { enabled?: boolean };
  version?: { enabled?: boolean };
  description?: { enabled?: boolean };
  status?: { enabled?: boolean };
  owner?: { enabled?: boolean };
}

export interface CatalogTileVisibility {
  name: boolean;
  type: boolean;
  image: boolean;
  version: boolean;
  description: boolean;
  status: boolean;
  owner: boolean;
}

/** Missing flags stay visible so existing portals keep the current tile until a setting is saved. */
export function catalogTileVisibility(tile?: PortalCatalogTileSettings): CatalogTileVisibility {
  const shown = (field?: { enabled?: boolean }) => field?.enabled !== false;
  return {
    name: shown(tile?.name),
    type: shown(tile?.type),
    image: shown(tile?.image),
    version: shown(tile?.version),
    description: shown(tile?.description),
    status: shown(tile?.status),
    owner: shown(tile?.owner),
  };
}

export interface BannerButton {
  enabled?: boolean;
  label?: string;
  target?: string;
  type?: string;
  visibility?: string;
}
