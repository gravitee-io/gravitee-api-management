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
import type { AppDefinition } from '@gravitee/graphene-core';
import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { ShellAppContextBar } from './ShellAppContextBar';

describe('ShellAppContextBar app switcher keyboard', () => {
    let open: jest.SpyInstance;

    beforeEach(() => {
        open = jest.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        open.mockRestore();
    });

    function renderSwitcher(apiManagementHref: string, onAppChange: (key: string) => void = jest.fn()) {
        const apps: AppDefinition[] = [
            { key: 'gamma-console', label: 'Home', icon: null, href: '/environments/env-1/home', pinned: true },
            { key: 'apim', label: 'API Management', icon: null, href: apiManagementHref },
        ];
        render(
            <ShellAppContextBar
                apps={apps}
                otherProducts={[]}
                activeAppKey="gamma-console"
                onAppChange={onAppChange}
                activeEnvironmentKey="env-1"
                onEnvironmentChange={jest.fn()}
            />,
        );
    }

    async function pressOnApiManagement(keys: string) {
        const user = userEvent.setup();
        await user.click(screen.getByRole('button', { name: 'Home' }));
        const item = await screen.findByRole('menuitem', { name: 'API Management' });
        act(() => item.focus());
        await user.keyboard(keys);
    }

    it.each(['Meta', 'Control', 'Shift'])(
        'should open the app on the console in a new tab on %s+Enter, without leaving the page',
        async modifier => {
            const onAppChange = jest.fn();
            renderSwitcher('/environments/env-1/apim', onAppChange);

            await pressOnApiManagement(`{${modifier}>}{Enter}{/${modifier}}`);

            expect(open).toHaveBeenCalledTimes(1);
            expect(open).toHaveBeenCalledWith('/environments/env-1/apim', '_blank', 'noopener');
            expect(onAppChange).not.toHaveBeenCalled();
        },
    );

    it.each(['javascript:alert(1)', 'https://example.com/', '//example.com/environments/env-1/apim'])(
        'should not open %s, which is not on the console, on cmd+Enter, but select the app as Enter does',
        async href => {
            const onAppChange = jest.fn();
            renderSwitcher(href, onAppChange);

            await pressOnApiManagement('{Meta>}{Enter}{/Meta}');

            expect(open).not.toHaveBeenCalled();
            expect(onAppChange).toHaveBeenCalledWith('apim');
        },
    );
});
