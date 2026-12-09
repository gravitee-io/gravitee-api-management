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
package io.gravitee.gamma.rest.infra.config;

import io.gravitee.apim.core.UseCase;
import io.gravitee.gamma.rest.core.settings.port.service_provider.OtelStoragePort;
import io.gravitee.gamma.rest.infra.adapter.OtelStoragePortAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.env.Environment;

/**
 * Spring wiring for the settings of an organization. The longest session comes from the {@code LiveSessionSettingsPort}
 * of {@link GammaLiveSessionsConfiguration}, the one a start applies.
 *
 * @author GraviteeSource Team
 */
@Configuration
@ComponentScan(
    basePackages = "io.gravitee.gamma.rest.core.settings",
    includeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, value = UseCase.class)
)
public class GammaSettingsConfiguration {

    /** The environment the repository loader reads the repository types from. */
    @Bean
    public OtelStoragePort gammaOtelStoragePort(Environment environment) {
        return new OtelStoragePortAdapter(environment);
    }
}
