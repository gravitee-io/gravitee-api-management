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
import { Badge, Button, DataTable, type DataTableProps } from '@gravitee/graphene-core';
import { Trash2Icon } from '@gravitee/graphene-core/icons';
import { useMemo } from 'react';

import { CustomPluginIcon } from './CustomPluginIcon';
import { formatAbsoluteDateTime } from '../../../shared/time';
import type { ColCell } from '../../applications/utils/dataTableTypes';
import type { CustomPlugin } from '../types/customPlugin';
import { CUSTOM_PLUGIN_TYPE_LABELS } from '../utils/customPluginLabels';

function buildColumns({
    canDelete,
    onOpen,
    onDelete,
}: {
    canDelete: boolean;
    onOpen: (plugin: CustomPlugin) => void;
    onDelete: (plugin: CustomPlugin) => void;
}): DataTableProps<CustomPlugin>['columns'] {
    const columns: DataTableProps<CustomPlugin>['columns'] = [
        {
            id: 'icon',
            header: () => <span className="sr-only">Icon</span>,
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => <CustomPluginIcon plugin={row.original} />,
        },
        {
            id: 'name',
            header: () => 'Name',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => (
                <Button variant="link" className="h-auto p-0 text-sm font-medium" onClick={() => onOpen(row.original)}>
                    {row.original.name}
                </Button>
            ),
        },
        {
            id: 'pluginId',
            header: () => 'Plugin ID',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => <code className="text-xs">{row.original.pluginId}</code>,
        },
        {
            id: 'type',
            header: () => 'Type',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => <Badge variant="secondary">{CUSTOM_PLUGIN_TYPE_LABELS[row.original.type]}</Badge>,
        },
        {
            id: 'version',
            header: () => 'Version',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => <span className="text-sm">{row.original.version}</span>,
        },
        {
            id: 'category',
            header: () => 'Category',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => <span className="text-sm text-muted-foreground">{row.original.category || '—'}</span>,
        },
        {
            id: 'updatedAt',
            header: () => 'Updated',
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => (
                <span className="text-sm text-muted-foreground">{formatAbsoluteDateTime(row.original.updatedAt)}</span>
            ),
        },
    ];

    if (canDelete) {
        columns.push({
            id: 'actions',
            header: () => <span className="sr-only">Actions</span>,
            enableSorting: false,
            cell: ({ row }: ColCell<CustomPlugin>) => (
                <div className="flex justify-end">
                    <Button
                        variant="ghost"
                        size="icon"
                        className="size-8"
                        aria-label={`Delete ${row.original.name}`}
                        onClick={() => onDelete(row.original)}
                    >
                        <Trash2Icon className="size-4" aria-hidden />
                    </Button>
                </div>
            ),
        });
    }

    return columns;
}

export function CustomPluginsTable({
    rows,
    canDelete,
    onOpen,
    onDelete,
}: Readonly<{
    rows: CustomPlugin[];
    canDelete: boolean;
    onOpen: (plugin: CustomPlugin) => void;
    onDelete: (plugin: CustomPlugin) => void;
}>) {
    const columns = useMemo(() => buildColumns({ canDelete, onOpen, onDelete }), [canDelete, onOpen, onDelete]);

    return <DataTable aria-label="Custom plugins" columns={columns} data={rows} />;
}
