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
    categoryOf,
    countByCategory,
    formatRelativeTime,
    humanApprovalToTaskView,
    humanApprovalsInboxPath,
    promotionDataOf,
    type ResolveEnvHrid,
    resolveArea,
    sortTasks,
    toTaskView,
} from './tasks.mapping';
import type { TaskEntity, TaskMetadata, TaskView } from './tasks.types';

function makeTaskView(overrides: Partial<TaskView> = {}): TaskView {
    return {
        id: 'task-1',
        type: 'SUBSCRIPTION_APPROVAL',
        category: 'SUBSCRIPTION',
        categoryLabel: 'Subscription Approval',
        actionLabel: 'Validate subscription',
        iconKey: 'subscription',
        area: { key: 'apim', label: 'API Management' },
        title: 'Task',
        subtitle: '',
        createdAt: 0,
        to: null,
        toModuleId: null,
        entity: { type: 'SUBSCRIPTION_APPROVAL', created_at: 0, data: {} },
        ...overrides,
    };
}

const resolveEnvHrid: ResolveEnvHrid = environmentId => (environmentId === 'env-2-id' ? 'staging' : 'prod');

describe('resolveArea', () => {
    it('labels mcp-proxy as MCP', () => {
        expect(resolveArea('mcp-proxy')).toEqual({ key: 'mcp', label: 'MCP' });
    });

    it('labels llm-proxy as LLM and a2a-proxy as AI Agent', () => {
        expect(resolveArea('llm-proxy')).toEqual({ key: 'llm', label: 'LLM' });
        expect(resolveArea('a2a-proxy')).toEqual({ key: 'ai', label: 'AI Agent' });
    });

    it('labels native as Kafka, or as MQTT when its listener type says so', () => {
        expect(resolveArea('native')).toEqual({ key: 'kafka', label: 'Kafka' });
        expect(resolveArea('native', 'KAFKA')).toEqual({ key: 'kafka', label: 'Kafka' });
        expect(resolveArea('native', 'MQTT')).toEqual({ key: 'mqtt', label: 'MQTT' });
    });

    it('falls back to API Management for proxy, missing, and unknown types', () => {
        expect(resolveArea('proxy').key).toBe('apim');
        expect(resolveArea(undefined).key).toBe('apim');
        expect(resolveArea('something-new').key).toBe('apim');
    });
});

describe('categoryOf', () => {
    it('maps each task type to its category', () => {
        expect(categoryOf('SUBSCRIPTION_APPROVAL')).toBe('SUBSCRIPTION');
        expect(categoryOf('IN_REVIEW')).toBe('API_REVIEW');
        expect(categoryOf('REQUEST_FOR_CHANGES')).toBe('CHANGES_REQUESTED');
        expect(categoryOf('USER_REGISTRATION_APPROVAL')).toBe('USER_REGISTRATION');
        expect(categoryOf('PROMOTION_APPROVAL')).toBe('API_PROMOTION');
        expect(categoryOf('HUMAN_APPROVAL')).toBe('HUMAN_APPROVAL');
    });
});

