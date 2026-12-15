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
import { useLayoutConfig } from '@gravitee/graphene-core';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { MemoryRouter, Route, Routes, useLocation, useNavigate, type NavigateFunction } from 'react-router-dom';

import { licenseService } from '@gravitee/gamma-modules-sdk';

import { ShellLayout } from './ShellLayout';
import { EnvironmentGuard } from '../../features/environment';
import { useEnvironmentStore } from '../../features/environment/environment.store';
import { useModulesStore, type GammaModule } from '../../features/modules';
import type { ModuleListStatus } from '../../features/modules/modules.store';
import { EnvironmentRenderProbe } from '../../testing/EnvironmentRenderProbe';
import { resetAllStores, seedBootstrap, seedEnvironments, seedUser } from '../../testing/helpers';

const MODULES: GammaModule[] = [{ id: 'apim', name: 'API Management', version: '1.0.0', remoteName: 'apim', exposedModule: 'Module' }];

function NavigateHandle({ onReady }: { readonly onReady: (navigate: NavigateFunction) => void }) {
    onReady(useNavigate());
    return null;
}

/** The menu items outside "More from Gravitee": Home, the account module and the products the organization has. */
function ownMenuItems(): HTMLElement[] {
    const more = screen.queryByRole('group', { name: 'More from Gravitee' });
    return screen.getAllByRole('menuitem').filter(item => !more?.contains(item));
}

describe('ShellLayout environment switching', () => {
    let renders: Array<{ pathname: string; environmentId: string }> = [];
    let navigate: NavigateFunction;

    beforeEach(() => {
        resetAllStores();
        seedBootstrap();
        seedEnvironments();
        renders = [];
    });

    /** Mirrors AppRoutes: the guard sits between the shell and the module area. */
    function renderShell(initialPath: string) {
        return render(
            <MemoryRouter initialEntries={[initialPath]}>
                <NavigateHandle onReady={n => (navigate = n)} />
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES} />}>
                        <Route element={<EnvironmentGuard />}>
                            <Route
                                path="*"
                                element={
                                    <EnvironmentRenderProbe
                                        onRender={(pathname, environmentId) => renders.push({ pathname, environmentId })}
                                    />
                                }
                            />
                        </Route>
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
    }

    function mismatchedRenders() {
        return renders.filter(r => {
            const hrid = /^\/environments\/([^/]+)/.exec(r.pathname)?.[1];
            return hrid === 'env-1' ? r.environmentId !== 'env-1-id' : hrid === 'env-2' && r.environmentId !== 'env-2-id';
        });
    }

    async function switchToEnvironment2() {
        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: /Switch environment/ }));
        await user.click(await screen.findByText('Environment 2'));
    }

    it('should land on the module root when switching from a deep module page', async () => {
        renderShell('/environments/env-1/apim/apis/api-1/endpoints');

        await switchToEnvironment2();

        await waitFor(() => expect(renders.at(-1)?.pathname).toBe('/environments/env-2/apim'));
    });

    it('should land on the host area root when switching from a deep host page', async () => {
        renderShell('/environments/env-1/tasks/task-1');

        await switchToEnvironment2();

        await waitFor(() => expect(renders.at(-1)?.pathname).toBe('/environments/env-2/tasks'));
    });

    it('should expose the theme options in the header account menu', async () => {
        const user = userEvent.setup();
        seedUser();
        renderShell('/environments/env-1/home');

        await user.click(await screen.findByRole('button', { name: 'Account menu' }));

        expect(screen.getByRole('menuitemradio', { name: 'Light' })).toBeTruthy();
        expect(screen.getByRole('menuitemradio', { name: 'Dark' })).toBeTruthy();
        expect(screen.getByRole('menuitemradio', { name: 'System' })).toBeTruthy();
    });

    it('should keep my-account when switching environments', async () => {
        renderShell('/environments/env-1/my-account');

        await switchToEnvironment2();

        await waitFor(() => expect(renders.at(-1)?.pathname).toBe('/environments/env-2/my-account'));
    });

    it('should never render the new environment path while the store still holds the previous environment', async () => {
        renderShell('/environments/env-1/apim/apis/api-1/endpoints');

        await switchToEnvironment2();

        await waitFor(() => expect(renders.at(-1)?.pathname).toBe('/environments/env-2/apim'));
        expect(mismatchedRenders()).toEqual([]);
    });

    it('should never pair a restored environment path with the environment left behind, on back navigation', async () => {
        renderShell('/environments/env-1/apim/apis/api-1/endpoints');
        await switchToEnvironment2();
        await waitFor(() => expect(renders.at(-1)?.pathname).toBe('/environments/env-2/apim'));

        await act(async () => {
            navigate(-1);
        });

        await waitFor(() => expect(useEnvironmentStore.getState().environmentId).toBe('env-1-id'));
        expect(mismatchedRenders()).toEqual([]);
    });

    it('should never pair a deep-linked environment path with the environment seeded at startup', async () => {
        renderShell('/environments/env-2/apim/apis/api-1/endpoints');

        await waitFor(() => expect(useEnvironmentStore.getState().environmentId).toBe('env-2-id'));
        expect(mismatchedRenders()).toEqual([]);
    });

    it('should update the environment store when switching', async () => {
        renderShell('/environments/env-1/apim/apis/api-1/endpoints');

        await switchToEnvironment2();

        await waitFor(() => expect(useEnvironmentStore.getState().currentEnvironment?.id).toBe('env-2-id'));
    });
});

