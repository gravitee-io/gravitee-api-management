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
package io.gravitee.rest.api.service.v4.impl.validation;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.SubscriptionFormFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.SubscriptionFormElResolverInMemory;
import inmemory.SubscriptionFormQueryServiceInMemory;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormConstraintsFactory;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormResolutionDomainService;
import io.gravitee.apim.core.subscription_form.exception.SubscriptionFormValidationException;
import io.gravitee.apim.core.subscription_form.model.SubscriptionForm;
import io.gravitee.apim.core.subscription_form.model.SubscriptionFormFieldConstraints;
import io.gravitee.apim.core.subscription_form.model.SubscriptionFormId;
import io.gravitee.apim.core.subscription_form.model.SubscriptionFormSchema;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.integration.api.model.Subscription;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.v4.EntrypointConnectorPluginService;
import io.gravitee.rest.api.service.v4.exception.SubscriptionEntrypointIdMissingException;
import io.gravitee.rest.api.service.v4.validation.SubscriptionMetadataSanitizer;
import io.gravitee.rest.api.service.v4.validation.SubscriptionValidationService;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class SubscriptionValidationServiceImplTest {

    public static final String APP_ID = "appId";
    private SubscriptionValidationService cut;

    @Mock
    private EntrypointConnectorPluginService entrypointConnectorPluginService;

    @Mock
    private SubscriptionMetadataSanitizer subscriptionMetadataSanitizer;

    private SubscriptionFormQueryServiceInMemory subscriptionFormQueryService;

    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();

    private PlanEntity planEntity;

    @BeforeEach
    void setUp() {
        subscriptionFormQueryService = new SubscriptionFormQueryServiceInMemory();
        cut = new SubscriptionValidationServiceImpl(
            entrypointConnectorPluginService,
            subscriptionMetadataSanitizer,
            new SubscriptionFormResolutionDomainService(subscriptionFormQueryService),
            new SubscriptionFormElResolverInMemory(),
            apiCrudService
        );
        lenient()
            .when(subscriptionMetadataSanitizer.sanitizeAndValidate(any()))
            .thenAnswer(invocation -> invocation.getArgument(0));

        planEntity = new PlanEntity();
        planEntity.setSecurity(new PlanSecurity());
    }

    @AfterEach
    void tearDown() {
        subscriptionFormQueryService.reset();
        apiCrudService.reset();
    }

    @Nested
    class PushType {

        @BeforeEach
        void beforeEach() {
            planEntity.setMode(PlanMode.PUSH);
        }

        @Nested
        class NewSubscription {

            @Test
            void should_throw_when_no_entrypointId_defined() {
                NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
                newSubscriptionEntity.setConfiguration(new SubscriptionConfigurationEntity());

                assertThrows(SubscriptionEntrypointIdMissingException.class, () ->
                    cut.validateAndSanitize(planEntity, newSubscriptionEntity)
                );
            }

            @Test
            void should_sanitize_configuration_when_valid_configuration() {
                NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("entrypoint_id");
                configuration.setEntrypointConfiguration("{\"field\": \"to_sanitize\"}");
                newSubscriptionEntity.setConfiguration(configuration);

                String sanitizedCfg = "{\"field\": \"sanitized\"}";
                when(
                    entrypointConnectorPluginService.validateEntrypointSubscriptionConfiguration(
                        configuration.getEntrypointId(),
                        configuration.getEntrypointConfiguration()
                    )
                ).thenReturn(sanitizedCfg);

                cut.validateAndSanitize(planEntity, newSubscriptionEntity);

                assertThat(newSubscriptionEntity.getConfiguration().getEntrypointConfiguration()).isEqualTo(sanitizedCfg);
            }
        }

        @Nested
        class UpdateSubscription {

            @Test
            void should_throw_when_no_entrypointId_defined() {
                UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                updateSubscriptionEntity.setConfiguration(configuration);

                assertThrows(SubscriptionEntrypointIdMissingException.class, () ->
                    cut.validateAndSanitize(planEntity, updateSubscriptionEntity, APP_ID)
                );
            }

            @Test
            void should_sanitize_configuration_when_valid_configuration() {
                UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("entrypoint_id");
                configuration.setEntrypointConfiguration("{\"field\": \"to_sanitize\"}");
                updateSubscriptionEntity.setConfiguration(configuration);

                String sanitizedCfg = "{\"field\": \"sanitized\"}";
                when(
                    entrypointConnectorPluginService.validateEntrypointSubscriptionConfiguration(
                        configuration.getEntrypointId(),
                        configuration.getEntrypointConfiguration()
                    )
                ).thenReturn(sanitizedCfg);

                cut.validateAndSanitize(planEntity, updateSubscriptionEntity, APP_ID);

                assertThat(updateSubscriptionEntity.getConfiguration().getEntrypointConfiguration()).isEqualTo(sanitizedCfg);
            }
        }

        @Nested
        class UpdateSubscriptionConfiguration {

            @Test
            void should_throw_when_no_entrypointId_defined() {
                UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                updateSubscriptionConfigurationEntity.setConfiguration(configuration);

                assertThrows(SubscriptionEntrypointIdMissingException.class, () ->
                    cut.validateAndSanitize(planEntity, updateSubscriptionConfigurationEntity)
                );
            }

            @Test
            void should_sanitize_configuration_when_valid_configuration() {
                UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("entrypoint_id");
                configuration.setEntrypointConfiguration("{\"field\": \"to_sanitize\"}");
                updateSubscriptionConfigurationEntity.setConfiguration(configuration);

                String sanitizedCfg = "{\"field\": \"sanitized\"}";
                when(
                    entrypointConnectorPluginService.validateEntrypointSubscriptionConfiguration(
                        configuration.getEntrypointId(),
                        configuration.getEntrypointConfiguration()
                    )
                ).thenReturn(sanitizedCfg);

                cut.validateAndSanitize(planEntity, updateSubscriptionConfigurationEntity);

                assertThat(updateSubscriptionConfigurationEntity.getConfiguration().getEntrypointConfiguration()).isEqualTo(sanitizedCfg);
            }
        }

        @Nested
        class WebhookRetryConditions {

            @BeforeEach
            void beforeEach() {
                lenient()
                    .when(entrypointConnectorPluginService.validateEntrypointSubscriptionConfiguration(any(), any()))
                    .thenAnswer(invocation -> invocation.getArgument(1));
            }

            static Stream<String> invalidConditions() {
                return Stream.of(
                    "{#message.content ==}",
                    "{#message.content != null",
                    "{#(#message.content != null}",
                    "{#message.content != 'x}",
                    "{#webhookResponse.status >= 500 or}"
                );
            }

            static Stream<String> validConditions() {
                return Stream.of(
                    "{#message.content != null}",
                    "{#jsonPath(#message.content, '$.missing.path') == 'x'}",
                    // The examples of the webhook entrypoint's subscription schema
                    "{#webhookResponse.status >= 500 or #webhookResponse.status == 404}",
                    "{T(System).currentTimeMillis() - #message.metadata['sourceTimestamp'] < 86400000}",
                    "{T(java.time.temporal.ChronoUnit).MINUTES.between(T(java.time.ZonedDateTime).parse(#jsonPath(#message.content, '$.CreatedAt')), T(java.time.ZonedDateTime).now()) < 1440}",
                    "{#jsonPath(#message.content, '$.ValueDate') == T(java.time.LocalDate).now(T(java.time.ZonedDateTime).parse('2000-01-01T00:00+01:00[Europe/Zurich]').getZone()).toString()}",
                    "{T(Boolean).FALSE}",
                    // Plain text for the engine, not an expression: valid template syntax
                    "{false}"
                );
            }

            @ParameterizedTest
            @MethodSource("invalidConditions")
            void should_reject_a_new_subscription_with_an_invalid_validity_condition(String condition) {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                subscription.setConfiguration(webhookConfiguration("validityCondition", condition));

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessageContaining("retry.validityCondition");
            }

            @ParameterizedTest
            @MethodSource("invalidConditions")
            void should_reject_a_new_subscription_with_an_invalid_retry_condition(String condition) {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                subscription.setConfiguration(webhookConfiguration("retryCondition", condition));

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessageContaining("retry.retryCondition");
            }

            @Test
            void should_reject_an_updated_subscription_with_an_invalid_condition() {
                UpdateSubscriptionEntity subscription = new UpdateSubscriptionEntity();
                subscription.setConfiguration(webhookConfiguration("retryCondition", "{#message.content ==}"));

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription, APP_ID))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessageContaining("retry.retryCondition");
            }

            @Test
            void should_reject_an_updated_subscription_configuration_with_an_invalid_condition() {
                UpdateSubscriptionConfigurationEntity subscription = new UpdateSubscriptionConfigurationEntity();
                subscription.setConfiguration(webhookConfiguration("validityCondition", "{#message.content ==}"));

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessageContaining("retry.validityCondition");
            }

            @ParameterizedTest
            @MethodSource("validConditions")
            void should_accept_valid_conditions_even_if_they_would_fail_at_runtime(String condition) {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                subscription.setConfiguration(webhookConfiguration(Map.of("validityCondition", condition, "retryCondition", condition)));

                assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
            }

            @ParameterizedTest
            @ValueSource(
                strings = {
                    "{\"callbackUrl\":\"https://example.com\"}",
                    "{\"callbackUrl\":\"https://example.com\",\"retry\":{\"retryOption\":\"No Retry\"}}",
                    "{\"retry\":{\"validityCondition\":null,\"retryCondition\":null}}",
                    "{\"retry\":{\"validityCondition\":\"\",\"retryCondition\":\"   \"}}",
                    "{\"retry\":null}",
                }
            )
            void should_accept_absent_null_or_blank_conditions(String entrypointConfiguration) {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("webhook");
                configuration.setEntrypointConfiguration(entrypointConfiguration);
                subscription.setConfiguration(configuration);

                assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
            }

            @Test
            void should_accept_a_webhook_subscription_without_configuration() {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("webhook");
                subscription.setConfiguration(configuration);

                assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
            }

            @Test
            void should_reject_a_webhook_configuration_that_is_not_json() {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("webhook");
                configuration.setEntrypointConfiguration("{\"retry\":");
                subscription.setConfiguration(configuration);

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessage("Invalid webhook subscription configuration");
            }

            @Test
            void should_not_check_the_conditions_of_another_entrypoint() {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = webhookConfiguration("validityCondition", "{#message.content ==}");
                configuration.setEntrypointId("another-entrypoint");
                subscription.setConfiguration(configuration);

                assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
            }

            @Test
            void should_check_the_configuration_sanitized_by_the_plugin() {
                NewSubscriptionEntity subscription = new NewSubscriptionEntity();
                SubscriptionConfigurationEntity configuration = webhookConfiguration("validityCondition", "{#message.content != null}");
                subscription.setConfiguration(configuration);
                when(
                    entrypointConnectorPluginService.validateEntrypointSubscriptionConfiguration(
                        "webhook",
                        configuration.getEntrypointConfiguration()
                    )
                ).thenReturn(webhookConfiguration("validityCondition", "{#message.content ==}").getEntrypointConfiguration());

                assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                    .isInstanceOf(InvalidDataException.class)
                    .hasMessageContaining("retry.validityCondition");
            }

            private static SubscriptionConfigurationEntity webhookConfiguration(String field, String condition) {
                return webhookConfiguration(Map.of(field, condition));
            }

            private static SubscriptionConfigurationEntity webhookConfiguration(Map<String, String> retryConditions) {
                ObjectNode entrypointConfiguration = new ObjectMapper().createObjectNode().put("callbackUrl", "https://example.com");
                ObjectNode retry = entrypointConfiguration.putObject("retry").put("retryOption", "Retry On Fail");
                retryConditions.forEach(retry::put);
                SubscriptionConfigurationEntity configuration = new SubscriptionConfigurationEntity();
                configuration.setEntrypointId("webhook");
                configuration.setEntrypointConfiguration(entrypointConfiguration.toString());
                return configuration;
            }
        }
    }

    @Nested
    class JWTType {

        @BeforeEach
        void beforeEach() {
            planEntity.getSecurity().setType(PlanSecurityType.JWT.getLabel());
        }

        @Nested
        class NewSubscription {

            @Test
            void should_do_nothing() {
                NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
                newSubscriptionEntity.setConfiguration(null);
                planEntity.setSecurity(new PlanSecurity());

                cut.validateAndSanitize(planEntity, newSubscriptionEntity);

                assertThat(newSubscriptionEntity.getConfiguration()).isNull();
            }
        }

        @Nested
        class UpdateSubscription {

            @Test
            void should_do_nothing() {
                UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
                updateSubscriptionEntity.setConfiguration(null);
                planEntity.setSecurity(new PlanSecurity());

                cut.validateAndSanitize(planEntity, updateSubscriptionEntity, APP_ID);

                assertThat(updateSubscriptionEntity.getConfiguration()).isNull();
            }
        }

        @Nested
        class UpdateSubscriptionConfiguration {

            @Test
            void should_do_nothing() {
                UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
                updateSubscriptionConfigurationEntity.setConfiguration(null);
                planEntity.setSecurity(new PlanSecurity());

                cut.validateAndSanitize(planEntity, updateSubscriptionConfigurationEntity);

                assertThat(updateSubscriptionConfigurationEntity.getConfiguration()).isNull();
            }
        }
    }

    @Nested
    class Subscription_form_metadata {

        private static SubscriptionFormFieldConstraints required_email_constraints() {
            return SubscriptionFormConstraintsFactory.fromSchema(
                new SubscriptionFormSchema(List.of(new SubscriptionFormSchema.InputField("email", true, null, null, null, null)))
            );
        }

        @BeforeEach
        void beforeEach() {
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("api-1");
        }

        @Test
        void should_throw_when_form_enabled_and_metadata_invalid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @Test
        void should_not_validate_a_plan_that_does_not_belong_to_an_api() {
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);
            planEntity.setReferenceId("api-product-1");
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_validate_against_the_form_dedicated_to_the_api_of_the_plan() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("another-api"))
                        .enabled(true)
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build(),
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .id(SubscriptionFormId.random())
                        .name("Dedicated")
                        .enabled(true)
                        .apiIds(List.of("api-1"))
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @Test
        void should_not_throw_when_form_enabled_and_metadata_valid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of("email", "user@example.com"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_validation_constraints_null() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionForm.builder()
                        .apiIds(List.of("api-1"))
                        .id(SubscriptionFormId.of(SubscriptionFormFixtures.FORM_ID))
                        .environmentId(SubscriptionFormFixtures.ENVIRONMENT_ID)
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .enabled(true)
                        .validationConstraints(null)
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_validation_constraints_empty() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(SubscriptionFormFieldConstraints.empty())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_form_disabled_even_if_constraints_present() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(false)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_no_form_for_environment() {
            // storage is empty — no form registered for any environment

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_treat_null_metadata_as_empty_map_when_validating() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(null);

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }
    }

    @Nested
    class Federated_subscription_metadata {

        /**
         * Every metadata key of the federation contract: a contract version that adds one fails the test until it is reserved.
         */
        static Stream<String> federationContractMetadataKeys() {
            return Arrays.stream(Subscription.class.getFields())
                .filter(field -> Modifier.isStatic(field.getModifiers()) && field.getType() == String.class)
                .filter(field -> field.getName().startsWith("METADATA_"))
                .map(field -> {
                    try {
                        return (String) field.get(null);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                });
        }

        private static SubscriptionFormFieldConstraints optional_airport_constraints() {
            return optional_constraints("airport");
        }

        private static SubscriptionFormFieldConstraints optional_constraints(String... fieldKeys) {
            return SubscriptionFormConstraintsFactory.fromSchema(
                new SubscriptionFormSchema(
                    Stream.of(fieldKeys)
                        .<SubscriptionFormSchema.Field>map(key -> new SubscriptionFormSchema.InputField(key, false, null, null, null, null))
                        .toList()
                )
            );
        }

        private void givenAFormWithFields(String... fieldKeys) {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(optional_constraints(fieldKeys))
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );
        }

        @BeforeEach
        void beforeEach() {
            planEntity.setDefinitionVersion(DefinitionVersion.FEDERATED);
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("api-1");
        }

        private void givenAnAirportForm() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(optional_airport_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );
        }

        @Test
        void should_accept_the_fields_of_the_subscription_form() {
            givenAnAirportForm();
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_reject_keys_that_are_not_fields_of_the_subscription_form() {
            givenAnAirportForm();
            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(true);
            subscription.setMetadata(Map.of("airport", "KABQ", "consumerKey", "another-client-id"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors -> assertThat(errors).containsExactly("Field 'consumerKey' is not part of the subscription form"));
        }

        @Test
        void should_reject_keys_even_when_the_subscription_form_is_not_validated() {
            givenAnAirportForm();
            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(false);
            subscription.setMetadata(Map.of("planId", "another-plan"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @ParameterizedTest
        @MethodSource("federationContractMetadataKeys")
        void should_reject_form_fields_named_like_any_metadata_key_of_the_federation_contract(String contractKey) {
            givenAFormWithFields("airport", contractKey);
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ", contractKey, "a-value"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors ->
                    assertThat(errors).containsExactly("Field '" + contractKey + "' is reserved for the federated API provider")
                );
        }

        @ParameterizedTest
        @ValueSource(strings = { "planId", "consumerKey", "accessRequestId", "applicationId", "aws-api-key-id", "sapProduct" })
        void should_reject_form_fields_named_like_a_key_of_the_federation_agents(String reservedKey) {
            givenAFormWithFields("airport", reservedKey);
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ", reservedKey, "a-value"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors ->
                    assertThat(errors).containsExactly("Field '" + reservedKey + "' is reserved for the federated API provider")
                );
        }

        @Test
        void should_reject_form_fields_named_like_a_server_key_of_the_federated_api() {
            apiCrudService.initWith(
                List.of(
                    ApiFixtures.aFederatedApi()
                        .toBuilder()
                        .id("api-1")
                        .apiDefinitionValue(FederatedApi.builder().id("api-1").server(Map.of("region", "eu-west-1")).build())
                        .build()
                )
            );
            givenAFormWithFields("airport", "region");
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ", "region", "us-east-1"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors -> assertThat(errors).containsExactly("Field 'region' is reserved for the federated API provider"));
        }

        @Test
        void should_accept_reserved_names_as_form_fields_for_other_api_types() {
            planEntity.setDefinitionVersion(DefinitionVersion.V4);
            givenAFormWithFields("consumerKey");
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("consumerKey", "value"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_reject_any_key_when_the_api_has_no_subscription_form() {
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ"));

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscription)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @Test
        void should_accept_no_metadata_when_the_api_has_no_subscription_form() {
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(null);

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }

        @Test
        void should_keep_accepting_keys_outside_the_subscription_form_for_other_api_types() {
            planEntity.setDefinitionVersion(DefinitionVersion.V4);
            givenAnAirportForm();
            var subscription = new NewSubscriptionEntity();
            subscription.setMetadata(Map.of("airport", "KABQ", "other", "value"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
        }
    }

    @Nested
    class Federated_metadata_update {

        @BeforeEach
        void beforeEach() {
            planEntity.setDefinitionVersion(DefinitionVersion.FEDERATED);
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("api-1");
        }

        @Test
        void should_replace_the_other_keys_and_keep_the_reserved_keys_that_are_not_sent() {
            var merged = cut.mergeFederatedMetadata(
                planEntity,
                Map.of("airport", "KSFO", "notes", "any key"),
                Map.of("airport", "KABQ", "region", "EU", "planId", "provider-plan")
            );

            assertThat(merged).isEqualTo(Map.of("airport", "KSFO", "notes", "any key", "planId", "provider-plan"));
        }

        @Test
        void should_accept_an_unchanged_reserved_key() {
            var merged = cut.mergeFederatedMetadata(
                planEntity,
                Map.of("airport", "KSFO", "planId", "provider-plan"),
                Map.of("airport", "KABQ", "planId", "provider-plan")
            );

            assertThat(merged).isEqualTo(Map.of("airport", "KSFO", "planId", "provider-plan"));
        }

        @Test
        void should_only_sanitize_the_keys_that_are_not_reserved() {
            cut.mergeFederatedMetadata(planEntity, Map.of("airport", "KSFO", "planId", "provider-plan"), Map.of("planId", "provider-plan"));

            verify(subscriptionMetadataSanitizer).sanitizeAndValidate(Map.of("airport", "KSFO"));
        }

        @Test
        void should_keep_only_the_reserved_keys_when_no_metadata_is_sent() {
            var merged = cut.mergeFederatedMetadata(planEntity, null, Map.of("airport", "KABQ", "planId", "provider-plan"));

            assertThat(merged).isEqualTo(Map.of("planId", "provider-plan"));
        }

        @Test
        void should_reject_a_changed_reserved_key() {
            assertThatThrownBy(() ->
                cut.mergeFederatedMetadata(planEntity, Map.of("planId", "another-plan"), Map.of("planId", "provider-plan"))
            )
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors -> assertThat(errors).containsExactly("Field 'planId' is reserved for the federated API provider"));
        }

        @Test
        void should_reject_a_new_reserved_key() {
            assertThatThrownBy(() -> cut.mergeFederatedMetadata(planEntity, Map.of("consumerKey", "another-client"), Map.of()))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors -> assertThat(errors).containsExactly("Field 'consumerKey' is reserved for the federated API provider"));
        }

        @Test
        void should_reject_a_server_key_of_the_federated_api() {
            apiCrudService.initWith(
                List.of(
                    ApiFixtures.aFederatedApi()
                        .toBuilder()
                        .id("api-1")
                        .apiDefinitionValue(FederatedApi.builder().id("api-1").server(Map.of("region", "eu-west-1")).build())
                        .build()
                )
            );

            assertThatThrownBy(() -> cut.mergeFederatedMetadata(planEntity, Map.of("region", "us-east-1"), Map.of()))
                .isInstanceOf(SubscriptionFormValidationException.class)
                .extracting(e -> ((SubscriptionFormValidationException) e).getErrors())
                .satisfies(errors -> assertThat(errors).containsExactly("Field 'region' is reserved for the federated API provider"));
        }
    }

    @Nested
    class Subscription_form_metadata_on_update_configuration {

        private static SubscriptionFormFieldConstraints required_email_constraints() {
            return SubscriptionFormConstraintsFactory.fromSchema(
                new SubscriptionFormSchema(List.of(new SubscriptionFormSchema.InputField("email", true, null, null, null, null)))
            );
        }

        @BeforeEach
        void beforeEach() {
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("api-1");
        }

        @Test
        void should_throw_when_form_enabled_and_metadata_invalid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(true);
            subscriptionConfig.setMetadata(Map.of());

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @Test
        void should_not_throw_when_form_enabled_and_metadata_valid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(true);
            subscriptionConfig.setMetadata(Map.of("email", "user@example.com"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_form_disabled() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(false)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(true);
            subscriptionConfig.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_no_form_for_environment() {
            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(true);
            subscriptionConfig.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).doesNotThrowAnyException();
        }

        @Test
        void should_treat_null_metadata_as_empty_map_when_validating() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(true);
            subscriptionConfig.setMetadata(null);

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }
    }

    @Nested
    class Subscription_form_metadata_on_update_subscription {

        private static SubscriptionFormFieldConstraints required_email_constraints() {
            return SubscriptionFormConstraintsFactory.fromSchema(
                new SubscriptionFormSchema(List.of(new SubscriptionFormSchema.InputField("email", true, null, null, null, null)))
            );
        }

        @BeforeEach
        void beforeEach() {
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);
            planEntity.setReferenceId("api-1");
        }

        @Test
        void should_throw_when_form_enabled_and_metadata_invalid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(true);
            updateSubscription.setMetadata(Map.of());

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }

        @Test
        void should_not_throw_when_form_enabled_and_metadata_valid() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(true);
            updateSubscription.setMetadata(Map.of("email", "user@example.com"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_form_disabled() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(false)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(true);
            updateSubscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).doesNotThrowAnyException();
        }

        @Test
        void should_not_validate_when_no_form_for_environment() {
            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(true);
            updateSubscription.setMetadata(Map.of());

            assertThatCode(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).doesNotThrowAnyException();
        }

        @Test
        void should_treat_null_metadata_as_empty_map_when_validating() {
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(required_email_constraints())
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );

            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(true);
            updateSubscription.setMetadata(null);

            assertThatThrownBy(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).isInstanceOf(
                SubscriptionFormValidationException.class
            );
        }
    }

    @Nested
    class When_subscription_form_metadata_validation_disabled {

        @BeforeEach
        void beforeEach() {
            clearInvocations(subscriptionMetadataSanitizer);
            planEntity.setEnvironmentId(SubscriptionFormFixtures.ENVIRONMENT_ID);
            subscriptionFormQueryService.initWith(
                List.of(
                    SubscriptionFormFixtures.aSubscriptionFormBuilder()
                        .apiIds(List.of("api-1"))
                        .enabled(true)
                        .validationConstraints(
                            SubscriptionFormConstraintsFactory.fromSchema(
                                new SubscriptionFormSchema(
                                    List.of(new SubscriptionFormSchema.InputField("email", true, null, null, null, null))
                                )
                            )
                        )
                        .gmdContent(GraviteeMarkdown.of("<p/>"))
                        .build()
                )
            );
        }

        @Test
        void should_invoke_metadata_sanitizer_for_new_subscription_without_form_validation() {
            var subscription = new NewSubscriptionEntity();
            subscription.setSubscriptionFormMetadataValidationRequired(false);
            subscription.setMetadata(Map.of("note", "v"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscription)).doesNotThrowAnyException();
            verify(subscriptionMetadataSanitizer, times(1)).sanitizeAndValidate(any());
        }

        @Test
        void should_invoke_metadata_sanitizer_for_update_subscription_without_form_validation() {
            var updateSubscription = new UpdateSubscriptionEntity();
            updateSubscription.setSubscriptionFormMetadataValidationRequired(false);
            updateSubscription.setMetadata(Map.of("note", "v"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, updateSubscription, APP_ID)).doesNotThrowAnyException();
            verify(subscriptionMetadataSanitizer, times(1)).sanitizeAndValidate(any());
        }

        @Test
        void should_invoke_metadata_sanitizer_for_update_configuration_without_form_validation() {
            var subscriptionConfig = new UpdateSubscriptionConfigurationEntity();
            subscriptionConfig.setSubscriptionFormMetadataValidationRequired(false);
            subscriptionConfig.setMetadata(Map.of("note", "v"));

            assertThatCode(() -> cut.validateAndSanitize(planEntity, subscriptionConfig)).doesNotThrowAnyException();
            verify(subscriptionMetadataSanitizer, times(1)).sanitizeAndValidate(any());
        }
    }
}