describe('toTaskView', () => {
    const metadata: TaskMetadata = {
        'app-1': { name: 'Passenger App' },
        'plan-1': { name: 'Gold', api: 'api-http' },
        'api-http': { name: 'Flight Status API', apiType: 'proxy' },
        'api-mcp': { name: 'Booking MCP Server', apiType: 'mcp-proxy' },
        'api-llm': { name: 'Concierge Agent', apiType: 'llm-proxy' },
        'api-a2a': { name: 'Dispatch Agent', apiType: 'a2a-proxy' },
        'api-kafka': { name: 'Orders Stream', apiType: 'native' },
        'api-mqtt': { name: 'Plant Sensors', apiType: 'native', listenerType: 'MQTT' },
        'api-message': { name: 'Booking Events', apiType: 'message' },
        'product-1': { name: 'Travel Suite' },
    };

    const subscription = (referenceId: string, overrides: Record<string, unknown> = {}): TaskEntity => ({
        type: 'SUBSCRIPTION_APPROVAL',
        created_at: 1,
        data: { id: `sub-${referenceId}`, application: 'app-1', plan: 'plan-1', referenceId, referenceType: 'API', ...overrides },
    });

    it('builds an HTTP subscription with a deep link into the apim module', () => {
        const entity: TaskEntity = {
            type: 'SUBSCRIPTION_APPROVAL',
            created_at: 1,
            data: { id: 'sub-1', application: 'app-1', plan: 'plan-1', referenceId: 'api-http', referenceType: 'API' },
        };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.category).toBe('SUBSCRIPTION');
        expect(view.area.key).toBe('apim');
        expect(view.title).toBe('Passenger App → Flight Status API');
        expect(view.subtitle).toBe('Plan: Gold');
        expect(view.to).toBe('/environments/prod/apim/apis/api-http/consumers/sub-1');
        expect(view.toModuleId).toBe('apim');
    });

    it('deep-links into the task own environment when it differs from the current one', () => {
        const entity: TaskEntity = {
            type: 'SUBSCRIPTION_APPROVAL',
            created_at: 1,
            data: { id: 'sub-3', application: 'app-1', plan: 'plan-1', referenceId: 'api-staging', referenceType: 'API' },
        };
        const crossEnvMetadata: TaskMetadata = {
            ...metadata,
            'api-staging': { name: 'Staging API', apiType: 'proxy', environmentId: 'env-2-id' },
        };

        const view = toTaskView(entity, crossEnvMetadata, resolveEnvHrid);

        expect(view.to).toBe('/environments/staging/apim/apis/api-staging/consumers/sub-3');
    });

    it('deep-links an MCP subscription to the proxy consumer detail page', () => {
        const entity: TaskEntity = {
            type: 'SUBSCRIPTION_APPROVAL',
            created_at: 1,
            data: { id: 'sub-2', application: 'app-1', plan: 'plan-1', referenceId: 'api-mcp', referenceType: 'API' },
        };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.area).toEqual({ key: 'mcp', label: 'MCP' });
        expect(view.toModuleId).toBe('aim');
        expect(view.to).toBe('/environments/prod/aim/mcp-proxy/api-mcp/consumers/sub-2');
    });

    it('deep-links LLM subscriptions to the llm-proxy consumer page and A2A to the agent-runtime API page', () => {
        const llm = toTaskView(subscription('api-llm'), metadata, resolveEnvHrid);
        expect(llm.area).toEqual({ key: 'llm', label: 'LLM' });
        expect(llm.toModuleId).toBe('aim');
        expect(llm.to).toBe('/environments/prod/aim/llm-proxy/api-llm/consumers/sub-api-llm');

        const a2a = toTaskView(subscription('api-a2a'), metadata, resolveEnvHrid);
        expect(a2a.area).toEqual({ key: 'ai', label: 'AI Agent' });
        expect(a2a.toModuleId).toBe('aim');
        expect(a2a.to).toBe('/environments/prod/aim/agent-runtime/api-a2a');
    });

    // The esm module has no subscription *detail* route, so the deep link stops at the list.
    it('labels a native subscription as Kafka and deep-links it to the esm subscriptions list', () => {
        const view = toTaskView(subscription('api-kafka'), metadata, resolveEnvHrid);

        expect(view.area).toEqual({ key: 'kafka', label: 'Kafka' });
        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/kafka-apis/api-kafka/subscriptions');
    });

    it('labels an MQTT subscription as MQTT and deep-links it to the esm MQTT subscription detail', () => {
        const view = toTaskView(subscription('api-mqtt'), metadata, resolveEnvHrid);

        expect(view.area).toEqual({ key: 'mqtt', label: 'MQTT' });
        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/mqtt-apis/api-mqtt/consumers/subscriptions/sub-api-mqtt');
    });

    it('deep-links a message subscription to the esm subscriptions list, not to apim', () => {
        const view = toTaskView(subscription('api-message'), metadata, resolveEnvHrid);

        expect(view.area).toEqual({ key: 'esm', label: 'Event Stream Management' });
        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/message-apis/api-message/subscriptions');
    });

    it('builds an API Product subscription with a deep link into the apim api-products area', () => {
        const view = toTaskView(subscription('product-1', { id: 'sub-9', referenceType: 'API_PRODUCT' }), metadata, resolveEnvHrid);

        expect(view.area.key).toBe('apim');
        expect(view.toModuleId).toBe('apim');
        expect(view.to).toBe('/environments/prod/apim/api-products/product-1/consumers/sub-9');
    });

    it('falls back to the apim consumer deep link when apiType metadata is missing (legacy tasks)', () => {
        const view = toTaskView(subscription('api-legacy'), metadata, resolveEnvHrid);

        expect(view.area.key).toBe('apim');
        expect(view.toModuleId).toBe('apim');
        expect(view.to).toBe('/environments/prod/apim/apis/api-legacy/consumers/sub-api-legacy');
    });

    it('builds a review task that opens the API straight into its review sheet', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-http' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.category).toBe('API_REVIEW');
        expect(view.title).toBe('Flight Status API');
        expect(view.subtitle).toBe('Ready to be reviewed');
        expect(view.to).toBe('/environments/prod/apim/apis/api-http?review');
        expect(view.toModuleId).toBe('apim');
    });

    it('deep-links an LLM review task to the llm-proxy API page instead of the module root', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-llm' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.area.key).toBe('llm');
        expect(view.toModuleId).toBe('aim');
        expect(view.to).toBe('/environments/prod/aim/llm-proxy/api-llm');
    });

    // apim/apis/{id} renders a Message API as an HTTP proxy, with screens it does not have.
    it('deep-links a message review task to the esm module instead of apim', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-message' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.area.key).toBe('esm');
        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/message-apis/api-message');
    });

    it('deep-links a native review task to the esm kafka-apis page', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-kafka' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/kafka-apis/api-kafka');
    });

    it('deep-links an MQTT review task to the esm mqtt-apis page', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-mqtt' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.area.key).toBe('mqtt');
        expect(view.toModuleId).toBe('esm');
        expect(view.to).toBe('/environments/prod/esm/mqtt-apis/api-mqtt');
    });

    it('deep-links an MCP review task to the mcp-proxy API page', () => {
        const entity: TaskEntity = { type: 'IN_REVIEW', created_at: 1, data: { referenceId: 'api-mcp' } };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.toModuleId).toBe('aim');
        expect(view.to).toBe('/environments/prod/aim/mcp-proxy/api-mcp');
    });

    it('builds a changes-requested task carrying the reviewer comment', () => {
        const entity: TaskEntity = {
            type: 'REQUEST_FOR_CHANGES',
            created_at: 1,
            data: { referenceId: 'api-http', comment: 'Please add a rate-limit policy.' },
        };

        const view = toTaskView(entity, metadata, resolveEnvHrid);

        expect(view.category).toBe('CHANGES_REQUESTED');
        expect(view.subtitle).toBe('Changes requested by reviewer');
        expect(view.comment).toBe('Please add a rate-limit policy.');
        expect(view.to).toBe('/environments/prod/apim/apis/api-http');
        expect(view.toModuleId).toBe('apim');
    });

    it('deep-links a user registration task to the platform user detail page', () => {
        const entity: TaskEntity = {
            type: 'USER_REGISTRATION_APPROVAL',
            created_at: 1,
            data: { id: 'user-1', displayName: 'Maria Schneider', email: 'maria@example.com' },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.area.key).toBe('users');
        expect(view.title).toBe('Maria Schneider');
        expect(view.subtitle).toBe('maria@example.com');
        expect(view.to).toBe('/environments/prod/platform/users/user-1');
        expect(view.toModuleId).toBe('platform');
    });

    it('builds a promotion task linking to the target API', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-1',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Staging',
                targetEnvironmentName: 'Production',
                targetApiId: 'api-9',
            },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.category).toBe('API_PROMOTION');
        expect(view.title).toBe('Loyalty API');
        expect(view.subtitle).toBe('Staging → Production');
        expect(view.to).toBe('/environments/prod/apim/apis/api-9');
    });

    it('links a promotion into the target environment, which is not necessarily the current one', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-2',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Production',
                targetEnvironmentName: 'Staging',
                targetApiId: 'api-9',
                targetEnvironmentId: 'env-2-id',
            },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.to).toBe('/environments/staging/apim/apis/api-9');
    });

    it('links to the target environment module root when the API has not been promoted there yet', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-3',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Production',
                targetEnvironmentName: 'Staging',
                targetEnvironmentId: 'env-2-id',
            },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.to).toBe('/environments/staging/apim');
    });

    // Every promotion is reviewed in API Management, whatever type the promoted API is: the payload carries
    // `apiType` for other consumers, and the row deliberately ignores it.
    it.each([['llm-proxy'], ['mcp-proxy'], ['a2a-proxy'], ['message'], ['native'], ['proxy'], ['LLM-PROXY'], ['not-a-type']])(
        'routes a promotion of a %s api to apim, badge included',
        apiType => {
            const entity: TaskEntity = {
                type: 'PROMOTION_APPROVAL',
                created_at: 1,
                data: {
                    promotionId: 'promo-4',
                    apiName: 'Loyalty API',
                    sourceEnvironmentName: 'Staging',
                    targetEnvironmentName: 'Production',
                    targetApiId: 'api-9',
                    targetEnvironmentId: 'env-2-id',
                    apiType,
                },
            };

            const view = toTaskView(entity, {}, resolveEnvHrid);

            expect(view.area.label).toBe('API Management');
            expect(view.toModuleId).toBe('apim');
            expect(view.to).toBe('/environments/staging/apim/apis/api-9');
        },
    );

    it('sends a first-time promotion to the apim module root, whatever type the payload claims', () => {
        // Nothing has been promoted there yet, so there is no API to open — but the module is still apim.
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-5',
                apiName: 'Loyalty Agent',
                sourceEnvironmentName: 'Staging',
                targetEnvironmentName: 'Production',
                targetEnvironmentId: 'env-2-id',
                apiType: 'llm-proxy',
            },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.area.label).toBe('API Management');
        expect(view.to).toBe('/environments/staging/apim');
    });

    it('falls back to the current environment when the payload names no target environment', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-6',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Staging',
                targetEnvironmentName: 'Production',
                targetApiId: 'api-9',
            },
        };

        const view = toTaskView(entity, {}, resolveEnvHrid);

        expect(view.to).toBe('/environments/prod/apim/apis/api-9');
    });
});

