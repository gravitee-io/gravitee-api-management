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
import type {
    HumanApproval,
    PromotionReviewData,
    TaskArea,
    TaskCategory,
    TaskEntity,
    TaskIconKey,
    TaskMetadata,
    TaskType,
    TaskView,
} from './tasks.types';

const CATEGORY_BY_TYPE: Record<TaskType, TaskCategory> = {
    SUBSCRIPTION_APPROVAL: 'SUBSCRIPTION',
    IN_REVIEW: 'API_REVIEW',
    REQUEST_FOR_CHANGES: 'CHANGES_REQUESTED',
    USER_REGISTRATION_APPROVAL: 'USER_REGISTRATION',
    PROMOTION_APPROVAL: 'API_PROMOTION',
    HUMAN_APPROVAL: 'HUMAN_APPROVAL',
};

const ICON_BY_TYPE: Record<TaskType, TaskIconKey> = {
    SUBSCRIPTION_APPROVAL: 'subscription',
    IN_REVIEW: 'review',
    REQUEST_FOR_CHANGES: 'changes',
    USER_REGISTRATION_APPROVAL: 'registration',
    PROMOTION_APPROVAL: 'promotion',
    HUMAN_APPROVAL: 'approval',
};

const CATEGORY_LABEL: Record<TaskCategory, string> = {
    SUBSCRIPTION: 'Subscription Approval',
    API_REVIEW: 'API Review',
    CHANGES_REQUESTED: 'Changes Requested',
    USER_REGISTRATION: 'User Registration',
    API_PROMOTION: 'API Promotion',
    HUMAN_APPROVAL: 'Human Approval',
};

const ACTION_LABEL: Record<TaskType, string> = {
    SUBSCRIPTION_APPROVAL: 'Validate subscription',
    IN_REVIEW: 'Review API',
    REQUEST_FOR_CHANGES: 'Address feedback',
    USER_REGISTRATION_APPROVAL: 'Validate user',
    PROMOTION_APPROVAL: 'Review promotion',
    HUMAN_APPROVAL: 'Review approval',
};

type ConsumerLevel = 'detail' | 'list' | 'none';

interface ApiTypeConfig {
    readonly area: TaskArea;
    readonly moduleId: string;
    /**
     * `consumersSegment` is the path segment the owning module serves its subscriptions under: `apim`
     * and `aim` say `consumers`, `esm` says `subscriptions` for its list and `consumers/subscriptions` for
     * a subscription. Defaults to `consumers`.
     */
    readonly route?: { readonly section: string; readonly consumers: ConsumerLevel; readonly consumersSegment?: string };
}

const API_MANAGEMENT_AREA: TaskArea = { key: 'apim', label: 'API Management' };

/** Mirrors `OPEN_REVIEW_SEARCH_PARAM` in the apim module's `ApiDetailLayout`. */
const OPEN_REVIEW_SEARCH_PARAM = 'review';
const USERS_AREA: TaskArea = { key: 'users', label: 'Users' };

const EVENT_STREAM_AREA: TaskArea = { key: 'esm', label: 'Event Stream Management' };

const AGENT_MANAGEMENT_AREA: TaskArea = { key: 'aim', label: 'Agent Management' };

/**
 * `message` and `native` APIs are served by the `esm` module, not by `apim`: sending them to
 * `apim/apis/{id}` renders a Message API as an HTTP proxy and offers screens it does not have. Their
 * subscription tasks land on the list; MQTT ones open the subscription (see `NATIVE_MQTT_CONFIG`).
 */
const API_TYPE_CONFIG: Record<string, ApiTypeConfig> = {
    proxy: { area: API_MANAGEMENT_AREA, moduleId: 'apim', route: { section: 'apis', consumers: 'detail' } },
    message: {
        area: EVENT_STREAM_AREA,
        moduleId: 'esm',
        route: { section: 'message-apis', consumers: 'list', consumersSegment: 'subscriptions' },
    },
    'mcp-proxy': { area: { key: 'mcp', label: 'MCP' }, moduleId: 'aim', route: { section: 'mcp-proxy', consumers: 'detail' } },
    'llm-proxy': { area: { key: 'llm', label: 'LLM' }, moduleId: 'aim', route: { section: 'llm-proxy', consumers: 'detail' } },
    'a2a-proxy': { area: { key: 'ai', label: 'AI Agent' }, moduleId: 'aim', route: { section: 'agent-runtime', consumers: 'none' } },
    native: {
        area: { key: 'kafka', label: 'Kafka' },
        moduleId: 'esm',
        route: { section: 'kafka-apis', consumers: 'list', consumersSegment: 'subscriptions' },
    },
};

