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
import { Alert, AlertDescription, Button, Skeleton, ToggleGroup, ToggleGroupItem } from '@gravitee/graphene-core';
import { InfoIcon, PuzzleIcon, UploadIcon } from '@gravitee/graphene-core/icons';
import { useCallback, useState } from 'react';

import { useHasPermission } from '@gravitee/gamma-modules-sdk';

import { CustomPluginDeleteDialog } from '../features/custom-plugins/components/CustomPluginDeleteDialog';
import { CustomPluginDetailSheet } from '../features/custom-plugins/components/CustomPluginDetailSheet';
import { CustomPluginsTable } from '../features/custom-plugins/components/CustomPluginsTable';
import { CustomPluginUploadDialog } from '../features/custom-plugins/components/CustomPluginUploadDialog';
import { useDeleteCustomPlugin, useUploadCustomPlugin } from '../features/custom-plugins/hooks/useCustomPluginMutations';
import { useCustomPlugins } from '../features/custom-plugins/hooks/useCustomPlugins';
import type { CustomPlugin, CustomPluginType } from '../features/custom-plugins/types/customPlugin';
import {
    ORGANIZATION_POLICIES_CREATE_PERMISSION,
    ORGANIZATION_POLICIES_DELETE_PERMISSION,
} from '../features/platform-policies/utils/platformPolicyPermissions';
import { notify } from '../shared/notify';

type TypeFilter = 'ALL' | CustomPluginType;

type Overlay = { type: 'none' } | { type: 'upload' } | { type: 'details'; plugin: CustomPlugin } | { type: 'delete'; plugin: CustomPlugin };

export function CustomPluginsPage() {
    const canUpload = useHasPermission({ anyOf: [ORGANIZATION_POLICIES_CREATE_PERMISSION] });
    const canDelete = useHasPermission({ anyOf: [ORGANIZATION_POLICIES_DELETE_PERMISSION] });

    const [typeFilter, setTypeFilter] = useState<TypeFilter>('ALL');
    const { data: plugins = [], isLoading, isError } = useCustomPlugins(typeFilter === 'ALL' ? undefined : typeFilter);
    const uploadMutation = useUploadCustomPlugin();
    const deleteMutation = useDeleteCustomPlugin();

    const [overlay, setOverlay] = useState<Overlay>({ type: 'none' });
    const closeOverlay = useCallback(() => setOverlay({ type: 'none' }), []);
    const openDetails = useCallback((plugin: CustomPlugin) => setOverlay({ type: 'details', plugin }), []);
    const askDelete = useCallback((plugin: CustomPlugin) => setOverlay({ type: 'delete', plugin }), []);

    async function handleUpload(file: File) {
        const installed = await uploadMutation.mutateAsync(file);
        notify.success(`${installed.name} ${installed.version} installed`);
        closeOverlay();
    }

    async function handleDelete() {
        if (overlay.type !== 'delete') return;
        try {
            await deleteMutation.mutateAsync(overlay.plugin.id);
            notify.success('Custom plugin deleted');
            closeOverlay();
        } catch (error) {
            notify.error(error, 'Failed to delete the custom plugin');
        }
    }

    function renderContent() {
        if (isLoading) {
            return (
                <div className="space-y-2">
                    {Array.from({ length: 4 }).map((_, i) => (
                        <Skeleton key={i} className="h-12 w-full rounded-md" />
                    ))}
                </div>
            );
        }
        if (isError) {
            return (
                <p className="p-8 text-center text-sm text-muted-foreground">
                    Failed to load custom plugins. Please refresh and try again.
                </p>
            );
        }
        if (plugins.length === 0) {
            return (
                <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed p-10 text-center">
                    <PuzzleIcon className="size-8 text-muted-foreground" aria-hidden />
                    <p className="text-sm font-medium">No custom plugins yet</p>
                    <p className="text-sm text-muted-foreground">
                        Upload a policy or resource archive to use it in Policy Studio and in your API definitions.
                    </p>
                </div>
            );
        }
        return <CustomPluginsTable rows={plugins} canDelete={canDelete} onOpen={openDetails} onDelete={askDelete} />;
    }

    return (
        <div className="space-y-6">
            <div className="flex items-start justify-between gap-4">
                <div className="space-y-1">
                    <h1 className="text-2xl font-semibold tracking-tight">Custom plugins</h1>
                    <p className="text-sm text-muted-foreground">
                        Policies and resources your organization adds to the built-in catalog, available in Policy Studio.
                    </p>
                </div>
                {canUpload ? (
                    <Button className="shrink-0" onClick={() => setOverlay({ type: 'upload' })}>
                        <UploadIcon className="size-4" aria-hidden />
                        Upload plugin
                    </Button>
                ) : null}
            </div>

            <Alert>
                <InfoIcon className="size-4" aria-hidden />
                <AlertDescription>
                    Custom plugins are never executed by the Management API. Install the same plugin on your gateways.
                </AlertDescription>
            </Alert>

            <ToggleGroup
                type="single"
                variant="outline"
                value={typeFilter}
                onValueChange={value => value && setTypeFilter(value as TypeFilter)}
                aria-label="Filter by type"
            >
                <ToggleGroupItem value="ALL">All</ToggleGroupItem>
                <ToggleGroupItem value="POLICY">Policies</ToggleGroupItem>
                <ToggleGroupItem value="RESOURCE">Resources</ToggleGroupItem>
            </ToggleGroup>

            {renderContent()}

            <CustomPluginUploadDialog
                open={overlay.type === 'upload'}
                isUploading={uploadMutation.isPending}
                onClose={closeOverlay}
                onUpload={handleUpload}
            />
            <CustomPluginDetailSheet plugin={overlay.type === 'details' ? overlay.plugin : undefined} onClose={closeOverlay} />
            <CustomPluginDeleteDialog
                plugin={overlay.type === 'delete' ? overlay.plugin : undefined}
                isDeleting={deleteMutation.isPending}
                onClose={closeOverlay}
                onConfirm={handleDelete}
            />
        </div>
    );
}
