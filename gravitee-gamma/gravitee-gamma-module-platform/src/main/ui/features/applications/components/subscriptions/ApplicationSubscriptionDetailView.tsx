/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Button, Card, CardContent, CardDescription, CardHeader, CardTitle, Separator, Skeleton } from '@gravitee/graphene-core';
import { ArrowLeftIcon, PencilIcon, Trash2Icon } from '@gravitee/graphene-core/icons';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { ApplicationApiKeyRenewDialog } from './ApplicationApiKeyRenewDialog';
import { ApplicationSubscriptionApiKeysCard } from './ApplicationSubscriptionApiKeysCard';
import { ApplicationSubscriptionCloseDialog } from './ApplicationSubscriptionCloseDialog';
import { ApplicationSubscriptionDetailsTable } from './ApplicationSubscriptionDetailsTable';
import { ApplicationSubscriptionEditRequestSheet } from './ApplicationSubscriptionEditRequestSheet';
import { ApplicationSubscriptionExpireApiKeySheet } from './ApplicationSubscriptionExpireApiKeySheet';
import { ApplicationSubscriptionRevokeApiKeyDialog } from './ApplicationSubscriptionRevokeApiKeyDialog';
import { SharedApplicationApiKeysHint } from './SharedApplicationApiKeysHint';
import { SubscriptionStatusLabel } from './SubscriptionStatusLabel';
import { notify } from '../../../../shared/notify';
import { useDetailBasePath } from '../../../shared/hooks/useDetailBasePath';
import {
    useApplicationSubscriptionApiKeys,
    useExpireSubscriptionApiKey,
    useRenewSubscriptionApiKey,
    useRevokeSubscriptionApiKey,
} from '../../hooks/useApplicationSubscriptionApiKeys';
import { useApplicationSubscriptionDetail, useUpdateApplicationSubscription } from '../../hooks/useApplicationSubscriptionDetail';
import { useApplicationSubscriptionPermissions } from '../../hooks/useApplicationSubscriptionPermissions';
import { useCloseApplicationSubscription } from '../../hooks/useCloseApplicationSubscription';
import { useEnvironmentPortalConfiguration } from '../../hooks/useEnvironmentPortalConfiguration';
import { resolveSubscriptionApiKeyV2Parent } from '../../services/applicationSubscriptions';
import { previousKeyExpiryLabel } from '../../services/environmentPortal';
import type { ApplicationListItem } from '../../types/application';
import type { ApplicationSubscriptionApiKeyRow } from '../../types/applicationSubscription';
import { mapDetailToCloseTarget } from '../../utils/applicationSubscriptionDetailMapper';
import { canCloseSubscription } from '../../utils/applicationSubscriptionMapper';