/** A native API runs a single protocol; the task metadata gives it as `listenerType`. Kafka when it is missing (older servers). */
const NATIVE_MQTT_CONFIG: ApiTypeConfig = {
    area: { key: 'mqtt', label: 'MQTT' },
    moduleId: 'esm',
    route: { section: 'mqtt-apis', consumers: 'detail', consumersSegment: 'consumers/subscriptions' },
};

const DEFAULT_CONFIG: ApiTypeConfig = { area: API_MANAGEMENT_AREA, moduleId: 'apim', route: { section: 'apis', consumers: 'detail' } };

const API_PRODUCT_CONFIG: ApiTypeConfig = {
    area: API_MANAGEMENT_AREA,
    moduleId: 'apim',
    route: { section: 'api-products', consumers: 'detail' },
};

function configFor(apiType: string | undefined, referenceType: string | undefined, listenerType?: string): ApiTypeConfig {
    if (referenceType === 'API_PRODUCT') {
        return API_PRODUCT_CONFIG;
    }
    if (apiType === 'native' && listenerType === 'MQTT') {
        return NATIVE_MQTT_CONFIG;
    }
    return (apiType ? API_TYPE_CONFIG[apiType] : undefined) ?? DEFAULT_CONFIG;
}

export type TaskSortOrder = 'newest' | 'oldest';

const EMPTY_COUNTS: Record<TaskCategory, number> = {
    SUBSCRIPTION: 0,
    API_REVIEW: 0,
    CHANGES_REQUESTED: 0,
    USER_REGISTRATION: 0,
    API_PROMOTION: 0,
    HUMAN_APPROVAL: 0,
};

export function categoryOf(type: TaskType): TaskCategory {
    return CATEGORY_BY_TYPE[type];
}

/** Pulls the typed review fields out of a `PROMOTION_APPROVAL` task's untyped `data` bag. */
export function promotionDataOf(entity: TaskEntity): PromotionReviewData | undefined {
    if (entity.type !== 'PROMOTION_APPROVAL') {
        return undefined;
    }
    const { data } = entity;
    const promotionId = str(data.promotionId);
    const apiName = str(data.apiName);
    const sourceEnvironmentName = str(data.sourceEnvironmentName);
    const targetEnvironmentName = str(data.targetEnvironmentName);
    if (!promotionId || !apiName || !sourceEnvironmentName || !targetEnvironmentName) {
        return undefined;
    }
    return {
        promotionId,
        apiName,
        sourceEnvironmentName,
        targetEnvironmentName,
        targetApiId: str(data.targetApiId),
        isApiUpdate: data.isApiUpdate === true,
        authorDisplayName: str(data.authorDisplayName) ?? 'Unknown requester',
        authorEmail: str(data.authorEmail),
        authorPicture: str(data.authorPicture),
    };
}

export function countByCategory(tasks: readonly TaskView[]): Record<TaskCategory, number> {
    const counts = { ...EMPTY_COUNTS };
    for (const task of tasks) {
        counts[task.category] += 1;
    }
    return counts;
}

export function sortTasks(tasks: readonly TaskView[], order: TaskSortOrder): TaskView[] {
    return [...tasks].sort((a, b) => (order === 'newest' ? b.createdAt - a.createdAt : a.createdAt - b.createdAt));
}

export function resolveArea(apiType?: string | null, listenerType?: string | null): TaskArea {
    if (!apiType) {
        return API_MANAGEMENT_AREA;
    }
    return configFor(apiType, undefined, listenerType ?? undefined).area;
}

