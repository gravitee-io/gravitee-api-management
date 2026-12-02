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
package io.gravitee.apim.core.portal_page.model;

import jakarta.validation.constraints.NotNull;

public record StoplightConfiguration(@NotNull String tryItUrl, boolean showEndpointsAsSubmenu, boolean groupEndpointsByPath) implements
    OpenApiConfiguration {
    public StoplightConfiguration() {
        this("", false, true);
    }

    public StoplightConfiguration(String tryItUrl) {
        this(tryItUrl, false, true);
    }

    public StoplightConfiguration(String tryItUrl, boolean showEndpointsAsSubmenu) {
        this(tryItUrl, showEndpointsAsSubmenu, true);
    }

    @Override
    public Viewer viewer() {
        return Viewer.STOPLIGHT;
    }
}
