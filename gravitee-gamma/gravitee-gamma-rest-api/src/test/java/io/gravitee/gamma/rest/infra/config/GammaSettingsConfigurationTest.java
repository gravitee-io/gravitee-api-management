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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import inmemory.ParametersQueryServiceInMemory;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.event.query_service.EventLatestQueryService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.json.JsonSerializer;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.gamma.rest.core.settings.model.Settings;
import io.gravitee.gamma.rest.core.settings.use_case.GetSettingsUseCase;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.rest.api.model.parameters.Key;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * The settings on the beans of the module, with the live sessions configuration as {@code StandaloneConfiguration} imports
 * both: the repository types read from the configuration of the context, the longest session from the one a start applies.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GammaSettingsConfigurationTest {

    private static final String ONE_HOUR = "3600000";

    private AnnotationConfigApplicationContext gamma(Map<String, Object> configuration, String maxDuration) {
        var parent = new AnnotationConfigApplicationContext();
        parent.registerBean(ParametersQueryService.class, () -> parameters(maxDuration));
        for (var type : List.of(
            ApiCrudService.class,
            AuditDomainService.class,
            EventLatestQueryService.class,
            UserCrudService.class,
            GenericEventPublicationDomainService.class,
            JsonSerializer.class
        )) {
            registerMock(parent, type);
        }
        parent.refresh();
        var gamma = new AnnotationConfigApplicationContext();
        gamma.setParent(parent);
        gamma.getEnvironment().getPropertySources().addFirst(new MapPropertySource("gravitee.yml", configuration));
        gamma.register(GammaLiveSessionsConfiguration.class, GammaSettingsConfiguration.class);
        gamma.refresh();
        return gamma;
    }

    private static <T> void registerMock(AnnotationConfigApplicationContext context, Class<T> type) {
        context.registerBean(type, () -> mock(type));
    }

    private static ParametersQueryServiceInMemory parameters(String maxDuration) {
        var parameters = new ParametersQueryServiceInMemory();
        parameters.define(Parameter.builder().key(Key.LIVE_SESSIONS_MAX_DURATION.key()).value(maxDuration).build());
        return parameters;
    }

    private static Settings settingsOf(AnnotationConfigApplicationContext gamma) {
        return gamma.getBean(GetSettingsUseCase.class).execute(new GetSettingsUseCase.Input("organization-id")).settings();
    }

    @Test
    void should_prefer_the_legacy_keys() {
        var configuration = Map.<String, Object>of(
            "otel-traces.type",
            "none",
            "repositories.otel-traces.type",
            "elasticsearch",
            "otel-logs.type",
            "elasticsearch",
            "repositories.otel-logs.type",
            "none"
        );

        try (var gamma = gamma(configuration, ONE_HOUR)) {
            assertThat(settingsOf(gamma).otel()).isEqualTo(new Settings.Otel(false, true));
        }
    }

    @Test
    void should_read_the_configured_longest_session() {
        try (var gamma = gamma(Map.of(), "1800000")) {
            assertThat(settingsOf(gamma).liveSessions()).isEqualTo(new Settings.LiveSessions(1_800_000));
        }
    }
}
