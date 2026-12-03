/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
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
import { BrandedSender } from '../brandedSender';

/**
 * TODO: to complete, contains only one part used in the Ui console
 */
export interface PortalSettings extends PortalConfiguration {
  cors?: PortalSettingsCors;
}

export interface PortalConfiguration {
  portal?: PortalSettingsPortal;
  metadata?: PortalSettingsMetadata;
  application?: PortalSettingsApplication;
  apiScore?: PortalSettingsApiScore;
  apiQualityMetrics?: PortalSettingsApiQualityMetrics;
  apiReview?: PortalSettingsApiReview;
  kafkaPortRouting?: PortalSettingsKafkaPortRouting;
  authentication?: PortalSettingsAuthentication;
  company?: PortalSettingsCompany;
  plan?: PortalSettingsPlan;
  api?: PortalSettingsApi;
  apiProduct?: PortalSettingsApiProduct;
  dashboards?: PortalSettingsDashboards;
  scheduler?: PortalSettingsScheduler;
  documentation?: PortalSettingsDocumentation;
  openAPIDocViewer?: PortalSettingsOpenAPIDocViewer;
  email?: PortalSettingsEmail;
  portalNext?: PortalSettingsPortalNext;
  accessPoints?: PortalAccessPoints;
  logging?: PortalSettingsLogging;
}

export type PortalSettingsMetadata = Record<string, string[]>;

export interface PortalSettingsApplication {
  registration: {
    enabled: boolean;
  };
  types?: {
    simple: {
      enabled: boolean;
    };
    browser: {
      enabled: boolean;
    };
    web: {
      enabled: boolean;
    };
    native: {
      enabled: boolean;
    };
    backend_to_backend: {
      enabled: boolean;
    };
  };
}

export interface PortalSettingsPortal {
  analytics?: {
    enabled: boolean;
    trackingId?: string;
  };
  apikeyHeader?: string;
  apis?: {
    tilesMode: {
      enabled: boolean;
    };
    documentationOnlyMode: {
      enabled: boolean;
    };
    categoryMode: {
      enabled: boolean;
    };
    apiHeaderShowTags: {
      enabled: boolean;
    };
    apiHeaderShowCategories: {
      enabled: boolean;
    };
    promotedApiMode?: {
      enabled: boolean;
    };
  };
  entrypoint?: string;
  kafkaDomain?: string;
  kafkaPort?: number;
  kafkaSaslMechanisms?: string[];
  rating?: {
    enabled: boolean;
    comment: {
      mandatory: boolean;
    };
  };
  support?: {
    enabled: boolean;
  };
  tcpPort?: number;
  uploadMedia?: {
    enabled: boolean;
    maxSizeInOctet: number;
  };
  userCreation?: {
    enabled: boolean;
    automaticValidation: {
      enabled: boolean;
    };
  };
  url?: string;
  homepageTitle?: string;
}

export interface PortalSettingsApiQualityMetrics {
  enabled: boolean;
  functionalDocumentationWeight: number;
  technicalDocumentationWeight: number;
  descriptionWeight: number;
  descriptionMinLength: number;
  logoWeight: number;
  categoriesWeight: number;
  labelsWeight: number;
  healthcheckWeight: number;
}

export interface PortalSettingsApiScore {
  enabled: boolean;
}

export interface PortalSettingsApiReview {
  enabled: boolean;
}

export interface PortalSettingsKafkaPortRouting {
  enabled: boolean;
}

export interface PortalSettingsAuthentication {
  forceLogin?: {
    enabled: boolean;
  };
  localLogin?: {
    enabled: boolean;
  };
}

export interface PortalSettingsCompany {
  name: string;
}

export interface PortalSettingsPlan {
  security: {
    keyless: {
      enabled: boolean;
    };
    apikey: {
      enabled: boolean;
    };
    customApiKey: {
      enabled: boolean;
    };
    customApiKeyReuse: {
      enabled: boolean;
    };
    sharedApiKey: {
      enabled: boolean;
    };
    oauth2: {
      enabled: boolean;
    };
    jwt: {
      enabled: boolean;
    };
    push: {
      enabled: boolean;
    };
    mtls: {
      enabled: boolean;
    };
  };
}

export interface PortalSettingsApi {
  labelsDictionary: string[];
  primaryOwnerMode: string;
}

export interface PortalSettingsApiProduct {
  primaryOwnerMode?: string;
}

export interface PortalSettingsDashboards {
  apiStatus: {
    enabled: boolean;
  };
}

export interface PortalSettingsScheduler {
  tasks: number;
  notifications: string;
}

export interface PortalSettingsDocumentation {
  url: string;
  pageNotFoundMessage: string;
}

export interface PortalSettingsEmail {
  enabled: boolean;
  host: string;
  port: number;
  username: string;
  password: string;
  protocol: string;
  subject: string;
  from: string;
  brandedSenders?: BrandedSender[];
  // True (Environment scope only) when the branded senders shown are inherited from the Organization, i.e. no
  // Environment-level override is set and no valid system value is in effect. Does not imply the Organization has a
  // non-empty configuration.
  brandedSendersInherited?: boolean;
  properties: {
    auth: boolean;
    startTlsEnable: boolean;
    sslTrust: string;
  };
}

export interface PortalSettingsCors {
  allowOrigin: string[];
  allowMethods: string[];
  allowHeaders: string[];
  exposedHeaders: string[];
  maxAge: number;
}

export interface PortalSettingsOpenAPIDocViewer {
  openAPIDocType: {
    swagger: {
      enabled: boolean;
    };
    redoc: {
      enabled: boolean;
    };
    gravitee: {
      enabled: boolean;
    };
    scalar: {
      enabled: boolean;
    };
    rapidoc: {
      enabled: boolean;
    };
    stoplight: {
      enabled: boolean;
    };
    defaultType: 'Swagger' | 'Redoc' | 'Gravitee' | 'Scalar' | 'RapiDoc' | 'Stoplight';
  };
}
export interface PortalSettingsPortalNext {
  access: {
    enabled: boolean;
  };
  mtls?: {
    enabled?: boolean;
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
  banner?: {
    title?: string;
    subtitle?: string;
    enabled?: boolean;
    primaryButton?: BannerButton;
    secondaryButton?: BannerButton;
  };
  catalog?: {
    viewMode?: string;
    fuzzySearch?: { enabled?: boolean };
    /** Full catalog page GMD using gmd-category-list / gmd-api-catalog / gmd-api-card. */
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

export interface BannerButton {
  enabled?: boolean;
  label?: string;
  target?: string;
  type?: 'EXTERNAL';
  visibility?: 'PUBLIC' | 'PRIVATE';
}

export interface PortalAccessPoints {
  kafkaDomains?: string[];
}

export interface PortalSettingsLogging {
  maxDurationMillis?: number;
  audit?: {
    enabled?: boolean;
    trail?: {
      enabled: boolean;
    };
  };
  user?: {
    displayed?: boolean;
  };
  messageSampling?: {
    probabilistic?: {
      default: number;
      limit: number;
    };
    count?: {
      default: number;
      limit: number;
    };
    temporal?: {
      default: string;
      limit: string;
    };
    windowedCount?: {
      default: string;
      limit: string;
    };
  };
}
