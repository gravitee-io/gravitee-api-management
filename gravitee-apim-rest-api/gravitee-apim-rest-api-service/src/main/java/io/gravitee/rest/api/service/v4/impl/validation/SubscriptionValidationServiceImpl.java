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

import static java.util.Optional.ofNullable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormElResolverDomainService;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormResolutionDomainService;
import io.gravitee.apim.core.subscription_form.domain_service.SubscriptionFormSubmissionValidator;
import io.gravitee.apim.core.subscription_form.exception.SubscriptionFormValidationException;
import io.gravitee.apim.core.subscription_form.model.SubscriptionForm;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.el.spel.SpelExpressionParser;
import io.gravitee.integration.api.model.Subscription;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.impl.TransactionalService;
import io.gravitee.rest.api.service.v4.EntrypointConnectorPluginService;
import io.gravitee.rest.api.service.v4.exception.SubscriptionEntrypointIdMissingException;
import io.gravitee.rest.api.service.v4.validation.SubscriptionMetadataSanitizer;
import io.gravitee.rest.api.service.v4.validation.SubscriptionValidationService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.expression.ParseException;
import org.springframework.stereotype.Component;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Component
@RequiredArgsConstructor
@CustomLog
public class SubscriptionValidationServiceImpl extends TransactionalService implements SubscriptionValidationService {

    private final EntrypointConnectorPluginService entrypointService;
    private final SubscriptionMetadataSanitizer subscriptionMetadataSanitizer;
    private final SubscriptionFormResolutionDomainService subscriptionFormResolutionDomainService;
    private final SubscriptionFormElResolverDomainService subscriptionFormElResolver;
    private final ApiCrudService apiCrudService;

    private static final String WEBHOOK_ENTRYPOINT_ID = "webhook";
    private static final List<String> WEBHOOK_RETRY_CONDITIONS = List.of("validityCondition", "retryCondition");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private final SpelExpressionParser expressionParser = new SpelExpressionParser();

    /**
     * Keys the federation contract and the federation agents use to identify what a provider grants and revokes. The keys
     * of the API server map, which the agents also read, are added per API.
     */
    private static final Set<String> FEDERATION_RESERVED_KEYS = Set.of(
        Subscription.METADATA_PLAN_ID,
        Subscription.METADATA_CONSUMER_KEY,
        Subscription.METADATA_CONSUMER_SECRET,
        Subscription.METADATA_REGISTRATION_ID,
        Subscription.METADATA_ACCESS_REQUEST_ID,
        Subscription.METADATA_IDENTITY_CONFIRMED,
        Subscription.METADATA_PROVIDER_NOT_FOUND,
        // Keys some agents write in their subscribe reply and read back on unsubscribe, outside the contract: Apigee, AWS,
        // Azure, Edge Stack and SAP.
        "applicationId",
        "aws-api-key-id",
        "azure-api-key-id",
        "edge-stack-api-key-id",
        "sapApplicationId",
        "sapSubscriptionId",
        "sapProduct"
    );

    @Override
    public void validateAndSanitize(final GenericPlanEntity genericPlanEntity, final NewSubscriptionEntity subscription) {
        subscription.setConfiguration(validateAndSanitizeSubscriptionConfiguration(genericPlanEntity, subscription.getConfiguration()));
        var metadata = subscription.getMetadata();
        if (metadata != null) {
            metadata = subscriptionMetadataSanitizer.sanitizeAndValidate(metadata);
            subscription.setMetadata(metadata);
        }
        if (Boolean.TRUE.equals(subscription.getSubscriptionFormMetadataValidationRequired())) {
            validateSubscriptionFormMetadataIfApplicable(genericPlanEntity, metadata);
        }
        if (genericPlanEntity.getDefinitionVersion() == DefinitionVersion.FEDERATED) {
            rejectKeysOutsideSubscriptionForm(genericPlanEntity, metadata);
        }
    }