export function formatRelativeTime(createdAt: number, now: number = Date.now()): string {
    const seconds = Math.max(0, Math.round((now - createdAt) / 1000));
    if (seconds < 60) {
        return 'just now';
    }
    const minutes = Math.round(seconds / 60);
    if (minutes < 60) {
        return `${minutes} min ago`;
    }
    const hours = Math.round(minutes / 60);
    if (hours < 24) {
        return `${hours} hr ago`;
    }
    const days = Math.round(hours / 24);
    return `${days} day${days === 1 ? '' : 's'} ago`;
}

function str(value: unknown): string | undefined {
    return typeof value === 'string' && value.length > 0 ? value : undefined;
}

function metaField(metadata: TaskMetadata, id: string | undefined, field: string): string | undefined {
    if (!id) {
        return undefined;
    }
    return str(metadata[id]?.[field]);
}

function envPath(envHrid: string, ...segments: string[]): string {
    return ['/environments', envHrid, ...segments].join('/');
}

/** Mirrors the aim module's inbox route; `/:approvalId` under it opens an approval there, where it can be decided. */
export const AIM_MODULE_ID = 'aim';

export const HUMAN_APPROVALS_INBOX_ROUTE = `${AIM_MODULE_ID}/govern/hitl`;

export function humanApprovalsInboxPath(envHrid: string): string {
    return envPath(envHrid, HUMAN_APPROVALS_INBOX_ROUTE);
}

function moduleRoot(envHrid: string, moduleId: string): string {
    return `/environments/${envHrid}/${moduleId}`;
}

function resolveApiTarget(config: ApiTypeConfig, envHrid: string, refId: string | undefined): string {
    if (!config.route || !refId) {
        return moduleRoot(envHrid, config.moduleId);
    }
    return envPath(envHrid, config.moduleId, config.route.section, refId);
}

function resolveConsumerTarget(config: ApiTypeConfig, envHrid: string, refId: string | undefined, subscriptionId: string): string {
    if (!config.route || !refId) {
        return moduleRoot(envHrid, config.moduleId);
    }
    const { section, consumers, consumersSegment = 'consumers' } = config.route;
    if (consumers === 'detail' && subscriptionId) {
        return envPath(envHrid, config.moduleId, section, refId, consumersSegment, subscriptionId);
    }
    if (consumers === 'list') {
        return envPath(envHrid, config.moduleId, section, refId, consumersSegment);
    }
    return envPath(envHrid, config.moduleId, section, refId);
}

export type ResolveEnvHrid = (environmentId?: string) => string;

