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
package io.gravitee.apim.core.portal.use_case;

import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_ACCESS_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_DEFAULT_AT_ROOT;
import static io.gravitee.rest.api.model.parameters.ParameterReferenceType.ENVIRONMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.portal.domain_service.PortalUiContextDomainService;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.apim.core.portal.use_case.ResolvePortalUiUseCase.Entry;
import io.gravitee.apim.core.portal.use_case.ResolvePortalUiUseCase.Selection;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ResolvePortalUiUseCaseTest {

    private final ParametersQueryService parameters = mock(ParametersQueryService.class);
    private final PortalUiContextDomainService contexts = mock(PortalUiContextDomainService.class);
    private final ResolvePortalUiUseCase useCase = new ResolvePortalUiUseCase(parameters, contexts);

    @ParameterizedTest
    @CsvSource(
        {
            "false, , CLASSIC, UNAVAILABLE",
            "false, true, CLASSIC, UNAVAILABLE",
            "false, false, CLASSIC, UNAVAILABLE",
            "true, , DEPLOYMENT_DEFAULT, NEXT",
            "true, false, CLASSIC, NEXT",
            "true, true, NEXT, NEXT",
        }
    )
    void should_select_the_requested_ui_in_the_resolved_environment(boolean enabled, String preference, Selection root, Selection next) {
        var context = new ExecutionContext("org", "env");
        configure("env", enabled, preference);

        assertThat(useCase.execute(new PortalHost("env.example.org"), context, Entry.ROOT, null)).isEqualTo(root);
        assertThat(useCase.execute(new PortalHost("env.example.org"), context, Entry.NEXT, null)).isEqualTo(next);
        assertThat(useCase.execute(new PortalHost("env.example.org"), context, Entry.CLASSIC, null)).isEqualTo(Selection.CLASSIC);
    }

    @Test
    void should_keep_opposite_preferences_separate_on_the_same_control_plane() {
        configure("a", true, "true");
        configure("b", true, "false");

        assertThat(useCase.execute(new PortalHost("a.example.org"), new ExecutionContext("org", "a"), Entry.ROOT, null)).isEqualTo(
            Selection.NEXT
        );
        assertThat(useCase.execute(new PortalHost("b.example.org"), new ExecutionContext("org", "b"), Entry.ROOT, null)).isEqualTo(
            Selection.CLASSIC
        );
    }

    private void configure(String environment, boolean enabled, String preference) {
        var context = new ExecutionContext("org", environment);
        when(contexts.lookup(new PortalHost(environment + ".example.org"), context, null)).thenReturn(
            new PortalUiContextDomainService.Address(
                true,
                Optional.of(new PortalUiContextDomainService.UiContext(context, Optional.empty()))
            )
        );
        var scope = new ParameterContext(environment, "org", ENVIRONMENT);
        when(parameters.findAsBoolean(PORTAL_NEXT_ACCESS_ENABLED, scope)).thenReturn(enabled);
        when(parameters.findAsString(PORTAL_NEXT_DEFAULT_AT_ROOT, scope)).thenReturn(preference);
    }
}