describe('humanApprovalToTaskView', () => {
    const approval = {
        id: 'apv-1',
        status: 'PENDING',
        toolName: 'refund_order',
        caller: { applicationId: 'app-7', applicationName: 'Support Agent' },
        rule: { name: 'Refunds over 100' },
        createdAt: '2023-11-14T22:13:20Z',
    };

    it('names the tool, the agent and the rule, and links to the record in the aim module', () => {
        const view = humanApprovalToTaskView(approval, 'staging');

        expect(view.id).toBe('HUMAN_APPROVAL:apv-1');
        expect(view.category).toBe('HUMAN_APPROVAL');
        expect(view.categoryLabel).toBe('Human Approval');
        expect(view.actionLabel).toBe('Review approval');
        expect(view.iconKey).toBe('approval');
        expect(view.area).toEqual({ key: 'aim', label: 'Agent Management' });
        expect(view.title).toBe('refund_order');
        expect(view.subtitle).toBe('Support Agent · Refunds over 100');
        expect(view.createdAt).toBe(1_700_000_000_000);
        expect(view.to).toBe('/environments/staging/aim/govern/hitl/apv-1');
        expect(view.toModuleId).toBe('aim');
    });

    it('names the agent by its application id when the application has no name', () => {
        const view = humanApprovalToTaskView({ ...approval, caller: { applicationId: 'app-7', applicationName: null } }, 'staging');

        expect(view.subtitle).toBe('app-7 · Refunds over 100');
    });
});