export function ApplicationSubscriptionDetailView({
    application,
    subscriptionId,
}: Readonly<{
    application: ApplicationListItem;
    subscriptionId: string;
}>) {
    const navigate = useNavigate();
    const basePath = useDetailBasePath('applications', application.id);
    const readOnly = application.status === 'ARCHIVED';
    const { canUpdate, canDelete } = useApplicationSubscriptionPermissions();

    const { data, isLoading, isError } = useApplicationSubscriptionDetail(application.id, subscriptionId, application.api_key_mode);
    const updateMutation = useUpdateApplicationSubscription(application.id, subscriptionId);
    const closeMutation = useCloseApplicationSubscription(application.id);

    const [editOpen, setEditOpen] = useState(false);
    const [closeTarget, setCloseTarget] = useState<ReturnType<typeof mapDetailToCloseTarget> | null>(null);
    const [renewOpen, setRenewOpen] = useState(false);
    const [revokeTarget, setRevokeTarget] = useState<ApplicationSubscriptionApiKeyRow | null>(null);
    const [expireTarget, setExpireTarget] = useState<ApplicationSubscriptionApiKeyRow | null>(null);

    const detail = data?.detail;
    const entity = data?.entity;
    const v2Parent = entity ? resolveSubscriptionApiKeyV2Parent(entity) : null;

    const showApiKeys = Boolean(
        detail && detail.securityType === 'API Key' && detail.status === 'ACCEPTED' && application.api_key_mode !== 'SHARED',
    );
    const showSharedKeysHint = Boolean(
        detail && detail.securityType === 'API Key' && detail.status === 'ACCEPTED' && application.api_key_mode === 'SHARED',
    );

    const apiKeysQuery = useApplicationSubscriptionApiKeys(application.id, subscriptionId, showApiKeys);
    const portal = useEnvironmentPortalConfiguration();
    const renewMutation = useRenewSubscriptionApiKey(application.id, subscriptionId);
    const revokeMutation = useRevokeSubscriptionApiKey(application.id, subscriptionId);
    const expireMutation = useExpireSubscriptionApiKey(application.id, subscriptionId, v2Parent);

    if (isLoading) {
        return (
            <div className="space-y-5">
                <Skeleton className="h-8 w-48" />
                <Skeleton className="h-10 w-72" />
                <Skeleton className="h-96 w-full" />
            </div>
        );
    }

    if (isError || !detail || !entity) {
        return (
            <div className="space-y-4">
                <Button variant="ghost" size="sm" className="-ml-2 w-fit" asChild>
                    <Link to={`${basePath}/subscriptions`}>
                        <ArrowLeftIcon className="size-4" aria-hidden />
                        Back to subscriptions list
                    </Link>
                </Button>
                <p className="text-sm text-muted-foreground">Subscription not found or you may not have access.</p>
            </div>
        );
    }

    const canEdit = !readOnly && canUpdate && detail.status === 'PENDING';
    const canClose = !readOnly && canDelete && canCloseSubscription(detail.status);
    const canManageApiKeys = !readOnly && canUpdate;
    const subtitle = `${detail.apiDisplay} · ${detail.planName}`;

    const handleSaveEdit = async (request: string) => {
        try {
            await updateMutation.mutateAsync({ entity, request });
            notify.success('Consumer configuration updated.');
            setEditOpen(false);
        } catch (error) {
            notify.error(error, 'An error occurred while updating consumer configuration.');
        }
    };

    const handleClose = async () => {
        if (!closeTarget) return;
        try {
            await closeMutation.mutateAsync(closeTarget.id);
            notify.success('The subscription has been closed');
            setCloseTarget(null);
            navigate(`${basePath}/subscriptions`);
        } catch (error) {
            notify.error(error, 'An error occurred while closing the subscription!');
        }
    };

    const handleRenew = async () => {
        try {
            await renewMutation.mutateAsync();
            setRenewOpen(false);
            notify.success('API Key renewed');
        } catch (error) {
            notify.error(error, 'Failed to renew API key. Please try again.');
        }
    };

    const handleRevoke = async () => {
        if (!revokeTarget) return;
        try {
            await revokeMutation.mutateAsync(revokeTarget.id);
            notify.success('API Key revoked');
            setRevokeTarget(null);
        } catch (error) {
            notify.error(error, 'Failed to revoke API key. Please try again.');
        }
    };

    const handleExpireConfirm = async (expirationDate: Date) => {
        if (!expireTarget) return;
        try {
            await expireMutation.mutateAsync({ apiKeyId: expireTarget.id, expireAt: expirationDate });
            notify.success('API key expiration updated');
            setExpireTarget(null);
        } catch (error) {
            notify.error(error, 'Failed to update API key expiration. Please try again.');
        }
    };

    return (
        <div className="space-y-5">
            <Button variant="ghost" size="sm" className="-ml-2 w-fit" asChild>
                <Link to={`${basePath}/subscriptions`}>
                    <ArrowLeftIcon className="size-4" aria-hidden />
                    Back to subscriptions list
                </Link>
            </Button>

            <div className="min-w-0 space-y-1">
                <h1 className="text-2xl font-semibold tracking-tight">Subscription details</h1>
                <p className="truncate text-sm text-muted-foreground">{subtitle}</p>
            </div>

            <Card>
                <CardHeader className="pb-3">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                        <CardTitle className="text-base">Subscription</CardTitle>
                        <div className="flex items-center gap-2">
                            <SubscriptionStatusLabel status={detail.status} />
                            {canEdit ? (
                                <Button type="button" variant="outline" size="sm" onClick={() => setEditOpen(true)}>
                                    <PencilIcon className="size-3.5" aria-hidden />
                                    Edit subscription message
                                </Button>
                            ) : null}
                        </div>
                    </div>
                    <CardDescription>Identifier: {detail.id}</CardDescription>
                </CardHeader>
                <CardContent className="px-6 pt-0">
                    <ApplicationSubscriptionDetailsTable detail={detail} />
                </CardContent>
                {canClose ? (
                    <>
                        <Separator />
                        <CardContent className="flex justify-end pt-4">
                            <Button
                                type="button"
                                variant="destructive"
                                size="sm"
                                onClick={() => setCloseTarget(mapDetailToCloseTarget(detail))}
                            >
                                <Trash2Icon className="size-3.5" aria-hidden />
                                Close
                            </Button>
                        </CardContent>
                    </>
                ) : null}
            </Card>

            {showSharedKeysHint ? <SharedApplicationApiKeysHint to={`${basePath}/shared-api-keys`} /> : null}

            {showApiKeys ? (
                <ApplicationSubscriptionApiKeysCard
                    apiKeys={apiKeysQuery.data ?? []}
                    isLoading={apiKeysQuery.isLoading}
                    readOnly={!canManageApiKeys}
                    renewPending={renewMutation.isPending}
                    expireAvailable={Boolean(v2Parent)}
                    onRenew={() => setRenewOpen(true)}
                    onRevoke={apiKey => setRevokeTarget(apiKey)}
                    onExpire={apiKey => setExpireTarget(apiKey)}
                />
            ) : null}

            <ApplicationApiKeyRenewDialog
                open={renewOpen}
                canUseCustomApiKey={false}
                previousKeyExpiry={portal.isSuccess ? previousKeyExpiryLabel(portal.data) : undefined}
                pending={renewMutation.isPending}
                onClose={() => setRenewOpen(false)}
                onConfirm={() => void handleRenew()}
            />

            <ApplicationSubscriptionEditRequestSheet
                open={editOpen}
                initialRequest={detail.request ?? ''}
                onOpenChange={setEditOpen}
                onSave={request => void handleSaveEdit(request)}
                isLoading={updateMutation.isPending}
            />

            <ApplicationSubscriptionCloseDialog
                subscription={closeTarget}
                onClose={() => setCloseTarget(null)}
                onConfirm={() => void handleClose()}
                isLoading={closeMutation.isPending}
            />

            <ApplicationSubscriptionRevokeApiKeyDialog
                apiKey={revokeTarget}
                onClose={() => setRevokeTarget(null)}
                onConfirm={() => void handleRevoke()}
                isLoading={revokeMutation.isPending}
            />

            <ApplicationSubscriptionExpireApiKeySheet
                apiKey={expireTarget}
                onClose={() => setExpireTarget(null)}
                onConfirm={at => void handleExpireConfirm(at)}
                isLoading={expireMutation.isPending}
            />
        </div>
    );
}