describe('ShellLayout app switcher', () => {
    beforeEach(() => {
        resetAllStores();
        seedBootstrap();
        seedEnvironments();
    });

    function renderPortalsSwitcher() {
        const modules: GammaModule[] = [
            { id: 'portals', name: 'Developer Portals', version: '1.0.0', remoteName: 'portals', exposedModule: 'Module' },
        ];
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={modules} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
    }

    it('should list the products in catalog order, AI Gateway first, whatever order the backend returns the modules in', async () => {
        const backendOrder: GammaModule[] = ['edge', 'aim', 'portals', 'apim', 'aihub', 'esm', 'platform', 'authz'].map(id => ({
            id,
            name: `${id} plugin`,
            version: '1.0.0',
            remoteName: id,
            exposedModule: 'Module',
        }));
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={backendOrder} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        const items = await screen.findAllByRole('menuitem');
        expect(items.map(item => item.textContent)).toEqual(
            [
                'Home',
                'AI Gateway',
                'Agent Management',
                'API Management',
                'Event Stream Management',
                'Authorization Management',
                'Developer Portals',
                'Edge Management',
                'Platform Management',
            ].map(label => expect.stringMatching(`^${label}`)),
        );
    });

    it('should set Home apart from the products', async () => {
        const modules: GammaModule[] = [{ id: 'apim', name: 'apim plugin', version: '1.0.0', remoteName: 'apim', exposedModule: 'Module' }];
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={modules} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        const menu = await screen.findByRole('menu');
        expect(within(menu).getAllByRole('separator')[0]).toBeTruthy();
    });

    it('should open Developer Portals in a new tab on the classic console portal editor', async () => {
        const open = jest.spyOn(window, 'open').mockImplementation(() => null);

        const modules: GammaModule[] = [
            { id: 'apim', name: 'API Management', version: '1.0.0', remoteName: 'apim', exposedModule: 'Module' },
            { id: 'portals', name: 'Developer Portals', version: '1.0.0', remoteName: 'portals', exposedModule: 'Module' },
        ];
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={modules} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: 'Home' }));
        await user.click(await screen.findByRole('menuitem', { name: /Developer Portals/ }));

        expect(open).toHaveBeenCalledWith('http://console.test/#!/env-1/_portal/navigation', '_blank', 'noopener,noreferrer');
        open.mockRestore();
    });

    it('should open Developer Portals in a new tab on cmd+Enter, though the classic console is on another origin', async () => {
        const open = jest.spyOn(window, 'open').mockImplementation(() => null);
        renderPortalsSwitcher();

        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: 'Home' }));
        const portals = await screen.findByRole('menuitem', { name: /Developer Portals/ });
        act(() => portals.focus());
        await user.keyboard('{Meta>}{Enter}{/Meta}');

        expect(open).toHaveBeenCalledTimes(1);
        expect(open).toHaveBeenCalledWith('http://console.test/#!/env-1/_portal/navigation', '_blank', expect.stringContaining('noopener'));
        open.mockRestore();
    });

    it('should link Developer Portals to the classic console portal editor its click opens', async () => {
        renderPortalsSwitcher();

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        expect((await screen.findByRole('menuitem', { name: /Developer Portals/ })).closest('a')?.getAttribute('href')).toBe(
            'http://console.test/#!/env-1/_portal/navigation',
        );
    });

    it('should not link Developer Portals when the classic console URL is not configured', async () => {
        seedBootstrap({ consoleUrl: undefined });
        renderPortalsSwitcher();

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        expect((await screen.findByRole('menuitem', { name: /Developer Portals/ })).closest('a')).toBeNull();
    });

    it('should link each app to its page under the router base path, so it can be opened in a new tab', async () => {
        const user = userEvent.setup();
        render(
            <MemoryRouter basename="/console" initialEntries={['/console/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        await user.click(await screen.findByRole('button', { name: 'Home' }));

        expect((await screen.findByRole('menuitem', { name: /Home/ })).closest('a')?.getAttribute('href')).toBe(
            '/console/environments/env-1/home',
        );
        expect(
            screen
                .getByRole('menuitem', { name: /API Management/ })
                .closest('a')
                ?.getAttribute('href'),
        ).toBe('/console/environments/env-1/apim');
    });
});

describe('ShellLayout app switcher, with products the organization does not have', () => {
    const EVERY_PRODUCT = ['aihub', 'aim', 'apim', 'esm', 'authz', 'portals', 'edge', 'platform'];
    const CROSS_SELL = 'utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=aihub&utm_medium=product';
    const OVERVIEW_URLS: Array<[string, string]> = [
        ['Agent Management', `https://www.gravitee.io/platform/ai-agent-management?${CROSS_SELL}&utm_content=agent-management`],
        ['API Management', `https://www.gravitee.io/platform/api-management?${CROSS_SELL}&utm_content=apim`],
        ['Event Stream Management', `https://www.gravitee.io/platform/kafka-gateway?${CROSS_SELL}&utm_content=kafkagateway`],
        ['Authorization Management', `https://www.gravitee.io/platform/authorization-management?${CROSS_SELL}&utm_content=auth-management`],
        ['Edge Management', 'https://documentation.gravitee.io/edge-management/get-started/edge-management-overview'],
        ['Identity and Access Management', `https://www.gravitee.io/platform/ai-identity-access-management?${CROSS_SELL}&utm_content=iam`],
    ];

    beforeEach(() => {
        resetAllStores();
        seedBootstrap();
        seedEnvironments();
    });

    function LocationProbe() {
        return <span data-testid="location">{useLocation().pathname}</span>;
    }

    function renderShellWith(moduleIds: readonly string[], path = '/environments/env-1/home') {
        const modules: GammaModule[] = moduleIds.map(id => ({
            id,
            name: `${id} plugin`,
            version: '1.0.0',
            remoteName: id,
            exposedModule: 'Module',
        }));
        render(
            <MemoryRouter initialEntries={[path]}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={modules} />}>
                        <Route path="*" element={<LocationProbe />} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
    }

    async function openAppSwitcher(activeAppLabel = 'Home') {
        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: activeAppLabel }));
        await screen.findByRole('menu');
        return user;
    }

    function overviewHref(label: string): string | null | undefined {
        return screen
            .getByRole('menuitem', { name: `${label}, opens its overview in a new tab` })
            .closest('a')
            ?.getAttribute('href');
    }

    function itemTexts(container: HTMLElement): string[] {
        return within(container)
            .getAllByRole('menuitem')
            .map(item => item.textContent ?? '');
    }

    it('should list the products the organization has under Your products, and the others under More from Gravitee', async () => {
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        const yours = screen.getByRole('group', { name: 'Your products' });
        expect(itemTexts(yours)).toEqual(['AI Gateway', 'Platform Management'].map(label => expect.stringMatching(`^${label}`)));
        const more = screen.getByRole('group', { name: 'More from Gravitee' });
        expect(itemTexts(more)).toEqual(
            [
                'Agent Management',
                'API Management',
                'Event Stream Management',
                'Authorization Management',
                'Developer Portals',
                'Edge Management',
                'Identity and Access Management',
            ].map(label => expect.stringMatching(`^${label}`)),
        );
    });

    describe('with AI Gateway alone', () => {
        const license = { tier: 'ai-gateway-free', packs: [], features: [] };

        afterEach(() => act(() => licenseService.setLicense(null)));

        it('should offer only the products with an overview page of their own', async () => {
            licenseService.setLicense(license);
            renderShellWith(['aihub'], '/environments/env-1/aihub');

            await openAppSwitcher('AI Gateway');

            expect(itemTexts(screen.getByRole('group', { name: 'More from Gravitee' }))).toEqual(
                ['Agent Management', 'API Management', 'Event Stream Management', 'Authorization Management', 'Edge Management'].map(
                    label => expect.stringMatching(`^${label}`),
                ),
            );
        });

        it.each([
            ['ai-gateway-free', 'Free'],
            ['ai-gateway-team', 'Team'],
        ])('should show the plan of the %s tier beside AI Gateway, and leave Home out', async (tier, plan) => {
            licenseService.setLicense({ ...license, tier });
            renderShellWith(['aihub'], '/environments/env-1/aihub');

            await openAppSwitcher('AI Gateway');

            expect(within(screen.getByRole('menuitem', { name: /^AI Gateway/ })).getByText(plan)).toBeTruthy();
            expect(screen.queryByRole('menuitem', { name: /^Home/ })).toBeNull();
        });

        it('should still name Home while one of its pages is open', async () => {
            licenseService.setLicense(license);
            renderShellWith(['aihub']);

            expect(screen.getByRole('button', { name: 'Home' })).toBeTruthy();
        });
    });

    it('should show no plan on another tier', async () => {
        renderShellWith(['aihub', 'platform'], '/environments/env-1/aihub');

        await openAppSwitcher('AI Gateway');

        expect(screen.getByRole('menuitem', { name: /^AI Gateway/ }).textContent).not.toMatch(/Free|Team/);
    });

    it('should keep Home pinned above both sections', async () => {
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        const home = screen.getByRole('menuitem', { name: /^Home/ });
        const yours = screen.getByRole('group', { name: 'Your products' });
        expect(yours.contains(home)).toBe(false);
        expect(home.compareDocumentPosition(yours) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('should describe AI Gateway by its product tagline', async () => {
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        expect(screen.getByRole('menuitem', { name: /^AI Gateway/ }).textContent).toContain(
            'One endpoint for models and MCP tools, with access and budgets',
        );
    });

    it('should show AI Gateway with an icon of its own, not the one of a module the console does not know', async () => {
        renderShellWith(['aihub', 'zeta']);

        await openAppSwitcher();

        const iconOf = (name: RegExp) => screen.getByRole('menuitem', { name }).querySelector('svg')?.outerHTML;
        expect(iconOf(/^AI Gateway/)).toBeDefined();
        expect(iconOf(/^AI Gateway/)).not.toBe(iconOf(/^zeta plugin/));
    });

    it('should open a product the organization does not have on its overview, in a new tab', async () => {
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        const link = screen.getByRole('menuitem', { name: 'Agent Management, opens its overview in a new tab' }).closest('a');
        expect(link?.getAttribute('target')).toBe('_blank');
        expect(link?.getAttribute('rel')).toContain('noopener');
        expect(screen.getByRole('group', { name: 'More from Gravitee' }).textContent).not.toMatch(/upgrade/i);
    });

    it.each(OVERVIEW_URLS)('should link %s to its overview page', async (label, url) => {
        renderShellWith(['platform', 'aihub'], '/environments/env-1/aihub');

        await openAppSwitcher('AI Gateway');

        expect(overviewHref(label)).toBe(url);
    });

    it.each([
        ['/environments/env-1/platform', 'Platform Management', 'platform'],
        ['/environments/env-1/home', 'Home', 'gamma-console'],
    ])('should credit a click on an overview link from %s to the app the user is in', async (path, activeAppLabel, source) => {
        renderShellWith(['platform', 'aihub'], path);

        await openAppSwitcher(activeAppLabel);

        const crossSell = `utm_campaign=61447086-AI%20Hub%20Product%20Cross-sell&utm_source=${source}&utm_medium=product`;
        expect(overviewHref('API Management')).toBe(`https://www.gravitee.io/platform/api-management?${crossSell}&utm_content=apim`);
        expect(overviewHref('Identity and Access Management')).toBe(
            `https://www.gravitee.io/platform/ai-identity-access-management?${crossSell}&utm_content=iam`,
        );
        expect(overviewHref('Edge Management')).toBe(
            'https://documentation.gravitee.io/edge-management/get-started/edge-management-overview',
        );
    });

    it.each(['AI Gateway', 'Developer Portals', 'Platform Management'])(
        'should still offer %s, which has no overview page of its own, linking to the Gravitee website',
        async label => {
            renderShellWith(['apim']);

            await openAppSwitcher();

            expect(
                screen
                    .getByRole('menuitem', { name: `${label}, opens its overview in a new tab` })
                    .closest('a')
                    ?.getAttribute('href'),
            ).toBe('https://www.gravitee.io');
        },
    );

    it('should describe Identity and Access Management, which has no module, by its tagline', async () => {
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        expect(screen.getByRole('menuitem', { name: /^Identity and Access Management/ }).textContent).toContain(
            'Sign-in and access for people and AI agents',
        );
    });

    it('should show Identity and Access Management with an icon of its own, not the one of a module the console does not know', async () => {
        renderShellWith(['aihub', 'zeta']);

        await openAppSwitcher();

        const iconOf = (name: RegExp) => screen.getByRole('menuitem', { name }).querySelector('svg')?.outerHTML;
        expect(iconOf(/^Identity and Access Management/)).toBeDefined();
        expect(iconOf(/^Identity and Access Management/)).not.toBe(iconOf(/^zeta plugin/));
    });

    it('should offer the products with no overview page of their own, when they are the only ones the organization does not have', async () => {
        renderShellWith(['aihub', 'aim', 'apim', 'esm', 'authz']);

        await openAppSwitcher();

        expect(itemTexts(screen.getByRole('group', { name: 'More from Gravitee' }))).toEqual(
            ['Developer Portals', 'Edge Management', 'Platform Management', 'Identity and Access Management'].map(label =>
                expect.stringMatching(`^${label}`),
            ),
        );
    });

    it('should open a product the organization has in the console', async () => {
        renderShellWith(['platform', 'aihub']);

        const user = await openAppSwitcher();
        const aiGateway = screen.getByRole('menuitem', { name: /^AI Gateway/ });
        expect(aiGateway.closest('a')?.getAttribute('href')).toBe('/environments/env-1/aihub');
        await user.click(aiGateway);

        await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/environments/env-1/aihub'));
    });

    it('should show no sections when the organization has every product', async () => {
        renderShellWith(EVERY_PRODUCT);

        await openAppSwitcher();

        expect(screen.queryByText('Your products')).toBeNull();
        expect(screen.queryByText('More from Gravitee')).toBeNull();
        expect(screen.queryByRole('menuitem', { name: /opens its overview in a new tab/ })).toBeNull();
        expect(screen.getAllByRole('menuitem')).toHaveLength(EVERY_PRODUCT.length + 1);
    });

    it('should offer no other product, and show no sections, when the installation turns product links off', async () => {
        seedBootstrap({ productLinksEnabled: false });
        renderShellWith(['platform', 'aihub']);

        await openAppSwitcher();

        expect(screen.queryByText('Your products')).toBeNull();
        expect(screen.queryByText('More from Gravitee')).toBeNull();
        expect(screen.queryByRole('menuitem', { name: /Identity and Access Management/ })).toBeNull();
        expect(screen.getAllByRole('menuitem').map(item => item.textContent)).toEqual(
            ['Home', 'AI Gateway', 'Platform Management'].map(label => expect.stringMatching(`^${label}`)),
        );
    });

    it.each<ModuleListStatus>(['pending', 'failed'])(
        'should list only the modules the console has, without sections, while the module list is %s',
        async listStatus => {
            useModulesStore.setState({ listStatus });
            renderShellWith(['apim']);

            await openAppSwitcher();

            expect(screen.queryByText('More from Gravitee')).toBeNull();
            expect(screen.getAllByRole('menuitem').map(item => item.textContent)).toEqual(
                ['Home', 'API Management'].map(label => expect.stringMatching(`^${label}`)),
            );
        },
    );
});

describe('ShellLayout with Account Management', () => {
    const MODULES_WITH_CLOUD: GammaModule[] = [
        { id: 'apim', name: 'API Management', version: '1.0.0', remoteName: 'apim', exposedModule: 'Module' },
        { id: 'account', name: 'Account Management', version: '1.0.0', scope: 'account', remoteName: 'cloud', exposedModule: 'Module' },
    ];

    beforeEach(() => {
        resetAllStores();
        seedBootstrap();
        seedEnvironments();
    });

    function renderShellAt(path: string) {
        render(
            <MemoryRouter initialEntries={[path]}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES_WITH_CLOUD} />}>
                        <Route path="*" element={null} />
                    </Route>
                    <Route path="/account" element={<ShellLayout modules={MODULES_WITH_CLOUD} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
    }

    it('should pin Account Management in place of Home, and list Home first among the products', async () => {
        renderShellAt('/environments/env-1/home');

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        await screen.findAllByRole('menuitem');
        const items = ownMenuItems();
        expect(items.map(item => item.textContent)).toEqual(
            ['Account Management', 'Home', 'API Management'].map(label => expect.stringMatching(`^${label}`)),
        );
        const separator = within(screen.getByRole('menu')).getAllByRole('separator')[0];
        expect(items[0].compareDocumentPosition(separator) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
        expect(items[1].compareDocumentPosition(separator) & Node.DOCUMENT_POSITION_PRECEDING).toBeTruthy();
        expect(items[1].textContent).toContain('Overview and quick actions');
    });

    it('should keep Home pinned when the Cloud module is not deployed', async () => {
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        await screen.findAllByRole('menuitem');
        const items = ownMenuItems();
        expect(items.map(item => item.textContent)).toEqual(['Home', 'API Management'].map(label => expect.stringMatching(`^${label}`)));
        const separator = within(screen.getByRole('menu')).getAllByRole('separator')[0];
        expect(items[0].compareDocumentPosition(separator) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
        expect(screen.queryByRole('menuitem', { name: /Account Management/ })).toBeNull();
    });

    it('should pin any account module in place of Home, whatever its id', async () => {
        const modules: GammaModule[] = [
            { id: 'apim', name: 'API Management', version: '1.0.0', remoteName: 'apim', exposedModule: 'Module' },
            { id: 'billing', name: 'Billing', version: '1.0.0', scope: 'account', remoteName: 'billing', exposedModule: 'Module' },
        ];
        render(
            <MemoryRouter initialEntries={['/environments/env-1/home']}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={modules} />}>
                        <Route path="*" element={null} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        await screen.findAllByRole('menuitem');
        const items = ownMenuItems();
        expect(items.map(item => item.textContent)).toEqual(
            ['Billing', 'Home', 'API Management'].map(label => expect.stringMatching(`^${label}`)),
        );
        expect(items[0].closest('a')?.getAttribute('href')).toBe('/billing');
    });

    it('should link Account Management to the Cloud module', async () => {
        renderShellAt('/environments/env-1/home');

        await userEvent.setup().click(screen.getByRole('button', { name: 'Home' }));

        expect((await screen.findByRole('menuitem', { name: /Account Management/ })).closest('a')?.getAttribute('href')).toBe('/account');
    });

    it('should hide the environment selector in Account Management', () => {
        renderShellAt('/account/overview');

        expect(screen.getByRole('button', { name: 'Account Management' })).toBeTruthy();
        expect(screen.queryByRole('button', { name: /Switch environment/ })).toBeNull();
    });

    it('should link the other apps to the environment of the session from Account Management', async () => {
        useEnvironmentStore.setState({ currentEnvironment: useEnvironmentStore.getState().environments[1] });
        renderShellAt('/account/overview');

        await userEvent.setup().click(screen.getByRole('button', { name: 'Account Management' }));

        expect((await screen.findByRole('menuitem', { name: /^Home/ })).closest('a')?.getAttribute('href')).toBe(
            '/environments/env-2/home',
        );
        expect(
            screen
                .getByRole('menuitem', { name: /API Management/ })
                .closest('a')
                ?.getAttribute('href'),
        ).toBe('/environments/env-2/apim');
    });

    it('should keep the environment selector in the other apps', () => {
        renderShellAt('/environments/env-1/apim');

        expect(screen.getByRole('button', { name: /Switch environment/ })).toBeTruthy();
    });
});

describe('ShellLayout document title', () => {
    beforeEach(() => {
        resetAllStores();
        seedBootstrap();
        seedEnvironments();
        document.title = 'Gravitee Gamma';
    });

    function PageWithBreadcrumbs({ labels }: { readonly labels: readonly string[] }) {
        useLayoutConfig({ breadcrumbs: labels.map(label => ({ label })) }, [labels]);
        return null;
    }

    function renderShellAt(path: string, page: ReactNode) {
        return render(
            <MemoryRouter initialEntries={[path]}>
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES} />}>
                        <Route path="*" element={page} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
    }

    it('should name the tab after the page, most specific first, then the app', async () => {
        renderShellAt('/environments/env-1/apim/apis/api-1/overview', <PageWithBreadcrumbs labels={['API Proxies', 'Badge Demo']} />);

        await waitFor(() => expect(document.title).toBe('Badge Demo · API Proxies · API Management · Gravitee Gamma'));
    });

    it('should name the tab after the app while the module has not set breadcrumbs yet', async () => {
        renderShellAt('/environments/env-1/apim', null);

        await waitFor(() => expect(document.title).toBe('API Management · Gravitee Gamma'));
    });

    it('should leave the Home app out of host page titles', async () => {
        renderShellAt('/environments/env-1/tasks', <PageWithBreadcrumbs labels={['Tasks']} />);

        await waitFor(() => expect(document.title).toBe('Tasks · Gravitee Gamma'));
    });

    it('should follow in-app navigation without remounting the shell', async () => {
        let navigate!: NavigateFunction;
        render(
            <MemoryRouter initialEntries={['/environments/env-1/apim']}>
                <NavigateHandle onReady={n => (navigate = n)} />
                <Routes>
                    <Route path="/environments/:envHrid" element={<ShellLayout modules={MODULES} />}>
                        <Route path="apim/*" element={<PageWithBreadcrumbs labels={['API Proxies']} />} />
                        <Route path="tasks" element={<PageWithBreadcrumbs labels={['Tasks']} />} />
                    </Route>
                </Routes>
            </MemoryRouter>,
        );
        await waitFor(() => expect(document.title).toBe('API Proxies · API Management · Gravitee Gamma'));

        act(() => navigate('/environments/env-1/tasks'));

        await waitFor(() => expect(document.title).toBe('Tasks · Gravitee Gamma'));
    });

    it('should restore the previous title when the shell goes away', async () => {
        const { unmount } = renderShellAt('/environments/env-1/apim', <PageWithBreadcrumbs labels={['API Proxies']} />);
        await waitFor(() => expect(document.title).toBe('API Proxies · API Management · Gravitee Gamma'));

        unmount();

        expect(document.title).toBe('Gravitee Gamma');
    });

    it('should use a custom management title as the tab suffix', async () => {
        seedBootstrap({ managementTitle: 'ACME API Platform' });
        renderShellAt('/environments/env-1/tasks', <PageWithBreadcrumbs labels={['Tasks']} />);

        await waitFor(() => expect(document.title).toBe('Tasks · ACME API Platform'));
    });

    it('should trim a custom management title used as the tab suffix', async () => {
        seedBootstrap({ managementTitle: '  ACME API Platform  ' });
        renderShellAt('/environments/env-1/tasks', <PageWithBreadcrumbs labels={['Tasks']} />);

        await waitFor(() => expect(document.title).toBe('Tasks · ACME API Platform'));
    });

    it.each(['', '   '])('should keep Gravitee Gamma when the management title is blank (%j)', async managementTitle => {
        seedBootstrap({ managementTitle });
        renderShellAt('/environments/env-1/tasks', <PageWithBreadcrumbs labels={['Tasks']} />);

        await waitFor(() => expect(document.title).toBe('Tasks · Gravitee Gamma'));
    });

    it('should keep Gravitee Gamma when the management title is the backend default', async () => {
        seedBootstrap({ managementTitle: 'Gravitee.io Management' });
        renderShellAt('/environments/env-1/tasks', <PageWithBreadcrumbs labels={['Tasks']} />);

        await waitFor(() => expect(document.title).toBe('Tasks · Gravitee Gamma'));
    });
});