describe('humanApprovalsInboxPath', () => {
    it('is the inbox route of the aim module in that environment', () => {
        expect(humanApprovalsInboxPath('staging')).toBe('/environments/staging/aim/govern/hitl');
    });
});

describe('promotionDataOf', () => {
    it('extracts the typed promotion review fields from a PROMOTION_APPROVAL task', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-1',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Staging',
                targetEnvironmentName: 'Production',
                targetApiId: 'api-9',
                isApiUpdate: true,
                authorDisplayName: 'Ada Lovelace',
                authorEmail: 'ada@example.com',
                authorPicture: 'https://example.com/ada.png',
            },
        };

        expect(promotionDataOf(entity)).toEqual({
            promotionId: 'promo-1',
            apiName: 'Loyalty API',
            sourceEnvironmentName: 'Staging',
            targetEnvironmentName: 'Production',
            targetApiId: 'api-9',
            isApiUpdate: true,
            authorDisplayName: 'Ada Lovelace',
            authorEmail: 'ada@example.com',
            authorPicture: 'https://example.com/ada.png',
        });
    });

    it('defaults isApiUpdate to false and omits targetApiId when the task has none', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: {
                promotionId: 'promo-2',
                apiName: 'Loyalty API',
                sourceEnvironmentName: 'Staging',
                targetEnvironmentName: 'Production',
                authorDisplayName: 'Ada Lovelace',
            },
        };

        const data = promotionDataOf(entity);

        expect(data?.isApiUpdate).toBe(false);
        expect(data?.targetApiId).toBeUndefined();
    });

    it('returns undefined for a non-promotion task', () => {
        const entity: TaskEntity = { type: 'SUBSCRIPTION_APPROVAL', created_at: 1, data: {} };

        expect(promotionDataOf(entity)).toBeUndefined();
    });

    it('returns undefined when required fields are missing', () => {
        const entity: TaskEntity = {
            type: 'PROMOTION_APPROVAL',
            created_at: 1,
            data: { promotionId: 'promo-1' },
        };

        expect(promotionDataOf(entity)).toBeUndefined();
    });
});

