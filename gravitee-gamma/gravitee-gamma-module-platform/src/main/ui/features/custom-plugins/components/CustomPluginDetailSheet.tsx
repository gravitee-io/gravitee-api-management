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
import { Badge, ScrollArea, Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle, Skeleton } from '@gravitee/graphene-core';

import { CustomPluginIcon } from './CustomPluginIcon';
import { useCustomPlugin } from '../hooks/useCustomPlugins';
import type { CustomPlugin } from '../types/customPlugin';
import { CUSTOM_PLUGIN_TYPE_LABELS } from '../utils/customPluginLabels';

function prettyJson(source: string): string {
    try {
        return JSON.stringify(JSON.parse(source), null, 2);
    } catch {
        return source;
    }
}

function Section({ title, children }: Readonly<{ title: string; children: React.ReactNode }>) {
    return (
        <section className="space-y-2">
            <h3 className="text-sm font-semibold">{title}</h3>
            {children}
        </section>
    );
}

function FileBlocks({ files, format }: Readonly<{ files: Record<string, string>; format: (content: string) => string }>) {
    const entries = Object.entries(files);
    if (entries.length === 0) {
        return <p className="text-sm text-muted-foreground">None</p>;
    }
    return (
        <div className="space-y-3">
            {entries.map(([fileName, content]) => (
                <div key={fileName} className="space-y-1">
                    <p className="text-xs font-medium text-muted-foreground">{fileName}</p>
                    <pre className="max-h-80 overflow-auto rounded-md bg-muted p-3 text-xs whitespace-pre-wrap">{format(content)}</pre>
                </div>
            ))}
        </div>
    );
}

export function CustomPluginDetailSheet({ plugin, onClose }: Readonly<{ plugin: CustomPlugin | undefined; onClose: () => void }>) {
    const { data: detail, isLoading, isError } = useCustomPlugin(plugin?.id);

    function renderBody() {
        if (isLoading) {
            return <Skeleton className="h-40 w-full rounded-md" />;
        }
        if (isError || !detail) {
            return <p className="text-sm text-muted-foreground">Failed to load the plugin details.</p>;
        }
        return (
            <div className="space-y-6">
                <Section title="Manifest">
                    <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
                        {Object.entries(detail.properties).map(([key, value]) => (
                            <div key={key} className="contents">
                                <dt className="font-mono text-xs text-muted-foreground">{key}</dt>
                                <dd className="break-all">{value}</dd>
                            </div>
                        ))}
                    </dl>
                </Section>
                <Section title="Schemas">
                    <FileBlocks files={detail.schemas} format={prettyJson} />
                </Section>
                <Section title="Documentation">
                    <FileBlocks files={detail.documentation} format={content => content} />
                </Section>
            </div>
        );
    }

    return (
        <Sheet open={plugin !== undefined} onOpenChange={isOpen => !isOpen && onClose()}>
            <SheetContent className="flex w-full flex-col sm:max-w-2xl">
                <SheetHeader>
                    <div className="flex items-center gap-3">
                        {plugin ? <CustomPluginIcon plugin={plugin} className="size-8" /> : null}
                        <div className="space-y-1">
                            <SheetTitle>{plugin?.name}</SheetTitle>
                            <SheetDescription className="flex items-center gap-2">
                                <code className="text-xs">{plugin?.pluginId}</code>
                                <span>{plugin?.version}</span>
                                {plugin ? <Badge variant="secondary">{CUSTOM_PLUGIN_TYPE_LABELS[plugin.type]}</Badge> : null}
                            </SheetDescription>
                        </div>
                    </div>
                    {plugin?.description ? <p className="text-sm text-muted-foreground">{plugin.description}</p> : null}
                </SheetHeader>
                <ScrollArea className="min-h-0 flex-1 px-4 pb-4">{renderBody()}</ScrollArea>
            </SheetContent>
        </Sheet>
    );
}
