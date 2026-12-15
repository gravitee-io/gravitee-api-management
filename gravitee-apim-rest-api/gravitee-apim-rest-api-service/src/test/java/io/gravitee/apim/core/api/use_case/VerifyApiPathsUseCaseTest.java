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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class VerifyApiPathsUseCaseTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final List<Path> PATHS = List.of(Path.builder().path("/echo/").build());

    private final VerifyApiPathDomainService verifyApiPathDomainService = mock(VerifyApiPathDomainService.class);
    private final VerifyApiPathsUseCase useCase = new VerifyApiPathsUseCase(verifyApiPathDomainService);

    @BeforeEach
    void setUp() {
        GraviteeContext.setCurrentOrganization(ORGANIZATION_ID);
        GraviteeContext.setCurrentEnvironment(ENVIRONMENT_ID);
        when(verifyApiPathDomainService.validateAndSanitize(any())).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void should_check_the_paths_on_behalf_of_the_requesting_user() {
        useCase.execute(new VerifyApiPathsUseCase.Request("api-id", PATHS, "user-id"));

        assertThat(checkedInput().caller()).isEqualTo(new VerifyApiPathDomainService.Caller(ORGANIZATION_ID, "user-id"));
    }

    @Test
    void should_check_the_paths_without_a_user_when_the_request_names_none() {
        var response = useCase.execute(new VerifyApiPathsUseCase.Request("api-id", PATHS));

        assertThat(checkedInput().caller().userId()).isNull();
        assertThat(checkedInput().paths()).isEqualTo(PATHS);
        assertThat(response.paths()).isEqualTo(PATHS);
    }

    private VerifyApiPathDomainService.Input checkedInput() {
        var input = ArgumentCaptor.forClass(VerifyApiPathDomainService.Input.class);
        verify(verifyApiPathDomainService).validateAndSanitize(input.capture());
        return input.getValue();
    }
}