describe('countByCategory', () => {
    it('counts tasks per category and defaults missing ones to zero', () => {
        const counts = countByCategory([
            makeTaskView({ category: 'SUBSCRIPTION', createdAt: 1 }),
            makeTaskView({ category: 'SUBSCRIPTION', createdAt: 2 }),
            makeTaskView({ category: 'API_REVIEW', createdAt: 3 }),
        ]);

        expect(counts.SUBSCRIPTION).toBe(2);
        expect(counts.API_REVIEW).toBe(1);
        expect(counts.API_PROMOTION).toBe(0);
    });
});

describe('sortTasks', () => {
    it('orders by createdAt descending for newest and ascending for oldest', () => {
        const tasks = [
            makeTaskView({ category: 'SUBSCRIPTION', createdAt: 10 }),
            makeTaskView({ category: 'API_REVIEW', createdAt: 30 }),
            makeTaskView({ category: 'API_PROMOTION', createdAt: 20 }),
        ];

        expect(sortTasks(tasks, 'newest').map(task => task.createdAt)).toEqual([30, 20, 10]);
        expect(sortTasks(tasks, 'oldest').map(task => task.createdAt)).toEqual([10, 20, 30]);
    });
});

describe('formatRelativeTime', () => {
    const now = 1_000_000_000_000;

    it('formats recent, minute, hour, and day distances', () => {
        expect(formatRelativeTime(now, now)).toBe('just now');
        expect(formatRelativeTime(now - 5 * 60_000, now)).toBe('5 min ago');
        expect(formatRelativeTime(now - 3 * 3_600_000, now)).toBe('3 hr ago');
        expect(formatRelativeTime(now - 2 * 86_400_000, now)).toBe('2 days ago');
    });
});
