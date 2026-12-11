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
package io.gravitee.apim.core.subscription_form.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fixtures.core.model.SubscriptionFormFixtures;
import inmemory.ApiMetadataQueryServiceInMemory;
import inmemory.SubscriptionFormElResolverInMemory;
import inmemory.SubscriptionFormQueryServiceInMemory;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.subscription_form.exception.SubscriptionFormApiNotAssignedException;
import io.gravitee.apim.core.subscription_form.exception.SubscriptionFormNotFoundException;
import io.gravitee.apim.core.subscription_form.model.SubscriptionForm;
import io.gravitee.apim.core.subscription_form.model.SubscriptionFormId;
import io.gravitee.apim.infra.domain_service.subscription_form.GraviteeElSubscriptionFormExpressionResolverDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.subscription_form.SubscriptionFormElResolverDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.subscription_form.SubscriptionFormSchemaGeneratorImpl;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetSubscriptionFormUseCaseTest {

    private final SubscriptionFormQueryServiceInMemory queryService = new SubscriptionFormQueryServiceInMemory();
    private final SubscriptionFormElResolverInMemory elResolver = new SubscriptionFormElResolverInMemory();
    private GetSubscriptionFormUseCase useCase;

    @BeforeEach
    void setUp() {
        queryService.reset();
        elResolver.reset();
        useCase = new GetSubscriptionFormUseCase(queryService, new SubscriptionFormSchemaGeneratorImpl(), elResolver);
    }

    @Test
    void should_return_the_form_whether_enabled_or_not() {
        var disabledForm = SubscriptionFormFixtures.aSubscriptionForm();
        queryService.initWith(List.of(disabledForm));

        var result = useCase.execute(new GetSubscriptionFormUseCase.Input(disabledForm.getEnvironmentId(), disabledForm.getId(), null));

        assertThat(result.subscriptionForm()).isEqualTo(disabledForm);
        assertThat(result.resolvedOptions()).isEmpty();
    }

    @Test
    void should_throw_when_the_form_belongs_to_another_environment() {
        var form = SubscriptionFormFixtures.aSubscriptionForm();
        queryService.initWith(List.of(form));

        var input = new GetSubscriptionFormUseCase.Input("other-env", form.getId(), null);

        assertThatThrownBy(() -> useCase.execute(input))
            .isInstanceOf(SubscriptionFormNotFoundException.class)
            .hasMessageContaining(form.getId().toString());
    }

    @Test
    void should_throw_when_the_form_does_not_exist() {
        var input = new GetSubscriptionFormUseCase.Input(SubscriptionFormFixtures.ENVIRONMENT_ID, SubscriptionFormId.random(), null);

        assertThatThrownBy(() -> useCase.execute(input)).isInstanceOf(SubscriptionFormNotFoundException.class);
    }

    @Test
    void should_return_fallback_options_when_no_resolved_options_configured() {
        var form = SubscriptionFormFixtures.aSubscriptionFormBuilder()
            .gmdContent(GraviteeMarkdown.of("<gmd-select fieldKey=\"env\" options=\"{#api.metadata['envs']}:Prod,Test\"/>"))
            .build();
        queryService.initWith(List.of(form));

        var result = useCase.execute(new GetSubscriptionFormUseCase.Input(form.getEnvironmentId(), form.getId(), null));

        assertThat(result.resolvedOptions()).containsEntry("env", List.of("Prod", "Test"));
    }

    @Nested
    class ForOneOfItsApis {

        private static final String API_ID = "api-1";
        private static final String FIELD = "<gmd-checkbox-group fieldKey=\"facility\" options=\"{#api.metadata['facilities']}:ZAB\"/>";

        private final ApiMetadataQueryServiceInMemory apiMetadataQueryService = new ApiMetadataQueryServiceInMemory();
        private GetSubscriptionFormUseCase useCaseWithMetadata;

        @BeforeEach
        void setUp() {
            var realElResolver = new SubscriptionFormElResolverDomainServiceImpl(
                new GraviteeElSubscriptionFormExpressionResolverDomainServiceImpl(),
                apiMetadataQueryService
            );
            useCaseWithMetadata = new GetSubscriptionFormUseCase(queryService, new SubscriptionFormSchemaGeneratorImpl(), realElResolver);
        }

        @Test
        void should_resolve_options_against_the_metadata_of_the_api() {
            var form = givenAFormAssignedTo(API_ID);
            givenApiMetadata(API_ID, "facilities", "ZAB,ZBW,ZDC");

            var result = useCaseWithMetadata.execute(new GetSubscriptionFormUseCase.Input(form.getEnvironmentId(), form.getId(), API_ID));

            assertThat(result.resolvedOptions()).containsEntry("facility", List.of("ZAB", "ZBW", "ZDC"));
        }

        @Test
        void should_return_fallback_options_when_the_api_has_no_such_metadata() {
            var form = givenAFormAssignedTo(API_ID);

            var result = useCaseWithMetadata.execute(new GetSubscriptionFormUseCase.Input(form.getEnvironmentId(), form.getId(), API_ID));

            assertThat(result.resolvedOptions()).containsEntry("facility", List.of("ZAB"));
        }

        @Test
        void should_throw_when_the_api_is_not_assigned_to_the_form() {
            var form = givenAFormAssignedTo(API_ID);
            givenApiMetadata("other-api", "facilities", "ZAB,ZBW,ZDC");
            var input = new GetSubscriptionFormUseCase.Input(form.getEnvironmentId(), form.getId(), "other-api");

            assertThatThrownBy(() -> useCaseWithMetadata.execute(input))
                .isInstanceOf(SubscriptionFormApiNotAssignedException.class)
                .hasMessageContaining("other-api");
        }

        private SubscriptionForm givenAFormAssignedTo(String apiId) {
            var form = SubscriptionFormFixtures.aSubscriptionFormBuilder()
                .gmdContent(GraviteeMarkdown.of(FIELD))
                .apiIds(List.of(apiId))
                .build();
            queryService.initWith(List.of(form));
            return form;
        }

        private void givenApiMetadata(String apiId, String key, String value) {
            apiMetadataQueryService.initWith(
                List.of(
                    Metadata.builder()
                        .referenceId(apiId)
                        .referenceType(Metadata.ReferenceType.API)
                        .key(key)
                        .name(key)
                        .value(value)
                        .format(Metadata.MetadataFormat.STRING)
                        .build()
                )
            );
        }
    }
}
