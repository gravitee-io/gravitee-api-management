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
package io.gravitee.gamma.rest.resources.settings;

import io.gravitee.gamma.rest.core.settings.SettingsFixture;
import io.gravitee.gamma.rest.core.settings.use_case.GetSettingsUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The settings use case, run for real against in-memory ports. */
@Configuration
class SettingsTestConfiguration {

    @Bean
    SettingsFixture settingsFixture() {
        return new SettingsFixture();
    }

    @Bean
    GetSettingsUseCase getSettingsUseCase(SettingsFixture settingsFixture) {
        return settingsFixture.getSettings;
    }
}