export function toTaskView(entity: TaskEntity, metadata: TaskMetadata, resolveEnvHrid: ResolveEnvHrid): TaskView {
    const { type, data } = entity;
    const category = categoryOf(type);
    const base = {
        type,
        category,
        categoryLabel: CATEGORY_LABEL[category],
        actionLabel: ACTION_LABEL[type],
        iconKey: ICON_BY_TYPE[type],
        createdAt: entity.created_at,
        entity,
    };

    switch (type) {
        case 'SUBSCRIPTION_APPROVAL': {
            const subscriptionId = str(data.id) ?? '';
            const application = str(data.application);
            const plan = str(data.plan);
            const referenceType = str(data.referenceType);
            const refId = str(data.referenceId) ?? str(data.api) ?? metaField(metadata, plan, 'api');
            const appName = metaField(metadata, application, 'name') ?? application ?? 'Application';
            const refName = metaField(metadata, refId, 'name') ?? refId ?? 'API';
            const planName = metaField(metadata, plan, 'name') ?? plan ?? '';
            const apiType = metaField(metadata, refId, 'apiType');
            const config = configFor(apiType, referenceType, metaField(metadata, refId, 'listenerType'));
            const envHrid = resolveEnvHrid(metaField(metadata, refId, 'environmentId'));
            const to = resolveConsumerTarget(config, envHrid, refId, subscriptionId);
            return {
                ...base,
                id: `SUBSCRIPTION_APPROVAL:${subscriptionId || refId || application}`,
                area: config.area,
                title: `${appName} → ${refName}`,
                subtitle: planName ? `Plan: ${planName}` : '',
                to,
                toModuleId: config.moduleId,
            };
        }
        case 'IN_REVIEW':
        case 'REQUEST_FOR_CHANGES': {
            const referenceId = str(data.referenceId) ?? '';
            const apiName = metaField(metadata, referenceId, 'name') ?? referenceId ?? 'API';
            const apiType = metaField(metadata, referenceId, 'apiType');
            const config = configFor(apiType, undefined, metaField(metadata, referenceId, 'listenerType'));
            const comment = str(data.comment);
            const envHrid = resolveEnvHrid(metaField(metadata, referenceId, 'environmentId'));
            const target = resolveApiTarget(config, envHrid, referenceId);
            // The apim module opens its review sheet when the API is reached with this parameter.
            const to = type === 'IN_REVIEW' && config.moduleId === 'apim' && referenceId ? `${target}?${OPEN_REVIEW_SEARCH_PARAM}` : target;
            return {
                ...base,
                id: `${type}:${referenceId}`,
                area: config.area,
                title: apiName,
                subtitle: type === 'IN_REVIEW' ? 'Ready to be reviewed' : 'Changes requested by reviewer',
                comment,
                to,
                toModuleId: config.moduleId,
            };
        }
        case 'USER_REGISTRATION_APPROVAL': {
            const userId = str(data.id) ?? '';
            const displayName = str(data.displayName) ?? 'New user';
            const envHrid = resolveEnvHrid(undefined);
            return {
                ...base,
                id: `USER_REGISTRATION_APPROVAL:${userId || displayName}`,
                area: USERS_AREA,
                title: displayName,
                subtitle: str(data.email) ?? 'Awaiting validation',
                to: userId ? envPath(envHrid, 'platform', 'users', userId) : envPath(envHrid, 'platform', 'users'),
                toModuleId: 'platform',
            };
        }
        case 'PROMOTION_APPROVAL': {
            const promotionId = str(data.promotionId) ?? '';
            const apiName = str(data.apiName) ?? 'API';
            const sourceEnv = str(data.sourceEnvironmentName);
            const targetEnv = str(data.targetEnvironmentName);
            // Always apim, whatever `data.apiType` says. A V4 API of any type can be promoted — both promotion
            // use cases export one without restricting it — so the payload does carry a type, and other
            // consumers read it. The control plane still sends the reviewer to API Management: promotion is
            // reviewed there, against the API's definition, not in the module that happens to run it.
            const config = DEFAULT_CONFIG;
            // The promoted API lives in the target environment, which is not necessarily the current one:
            // promotion tasks are listed for every environment of the organization the user may validate in.
            const envHrid = resolveEnvHrid(str(data.targetEnvironmentId));
            const to = resolveApiTarget(config, envHrid, str(data.targetApiId));
            return {
                ...base,
                id: `PROMOTION_APPROVAL:${promotionId || apiName}`,
                area: config.area,
                title: apiName,
                subtitle: sourceEnv && targetEnv ? `${sourceEnv} → ${targetEnv}` : 'Promotion requested',
                to,
                toModuleId: config.moduleId,
            };
        }
    }
}

export function humanApprovalToTaskView(approval: HumanApproval, envHrid: string): TaskView {
    const agentName = approval.caller.applicationName ?? approval.caller.applicationId;
    return {
        id: `HUMAN_APPROVAL:${approval.id}`,
        type: 'HUMAN_APPROVAL',
        category: categoryOf('HUMAN_APPROVAL'),
        categoryLabel: CATEGORY_LABEL.HUMAN_APPROVAL,
        actionLabel: ACTION_LABEL.HUMAN_APPROVAL,
        iconKey: ICON_BY_TYPE.HUMAN_APPROVAL,
        area: AGENT_MANAGEMENT_AREA,
        title: approval.toolName,
        subtitle: `${agentName} · ${approval.rule.name}`,
        createdAt: Date.parse(approval.createdAt),
        to: `${humanApprovalsInboxPath(envHrid)}/${approval.id}`,
        toModuleId: AIM_MODULE_ID,
    };
}
