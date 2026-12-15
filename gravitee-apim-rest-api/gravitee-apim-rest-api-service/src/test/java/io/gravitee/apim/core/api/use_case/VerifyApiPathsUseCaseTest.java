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
package io.gravitee.apim.core.api.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api.model.Path;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class VerifyApiPathsUseCaseTest {

    private static final List<Path> PATHS = List.of(Path.builder().path("/echo/").build());

    private final VerifyApiPathDomainService domainService = mock(VerifyApiPathDomainService.class);
    private final VerifyApiPathsUseCase useCase = new VerifyApiPathsUseCase(domainService);

    @BeforeEach
    void setUp() {
        GraviteeContext.setCurrentOrganization("org");
        GraviteeContext.setCurrentEnvironment("env");
        when(domainService.validateAndSanitize(any())).thenAnswer(invocation -> Validator.Result.ofValue(invocation.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void should_pass_the_caller_to_the_path_check() {
        useCase.execute(new VerifyApiPathsUseCase.Request("api", PATHS, "user"));

        assertThat(capturedInput().caller()).isEqualTo(new VerifyApiPathDomainService.Caller("org", "user"));
    }

    @Test
    void should_check_without_user_when_the_request_has_none() {
        useCase.execute(new VerifyApiPathsUseCase.Request("api", PATHS));

        assertThat(capturedInput().caller().userId()).isNull();
    }

    private VerifyApiPathDomainService.Input capturedInput() {
        var captor = ArgumentCaptor.forClass(VerifyApiPathDomainService.Input.class);
        verify(domainService).validateAndSanitize(captor.capture());
        return captor.getValue();
    }
}
