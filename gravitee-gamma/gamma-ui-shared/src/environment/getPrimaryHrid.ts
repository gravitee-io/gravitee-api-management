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
/** The environment fields that name it: its technical id and its human-readable ids. */
export interface EnvironmentIdentity {
    readonly id: string;
    readonly hrids?: readonly string[];
}

/**
 * First human-readable id for URLs, or technical id when no hrids exist.
 */
export function getPrimaryHrid(environment: EnvironmentIdentity): string {
    const h = environment.hrids?.[0];
    return h ?? environment.id;
}
