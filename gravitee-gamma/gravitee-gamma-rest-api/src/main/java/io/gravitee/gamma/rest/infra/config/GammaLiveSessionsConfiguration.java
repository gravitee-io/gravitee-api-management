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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleListener;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.json.JsonSerializer;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.gamma.rest.core.live_session.domain_service.EndLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionSettingsPort;
import io.gravitee.gamma.rest.infra.adapter.GammaLiveSessionRepositoryAdapter;
import io.gravitee.gamma.rest.infra.adapter.LiveSessionOverlayPortAdapter;
import io.gravitee.gamma.rest.infra.adapter.LiveSessionSettingsPortAdapter;
import io.gravitee.gamma.rest.infra.adapter.LiveSessionsApiLifecycleListenerAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Lazy;

/**
 * Spring wiring for the live sessions domain. {@code @Lazy} on the SPI, as in {@link GammaGuardrailsConfiguration}: the
 * repository plugin handler registers it after the refresh of the rest-api context.
 *
 * @author GraviteeSource Team
 */
@Configuration
@ComponentScan(
    basePackages = "io.gravitee.gamma.rest.core.live_session",
    includeFilters = {
        @ComponentScan.Filter(type = FilterType.ANNOTATION, value = DomainService.class),
        @ComponentScan.Filter(type = FilterType.ANNOTATION, value = UseCase.class),
    }
)
public class GammaLiveSessionsConfiguration {

    @Bean
    public LiveSessionRepository gammaLiveSessionRepositoryPort(
        @Lazy io.gravitee.repository.management.api.LiveSessionRepository liveSessionRepository
    ) {
        return new GammaLiveSessionRepositoryAdapter(liveSessionRepository);
    }

    @Bean
    public LiveSessionOverlayPort gammaLiveSessionOverlayPort(
        GenericEventPublicationDomainService genericEventPublicationDomainService,
        JsonSerializer jsonSerializer
    ) {
        return new LiveSessionOverlayPortAdapter(genericEventPublicationDomainService, jsonSerializer);
    }

    @Bean
    public LiveSessionSettingsPort gammaLiveSessionSettingsPort(ParametersQueryService parametersQueryService) {
        return new LiveSessionSettingsPortAdapter(parametersQueryService);
    }

    /**
     * Collected by APIM with the other {@link ApiLifecycleListener}s, so stopping an API ends its running session, and
     * deleting an API ends and deletes its sessions.
     */
    @Bean
    public ApiLifecycleListener gammaLiveSessionsApiLifecycleListener(
        LiveSessionRepository gammaLiveSessionRepositoryPort,
        EndLiveSessionDomainService endLiveSessionDomainService
    ) {
        return new LiveSessionsApiLifecycleListenerAdapter(gammaLiveSessionRepositoryPort, endLiveSessionDomainService);
    }
}
