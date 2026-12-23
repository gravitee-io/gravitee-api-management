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
import { Navigate } from 'react-router-dom';

import { getPrimaryHrid } from '@gravitee/gamma-ui-shared/environment';

import { useEnvironmentStore } from './environment.store';
import { EnvironmentsLoadFailed } from './EnvironmentsLoadFailed';

/**
 * Sends users to the landing page, "home" by default, of the environment they are currently working in when the URL has no
 * environment segment (e.g. clicking the logo, legacy `/`, or unknown paths under the protected area),
 * so that navigating home does not silently switch them to another environment.
 * Falls back to the first environment when none has been selected yet.
 */
export function RootRedirect({ landing = 'home' }: { readonly landing?: string }) {
    const environments = useEnvironmentStore(s => s.environments);
    const currentEnvironment = useEnvironmentStore(s => s.currentEnvironment);
    const loading = useEnvironmentStore(s => s.loading);
    const error = useEnvironmentStore(s => s.error);
    const loadFailed = useEnvironmentStore(s => s.loadFailed);

    if (loadFailed) {
        // No shell around this page: the message is its main content, alone in the middle.
        return (
            <main className="flex min-h-svh items-center justify-center p-4">
                <EnvironmentsLoadFailed />
            </main>
        );
    }

    if (error) {
        return (
            <p role="alert" className="text-destructive p-4">
                {error.message}
            </p>
        );
    }

    if (!environments.length) {
        if (loading) return <p>Loading environments…</p>;
        return (
            <p role="alert" className="text-destructive p-4">
                No environments available.
            </p>
        );
    }

    const hrid = getPrimaryHrid(currentEnvironment ?? environments[0]!);
    return <Navigate to={`/environments/${hrid}/${landing}`} replace />;
}