    /**
     * The metadata of a federated subscription is sent to the provider's agent, which identifies what it grants and
     * revokes with some of its keys: a consumer may only fill the fields of the subscription form, and none of these
     * fields may be named like a key of the agent, since the unsubscribe command lets the subscription metadata win.
     */
    private void rejectKeysOutsideSubscriptionForm(final GenericPlanEntity genericPlanEntity, final Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return;
        }
        Set<String> formFieldKeys = resolveSubscriptionForm(genericPlanEntity)
            .map(SubscriptionForm::getValidationConstraints)
            .map(constraints -> constraints.byFieldKey().keySet())
            .orElse(Set.of());
        // Reserved keys are only known once the consumer picks a plan, and a form's APIs and their plans can change
        // after the form is saved: the check belongs here.
        Set<String> reservedKeys = federationReservedKeys(genericPlanEntity);
        List<String> errors = metadata
            .keySet()
            .stream()
            .sorted()
            .map(key -> {
                if (!formFieldKeys.contains(key)) {
                    return "Field '" + key + "' is not part of the subscription form";
                }
                if (reservedKeys.contains(key)) {
                    return "Field '" + key + "' is reserved for the federated API provider";
                }
                return null;
            })
            .filter(Objects::nonNull)
            .toList();
        if (!errors.isEmpty()) {
            throw new SubscriptionFormValidationException(errors);
        }
    }

    @Override
    public Map<String, String> mergeFederatedMetadata(
        final GenericPlanEntity genericPlanEntity,
        final Map<String, String> requestedMetadata,
        final Map<String, String> storedMetadata
    ) {
        Map<String, String> requested = requestedMetadata != null ? requestedMetadata : Map.of();
        Map<String, String> stored = storedMetadata != null ? storedMetadata : Map.of();
        Set<String> reservedKeys = federationReservedKeys(genericPlanEntity);

        List<String> errors = requested
            .keySet()
            .stream()
            .filter(key -> reservedKeys.contains(key) && !Objects.equals(requested.get(key), stored.get(key)))
            .sorted()
            .map(key -> "Field '" + key + "' is reserved for the federated API provider")
            .toList();
        if (!errors.isEmpty()) {
            throw new SubscriptionFormValidationException(errors);
        }

        Map<String, String> otherKeys = new HashMap<>();
        requested.forEach((key, value) -> {
            if (!reservedKeys.contains(key)) {
                otherKeys.put(key, value);
            }
        });
        Map<String, String> merged = new HashMap<>(subscriptionMetadataSanitizer.sanitizeAndValidate(otherKeys));
        stored.forEach((key, value) -> {
            if (reservedKeys.contains(key)) {
                merged.put(key, value);
            }
        });
        return merged;
    }

    private Set<String> federationReservedKeys(final GenericPlanEntity genericPlanEntity) {
        Set<String> reservedKeys = new HashSet<>(FEDERATION_RESERVED_KEYS);
        apiCrudService
            .findById(genericPlanEntity.getReferenceId())
            .map(api -> api.getApiDefinitionValue() instanceof FederatedApi federatedApi ? federatedApi.getServer() : null)
            .ifPresent(server -> reservedKeys.addAll(server.keySet()));
        return reservedKeys;
    }

    @Override
    public void validateAndSanitize(
        final GenericPlanEntity genericPlanEntity,
        final UpdateSubscriptionEntity subscription,
        String applicationId
    ) {
        subscription.setConfiguration(validateAndSanitizeSubscriptionConfiguration(genericPlanEntity, subscription.getConfiguration()));
        var metadata = subscription.getMetadata();
        if (metadata != null) {
            metadata = subscriptionMetadataSanitizer.sanitizeAndValidate(metadata);
            subscription.setMetadata(metadata);
        }
        if (Boolean.TRUE.equals(subscription.getSubscriptionFormMetadataValidationRequired())) {
            validateSubscriptionFormMetadataIfApplicable(genericPlanEntity, metadata);
        }
    }

    @Override
    public void validateAndSanitize(
        final GenericPlanEntity genericPlanEntity,
        final UpdateSubscriptionConfigurationEntity subscriptionConfiguration
    ) {
        subscriptionConfiguration.setConfiguration(
            validateAndSanitizeSubscriptionConfiguration(genericPlanEntity, subscriptionConfiguration.getConfiguration())
        );
        var metadata = subscriptionConfiguration.getMetadata();
        if (metadata != null) {
            metadata = subscriptionMetadataSanitizer.sanitizeAndValidate(metadata);
            subscriptionConfiguration.setMetadata(metadata);
        }
        if (Boolean.TRUE.equals(subscriptionConfiguration.getSubscriptionFormMetadataValidationRequired())) {
            validateSubscriptionFormMetadataIfApplicable(genericPlanEntity, metadata);
        }
    }

    private void validateSubscriptionFormMetadataIfApplicable(
        final GenericPlanEntity genericPlanEntity,
        final Map<String, String> metadata
    ) {
        var submitted = ofNullable(metadata).orElseGet(Map::of);

        resolveSubscriptionForm(genericPlanEntity)
            .map(SubscriptionForm::getValidationConstraints)
            .filter(constraints -> !constraints.isEmpty())
            .map(constraints ->
                GenericPlanEntity.ReferenceType.API.equals(genericPlanEntity.getReferenceType())
                    ? subscriptionFormElResolver.resolveConstraints(
                        constraints,
                        genericPlanEntity.getEnvironmentId(),
                        genericPlanEntity.getReferenceId()
                    )
                    : subscriptionFormElResolver.resolveConstraints(constraints)
            )
            .map(SubscriptionFormSubmissionValidator::new)
            .ifPresent(validator -> validator.validate(submitted));
    }

    private Optional<SubscriptionForm> resolveSubscriptionForm(final GenericPlanEntity genericPlanEntity) {
        // Only an API has a dedicated form: an API Product subscription skips the form, as it does in the portal.
        return GenericPlanEntity.ReferenceType.API.equals(genericPlanEntity.getReferenceType())
            ? subscriptionFormResolutionDomainService.resolveForApi(
                genericPlanEntity.getEnvironmentId(),
                genericPlanEntity.getReferenceId()
            )
            : Optional.empty();
    }

    private SubscriptionConfigurationEntity validateAndSanitizeSubscriptionConfiguration(
        final GenericPlanEntity genericPlanEntity,
        final SubscriptionConfigurationEntity configuration
    ) {
        if (genericPlanEntity.getPlanMode() != null && genericPlanEntity.getPlanMode() == PlanMode.PUSH) {
            if (configuration == null || configuration.getEntrypointId() == null || configuration.getEntrypointId().isEmpty()) {
                throw new SubscriptionEntrypointIdMissingException();
            }

            configuration.setEntrypointConfiguration(
                entrypointService.validateEntrypointSubscriptionConfiguration(
                    configuration.getEntrypointId(),
                    configuration.getEntrypointConfiguration()
                )
            );
            if (WEBHOOK_ENTRYPOINT_ID.equals(configuration.getEntrypointId())) {
                validateWebhookRetryConditions(configuration.getEntrypointConfiguration());
            }
        }
        return configuration;
    }

    /**
     * Rejects a webhook retry condition that does not parse, which would otherwise only show as a gateway warning at
     * delivery time. Parsed, never evaluated: whether its paths exist is only known for a real message.
     */
    private void validateWebhookRetryConditions(final String entrypointConfiguration) {
        if (entrypointConfiguration == null) {
            return;
        }
        JsonNode retry;
        try {
            retry = OBJECT_MAPPER.readTree(entrypointConfiguration).path("retry");
        } catch (JsonProcessingException e) {
            throw new InvalidDataException("Invalid webhook subscription configuration", e);
        }
        for (String field : WEBHOOK_RETRY_CONDITIONS) {
            JsonNode condition = retry.path(field);
            if (condition.isTextual() && !condition.asText().isBlank()) {
                try {
                    expressionParser.parseExpression(condition.asText());
                } catch (ParseException e) {
                    throw new InvalidDataException("retry." + field + " is not a valid EL expression: " + e.getMessage(), e);
                }
            }
        }
    }
}
