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
import { AppContextBar, AppLayout, AppSidebar, ContentHeader, useLayoutSlots } from '@gravitee/graphene-core';
import { GioDeveloperPortalIcon } from '@gravitee/graphene-core/icons';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

/** Minimal app chrome for standalone `nx serve` only; the host provides the real shell when federated. */
export function LocalDevShell({ children }: { readonly children: ReactNode }) {
    const { slots } = useLayoutSlots();
    const navigate = useNavigate();

    return (
        <AppLayout
            defaultTheme="system"
            fullHeight
            viewMode={slots.viewMode}
            contextExpanded={slots.contextExpanded}
            contextSidebar={slots.contextSidebar}
            contentVariant={slots.contentVariant}
            breadcrumbs={slots.breadcrumbs}
            navigation={slots.navigation}
            appLabel="Developer Portals"
            sidebar={<AppSidebar renderNavigation={() => slots.navigation} />}
            header={
                <ContentHeader
                    appContext={
                        <AppContextBar
                            onLogoClick={() => navigate('/')}
                            apps={[{ key: 'portals', label: 'Developer Portals', icon: <GioDeveloperPortalIcon /> }]}
                            activeAppKey="portals"
                        />
                    }
                />
            }
        >
            {children}
        </AppLayout>
    );
}
