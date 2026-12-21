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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.alert.AlertReferenceType.API;
import static io.gravitee.rest.api.model.alert.AlertReferenceType.APPLICATION;
import static io.gravitee.rest.api.service.common.ReferenceContext.Type.ENVIRONMENT;
import static io.gravitee.rest.api.service.common.ReferenceContext.Type.ORGANIZATION;
import static io.gravitee.rest.api.service.impl.AbstractService.convert;
import static java.util.Comparator.comparing;
import static java.util.stream.Collectors.toList;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.alert.api.condition.ComparisonBasedAccumulatorCondition;
import io.gravitee.alert.api.condition.Condition;
import io.gravitee.alert.api.condition.Filter;
import io.gravitee.alert.api.condition.StringCondition;
import io.gravitee.alert.api.condition.WindowBasedCondition;
import io.gravitee.alert.api.trigger.Trigger;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.alert.api.trigger.command.AlertNotificationCommand;
import io.gravitee.alert.api.trigger.command.Command;
import io.gravitee.alert.api.trigger.command.Handler;
import io.gravitee.alert.api.trigger.command.ResolvePropertyCommand;
import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.utils.UUID;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.notifier.api.Notification;
import io.gravitee.plugin.alert.AlertTriggerProviderManager;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.AlertEventRepository;
import io.gravitee.repository.management.api.AlertTriggerRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.search.AlertEventCriteria;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.AlertEvent;
import io.gravitee.repository.management.model.AlertEventRule;
import io.gravitee.repository.management.model.AlertEventType;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.AlertEventQuery;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.alert.AlertEventEntity;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.AlertStatusEntity;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.alert.UpdateAlertTriggerEntity;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.notification.NotificationTemplateEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PlanService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.ReferenceContext;
import io.gravitee.rest.api.service.converter.AlertTriggerConverter;
import io.gravitee.rest.api.service.exceptions.AlertConditionInvalidException;
import io.gravitee.rest.api.service.exceptions.AlertConditionsUnsupportedException;
import io.gravitee.rest.api.service.exceptions.AlertNotFoundException;
import io.gravitee.rest.api.service.exceptions.AlertTemplateInvalidException;
import io.gravitee.rest.api.service.exceptions.AlertTemplateNotAllowedException;
import io.gravitee.rest.api.service.exceptions.AlertUnavailableException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.NodeAlertNotAllowedInCloudException;
import io.gravitee.rest.api.service.exceptions.OrganizationNotFoundException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.alert.EmailNotifierConfiguration;
import io.gravitee.rest.api.service.impl.alert.TemplateSafeCharacterEscapes;
import io.gravitee.rest.api.service.notification.AlertHook;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.service.notification.NotificationTemplateService;
import java.io.IOException;
import java.time.Duration;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Azize ELAMRANI (azize at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class AlertServiceImpl extends TransactionalService implements AlertService, InitializingBean {

    private static final String UNKNOWN_SERVICE = "1";
    /** The email notifier splits its recipients on the same characters. */
    private static final Pattern EMAIL_RECIPIENT_SEPARATOR = Pattern.compile(",|;|\\s");
    private static final Pattern TEMPLATE_CHARACTERS = Pattern.compile("[$#<\\[]");
    private static final String FIELD_API = "api";
    private static final String FIELD_APPLICATION = "application";
    private static final String FIELD_PLAN = "plan";

    // The properties available to notification templates, as listed in the Alert Engine documentation.
    private static final Set<String> API_TEMPLATE_PROPERTIES = Set.of(
        "id",
        "name",
        "version",
        "apiVersion",
        "description",
        "primaryOwner",
        "tags",
        "labels",
        "metadata"
    );
    private static final Set<String> PLAN_TEMPLATE_PROPERTIES = Set.of("id", "name", "description");

    private static final String METADATA_NAME = "name";
    private static final String METADATA_DELETED = "deleted";
    private static final String METADATA_UNKNOWN = "unknown";
    private static final String METADATA_UNKNOWN_API_NAME = "Unknown API (not found)";
    private static final String METADATA_UNKNOWN_APPLICATION_NAME = "Unknown application (keyless)";
    private static final String METADATA_DELETED_API_NAME = "Deleted API";
    private static final String METADATA_DELETED_APPLICATION_NAME = "Deleted application";
    private static final String METADATA_DELETED_PLAN_NAME = "Deleted plan";

    private final Configuration configuration;
    private final ObjectMapper mapper;
    private final AlertTriggerRepository alertTriggerRepository;
    private final ApiService apiService;
    private final ApplicationService applicationService;
    private final PlanService planService;
    private final AlertEventRepository alertEventRepository;
    private final TriggerProvider triggerProvider;
    private final AlertTriggerProviderManager triggerProviderManager;
    private final ParameterService parameterService;
    private final ApiRepository apiRepository;

    private final AlertTriggerConverter alertTriggerConverter;

    private final EnvironmentService environmentService;
    private final ConfigService configService;
    private final OrganizationService organizationService;
    private final InstallationTypeDomainService installationTypeDomainService;
    private final NotificationTemplateService notificationTemplateService;
    private final ObjectReader webhookBodyReader;
    private final ObjectWriter webhookBodyWriter;

    @Autowired
    public AlertServiceImpl(
        Configuration configuration,
        ObjectMapper mapper,
        @Lazy AlertTriggerRepository alertTriggerRepository,
        @Lazy ApiService apiService,
        ApplicationService applicationService,
        PlanService planService,
        @Lazy AlertEventRepository alertEventRepository,
        TriggerProvider triggerProvider,
        AlertTriggerProviderManager triggerProviderManager,
        ParameterService parameterService,
        @Lazy ApiRepository apiRepository,
        AlertTriggerConverter alertTriggerConverter,
        EnvironmentService environmentService,
        ConfigService configService,
        @Lazy OrganizationService organizationService,
        InstallationTypeDomainService installationTypeDomainService,
        @Lazy NotificationTemplateService notificationTemplateService
    ) {
        this.configuration = configuration;
        this.mapper = mapper;
        this.alertTriggerRepository = alertTriggerRepository;
        this.apiService = apiService;
        this.applicationService = applicationService;
        this.planService = planService;
        this.alertEventRepository = alertEventRepository;
        this.triggerProvider = triggerProvider;
        this.triggerProviderManager = triggerProviderManager;
        this.parameterService = parameterService;
        this.apiRepository = apiRepository;
        this.alertTriggerConverter = alertTriggerConverter;
        this.environmentService = environmentService;
        this.configService = configService;
        this.organizationService = organizationService;
        this.installationTypeDomainService = installationTypeDomainService;
        this.notificationTemplateService = notificationTemplateService;
        this.webhookBodyReader = mapper
            .readerFor(JsonNode.class)
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .without(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES);
        this.webhookBodyWriter = mapper.writer(new TemplateSafeCharacterEscapes());
    }

    @Override
    public AlertStatusEntity getStatus(final ExecutionContext executionContext) {
        AlertStatusEntity status = new AlertStatusEntity();

        status.setEnabled(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION));
        status.setPlugins(triggerProviderManager.findAll().size());

        return status;
    }

    @Override
    public AlertTriggerEntity create(final ExecutionContext executionContext, final NewAlertTriggerEntity newAlertTrigger) {
        checkAlert(executionContext, newAlertTrigger);
        if (mixesWindowBasedCondition(newAlertTrigger)) {
            throw new AlertConditionsUnsupportedException();
        }
        if (newAlertTrigger.isTemplate() && !acceptsTemplates(newAlertTrigger.getReferenceType())) {
            throw new AlertTemplateNotAllowedException();
        }

        try {
            // Get trigger
            AlertTrigger alertTrigger = alertTriggerConverter.toAlertTrigger(executionContext, newAlertTrigger);

            alertTrigger.setCreatedAt(new Date());
            alertTrigger.setUpdatedAt(alertTrigger.getCreatedAt());

            return create(executionContext, alertTrigger);
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to create an alert " + newAlertTrigger;
            throw new TechnicalManagementException(message, ex);
        }
    }

    private AlertTriggerEntity create(final ExecutionContext executionContext, AlertTrigger alertTrigger) throws TechnicalException {
        final AlertTrigger createdAlert = alertTriggerRepository.create(alertTrigger);

        pushToAlertEngine(executionContext, createdAlert);

        return alertTriggerConverter.toAlertTriggerEntity(createdAlert);
    }

    /**
     * Registers (or cancels) the trigger on the alerting system. Notifications and filters are filled on a dedicated copy,
     * meant for the alerting system only: callers must return their own conversion of the stored trigger, never this enriched copy.
     */
    private void pushToAlertEngine(final ExecutionContext executionContext, final AlertTrigger alertTrigger) {
        // Obviously, we are not deploying rule templates :)
        if (alertTrigger.isTemplate()) {
            return;
        }

        final AlertTriggerEntity trigger = alertTriggerConverter.toAlertTriggerEntity(alertTrigger);
        fillNotificationsAndFilters(executionContext, trigger, trigger.getReferenceType(), trigger.getReferenceId(), new HashMap<>());
        triggerOrCancelAlert(trigger);
    }

    @Override
    public AlertTriggerEntity update(final ExecutionContext executionContext, final UpdateAlertTriggerEntity updateAlertTrigger) {
        checkAlert(executionContext, updateAlertTrigger);
        if (updateAlertTrigger.isEnabled() && mixesWindowBasedCondition(updateAlertTrigger)) {
            throw new AlertConditionsUnsupportedException();
        }

        try {
            final AlertTrigger alertToUpdate = alertTriggerRepository
                .findById(updateAlertTrigger.getId())
                .orElseThrow(() -> new AlertNotFoundException(updateAlertTrigger.getId()));

            if (!alertToUpdate.getReferenceId().equals(updateAlertTrigger.getReferenceId())) {
                throw new AlertNotFoundException(updateAlertTrigger.getId());
            }

            AlertTrigger trigger = alertTriggerConverter.toAlertTrigger(executionContext, updateAlertTrigger);
            trigger.setReferenceId(alertToUpdate.getReferenceId());
            trigger.setReferenceType(alertToUpdate.getReferenceType());
            trigger.setCreatedAt(alertToUpdate.getCreatedAt());
            trigger.setType(alertToUpdate.getType());
            trigger.setUpdatedAt(new Date());

            final AlertTrigger updatedAlert = alertTriggerRepository.update(trigger);

            pushToAlertEngine(executionContext, updatedAlert);

            return alertTriggerConverter.toAlertTriggerEntity(updatedAlert);
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to update an alert " + updateAlertTrigger;
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public AlertTriggerEntity findById(String alertId) {
        try {
            return alertTriggerRepository
                .findById(alertId)
                .map(alertTriggerConverter::toAlertTriggerEntity)
                .orElseThrow(() -> new AlertNotFoundException(alertId));
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while trying to find alert with id", e);
        }
    }

    @Override
    public List<AlertTriggerEntity> findAll() {
        try {
            return alertTriggerConverter.toAlertTriggerEntities(new ArrayList<>(alertTriggerRepository.findAll()));
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to list all alerts";
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public List<AlertTriggerEntity> findByReference(final AlertReferenceType referenceType, final String referenceId) {
        try {
            return alertTriggerConverter.toAlertTriggerEntities(
                alertTriggerRepository.findByReferenceAndReferenceId(referenceType.name(), referenceId)
            );
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to list alerts by reference " + referenceType + '/' + referenceId;
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public List<AlertTriggerEntity> findByReferences(final AlertReferenceType referenceType, final List<String> referenceIds) {
        try {
            return alertTriggerConverter.toAlertTriggerEntities(
                alertTriggerRepository.findByReferenceAndReferenceIds(referenceType.name(), referenceIds)
            );
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to list alerts by references " + referenceType + '/' + referenceIds;
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public List<AlertTriggerEntity> findByReferenceWithEventCounts(final AlertReferenceType referenceType, final String referenceId) {
        try {
            final List<AlertTrigger> triggers = alertTriggerRepository.findByReferenceAndReferenceId(referenceType.name(), referenceId);
            return alertTriggerConverter
                .toReadableAlertTriggerEntities(triggers.stream())
                .map(entity -> {
                    alertEventRepository
                        .findLastByAlert(entity.getId())
                        .ifPresent(alertEvent -> {
                            entity.setLastAlertAt(alertEvent.getCreatedAt());
                            entity.setLastAlertMessage(alertEvent.getMessage());
                        });

                    final Date from = new Date(System.currentTimeMillis());

                    Map<String, Integer> counters = Map.of(
                        "5m",
                        from.toInstant().minus(Duration.ofMinutes(5)),
                        "1h",
                        from.toInstant().minus(Duration.ofHours(1)),
                        "1d",
                        from.toInstant().minus(Duration.ofDays(1)),
                        "1M",
                        from.toInstant().minus(Duration.ofDays(30))
                    )
                        .entrySet()
                        // Get the count of events for each time period in parallel to speed up the process
                        .parallelStream()
                        .map(entry ->
                            new AbstractMap.SimpleEntry<>(
                                entry.getKey(),
                                countEvents(entity.getId(), entry.getValue().toEpochMilli(), from.getTime())
                            )
                        )
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

                    entity.setCounters(counters);
                    return entity;
                })
                .sorted(comparing(AlertTriggerEntity::getName))
                .collect(toList());
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to list alerts by reference " + referenceType + '/' + referenceId;
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public void delete(final String alertId, final String referenceId) {
        try {
            final AlertTrigger storedAlert = alertTriggerRepository
                .findById(alertId)
                .filter(a -> a.getReferenceId().equals(referenceId))
                .orElseThrow(() -> new AlertNotFoundException(alertId));
            deleteStored(storedAlert);
        } catch (TechnicalException te) {
            final String msg = "An error occurs while trying to delete the alert " + alertId;
            throw new TechnicalManagementException(msg, te);
        }
    }

    @Override
    public void deleteAll(final AlertReferenceType referenceType, final String referenceId) {
        try {
            for (AlertTrigger storedAlert : alertTriggerRepository.findByReferenceAndReferenceId(referenceType.name(), referenceId)) {
                deleteStored(storedAlert);
            }
        } catch (TechnicalException te) {
            final String msg = "An error occurs while trying to delete the alerts of " + referenceType + '/' + referenceId;
            throw new TechnicalManagementException(msg, te);
        }
    }

    private void deleteStored(final AlertTrigger storedAlert) throws TechnicalException {
        final AlertTriggerEntity alert = alertTriggerConverter.toAlertTriggerEntity(storedAlert);

        // Remove from repository
        alertTriggerRepository.delete(storedAlert.getId());
        alertEventRepository.deleteAll(storedAlert.getId());

        // Notify alert plugins
        if (alert != null) {
            disableTrigger(alert);
        }
    }

    private Page<AlertEventEntity> findEvents(final String alertId, final AlertEventQuery eventQuery) {
        Page<AlertEvent> alertEventsRepo = alertEventRepository.search(
            new AlertEventCriteria.Builder().alert(alertId).from(eventQuery.getFrom()).to(eventQuery.getTo()).build(),
            new PageableBuilder().pageNumber(eventQuery.getPageNumber()).pageSize(eventQuery.getPageSize()).build()
        );

        if (alertEventsRepo.getPageElements() == 0) {
            return new Page<>(List.of(), 1, 0, 0);
        }

        return alertEventsRepo.map(alertEventRepo -> {
            AlertEventEntity alertEvent = new AlertEventEntity();
            alertEvent.setCreatedAt(alertEventRepo.getCreatedAt());
            alertEvent.setMessage(alertEventRepo.getMessage());
            return alertEvent;
        });
    }

    @Override
    public Page<AlertEventEntity> findEvents(
        final String alertId,
        final AlertReferenceType referenceType,
        final String referenceId,
        final AlertEventQuery eventQuery
    ) {
        try {
            alertTriggerRepository
                .findById(alertId)
                .filter(trigger -> referenceType.name().equals(trigger.getReferenceType()) && referenceId.equals(trigger.getReferenceId()))
                .orElseThrow(() -> new AlertNotFoundException(alertId));
        } catch (TechnicalException te) {
            final String msg = "An error occurs while trying to find the alert " + alertId;
            throw new TechnicalManagementException(msg, te);
        }

        return findEvents(alertId, eventQuery);
    }

    private Set<AlertTriggerEntity> findByEvent(ExecutionContext executionContext, AlertEventType event) {
        try {
            log.debug("findByEvent: {}", event);
            Set<AlertTriggerEntity> set = alertTriggerConverter
                .toReadableAlertTriggerEntities(
                    alertTriggerRepository
                        .findAll()
                        .stream()
                        .filter(
                            alert ->
                                alert.isTemplate() &&
                                alert.getEventRules() != null &&
                                alert.getEventRules().stream().map(AlertEventRule::getEvent).toList().contains(event) &&
                                executionContext.hasEnvironmentId() &&
                                executionContext.getEnvironmentId().equals(alert.getEnvironmentId())
                        )
                )
                .filter(template -> acceptsTemplates(template.getReferenceType()))
                .sorted(Comparator.comparing(AlertTriggerEntity::getName))
                .collect(Collectors.toCollection(LinkedHashSet::new));
            log.debug("findByEvent : {} - DONE", set);
            return set;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find alert triggers by event", ex);
        }
    }

    @Override
    public void createDefaults(ExecutionContext executionContext, AlertReferenceType referenceType, String referenceId) {
        if (getStatus(executionContext).isEnabled()) {
            Set<AlertTriggerEntity> defaultAlerts = findByEvent(executionContext, AlertEventType.API_CREATE);

            for (AlertTriggerEntity alert : defaultAlerts) {
                if (mixesWindowBasedCondition(alert)) {
                    log.warn(
                        "Default alert [{}] is not created for {} [{}]: it mixes an aggregation, rate or missing-data condition with other conditions",
                        alert.getId(),
                        referenceType,
                        referenceId
                    );
                    continue;
                }
                AlertTrigger trigger = alertTriggerConverter.toAlertTrigger(alert);
                AlertTriggerEntity triggerEntity = alertTriggerConverter.toAlertTriggerEntity(trigger);
                triggerEntity.setId(UUID.toString(UUID.random()));
                triggerEntity.setReferenceType(AlertReferenceType.API);
                triggerEntity.setReferenceId(referenceId);
                triggerEntity.setTemplate(false);
                triggerEntity.setEnabled(true);
                triggerEntity.setEventRules(null);
                triggerEntity.setParentId(alert.getId());
                triggerEntity.setCreatedAt(new Date());
                triggerEntity.setUpdatedAt(trigger.getCreatedAt());

                try {
                    create(executionContext, alertTriggerConverter.toAlertTrigger(triggerEntity));
                } catch (TechnicalException te) {
                    log.error("Unable to create default alert", te);
                }
            }
        }
    }

    @Override
    public void applyDefaults(final ExecutionContext executionContext, final String alertId, final AlertReferenceType referenceType) {
        try {
            final AlertTriggerEntity alert = alertTriggerRepository
                .findById(alertId)
                .filter(
                    trigger ->
                        executionContext.getEnvironmentId() != null &&
                        executionContext.getEnvironmentId().equals(trigger.getEnvironmentId())
                )
                .map(alertTriggerConverter::toAlertTriggerEntity)
                .orElseThrow(() -> new AlertNotFoundException(alertId));

            checkTemplate(alertId, alert);

            if (referenceType == API) {
                List<String> apiIds = apiRepository
                    .searchIds(
                        List.of(new ApiCriteria.Builder().environmentId(executionContext.getEnvironmentId()).build()),
                        convert(new PageableImpl(0, Integer.MAX_VALUE)),
                        null
                    )
                    .getContent();
                if (apiIds != null) {
                    apiIds.forEach(apiId -> {
                        try {
                            boolean create = alertTriggerRepository
                                .findByReferenceAndReferenceId(API.name(), apiId)
                                .stream()
                                .noneMatch(alertTrigger -> alertId.equals(alertTrigger.getParentId()));

                            if (create) {
                                AlertTrigger trigger = alertTriggerConverter.toAlertTrigger(alert);
                                AlertTriggerEntity triggerEntity = alertTriggerConverter.toAlertTriggerEntity(trigger);
                                triggerEntity.setId(UUID.toString(UUID.random()));
                                triggerEntity.setReferenceType(API);
                                triggerEntity.setReferenceId(apiId);
                                triggerEntity.setTemplate(false);
                                triggerEntity.setEnabled(true);
                                triggerEntity.setEventRules(null);
                                triggerEntity.setParentId(alertId);
                                triggerEntity.setCreatedAt(new Date());
                                triggerEntity.setUpdatedAt(trigger.getCreatedAt());

                                create(executionContext, alertTriggerConverter.toAlertTrigger(triggerEntity));
                            }
                        } catch (TechnicalException te) {
                            log.error("Unable to create default alert for API {}", apiId, te);
                        }
                    });
                }
            }
        } catch (TechnicalException te) {
            final String msg = "An error occurs while trying to apply template alert " + alertId;
            throw new TechnicalManagementException(msg, te);
        }
    }

    private void fillNotificationsAndFilters(
        final ExecutionContext executionContext,
        final AlertTriggerEntity trigger,
        final AlertReferenceType referenceType,
        final String referenceId,
        final Map<String, Optional<String>> cockpitIds
    ) {
        // Notifications
        List<Notification> notifications = trigger.getNotifications();
        if (notifications == null) {
            notifications = new ArrayList<>();
            trigger.setNotifications(notifications);
        }

        List<Notification> sentNotifications = notifications;
        if (referenceType == APPLICATION) {
            sentNotifications = toApplicationNotifications(executionContext, trigger, notifications);
            trigger.setNotifications(sentNotifications);
        }

        // Set the email notifier configuration in case
        sentNotifications.forEach(notification -> {
            if (NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID.equalsIgnoreCase(notification.getType())) {
                setDefaultEmailNotifier(executionContext, notification);
            }
        });

        // Filters
        List<Filter> filters = trigger.getFilters();
        if (filters == null) {
            filters = new ArrayList<>();
            trigger.setFilters(filters);
        }

        // add filter matching reference type (api, application or environment)
        if (referenceType == APPLICATION || referenceType == API) {
            filters.add(StringCondition.equals(referenceType.name().toLowerCase(), referenceId).build());
            if (installationTypeDomainService.isMultiTenant()) {
                filters.add(
                    StringCondition.matches(
                        ORGANIZATION.name().toLowerCase(),
                        organizationPattern(executionContext.getOrganizationId(), cockpitIds)
                    ).build()
                );
            }
        } else if (referenceType == AlertReferenceType.ENVIRONMENT) {
            EnvironmentEntity environment = environmentService.findById(referenceId);
            filters.add(stringMatchesCondition(ENVIRONMENT, environment.getId()));
            filters.add(
                stringMatchesCondition(
                    ORGANIZATION,
                    installationTypeDomainService.isMultiTenant()
                        ? organizationPattern(environment.getOrganizationId(), cockpitIds)
                        : environment.getOrganizationId()
                )
            );
        }
    }

    /**
     * An application alert sends the default email, with the organization's alert template, and the webhook with its
     * body as saved. It sends no other notification.
     */
    private List<Notification> toApplicationNotifications(
        final ExecutionContext executionContext,
        final AlertTriggerEntity trigger,
        final List<Notification> notifications
    ) {
        List<Notification> sent = new ArrayList<>();
        for (Notification notification : notifications) {
            if (notification == null) {
                continue;
            }
            boolean kept = false;
            if (NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID.equalsIgnoreCase(notification.getType())) {
                kept = prepareEmailToSend(executionContext, trigger, notification);
            } else if (ApplicationAlertServiceImpl.DEFAULT_WEBHOOK_NOTIFIER.equals(notification.getType())) {
                kept = prepareWebhookToSend(trigger, notification);
            }
            if (kept) {
                sent.add(notification);
            }
        }
        return sent;
    }

    /**
     * The email notifier evaluates the sender and the recipients as templates too. Saved recipients that contain a
     * template character are left out, and the email is not sent when no recipient is left or when the sender contains
     * one. Returns whether the email is sent.
     */
    private boolean prepareEmailToSend(
        final ExecutionContext executionContext,
        final AlertTriggerEntity trigger,
        final Notification notification
    ) {
        Optional<NotificationTemplateEntity> template = findAlertTemplate(executionContext.getOrganizationId(), trigger.getType());
        if (template.isEmpty()) {
            log.warn("No email template for the type of application alert [{}], its email is not sent", trigger.getId());
            return false;
        }
        try {
            JsonNode saved = mapper.readTree(notification.getConfiguration());
            String from = saved.path("from").asText();
            String to = Arrays.stream(EMAIL_RECIPIENT_SEPARATOR.split(saved.path("to").asText()))
                .filter(recipient -> !recipient.isEmpty() && !hasTemplateCharacter(recipient))
                .collect(Collectors.joining(","));
            if (hasTemplateCharacter(from) || to.isEmpty()) {
                log.warn("No usable sender or recipient in the email of application alert [{}], it is not sent", trigger.getId());
                return false;
            }
            ObjectNode configuration = mapper.createObjectNode();
            configuration.put("from", from);
            configuration.put("to", to);
            configuration.put("subject", template.get().getTitle());
            configuration.put("body", template.get().getContent());
            notification.setConfiguration(mapper.writeValueAsString(configuration));
            return true;
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.warn("Unreadable email notification of application alert [{}], it is not sent", trigger.getId());
            return false;
        }
    }

    private Optional<NotificationTemplateEntity> findAlertTemplate(final String organizationId, final String alertType) {
        final AlertHook hook;
        if (ApplicationAlertServiceImpl.STATUS_ALERT.equals(alertType)) {
            hook = AlertHook.CONSUMER_HTTP_STATUS;
        } else if (ApplicationAlertServiceImpl.RESPONSE_TIME_ALERT.equals(alertType)) {
            hook = AlertHook.CONSUMER_RESPONSE_TIME;
        } else {
            return Optional.empty();
        }
        return notificationTemplateService
            .findByHookAndScope(organizationId, hook.name(), HookScope.TEMPLATES_FOR_ALERT.name())
            .stream()
            .findFirst();
    }

    private static boolean hasTemplateCharacter(final String value) {
        return TEMPLATE_CHARACTERS.matcher(value).find();
    }

    /**
     * The webhook notifier evaluates its body as a template. A JSON body is written again with the template characters
     * escaped, so a receiver that parses it reads the values as saved (numbers exactly; of duplicate keys, the last).
     * Any other body is not sent. Returns whether the webhook is sent.
     */
    private boolean prepareWebhookToSend(final AlertTriggerEntity trigger, final Notification notification) {
        try {
            if (!(mapper.readTree(notification.getConfiguration()) instanceof ObjectNode configuration)) {
                log.warn("Unreadable webhook notification of application alert [{}], it is not sent", trigger.getId());
                return false;
            }
            JsonNode body = configuration.get("body");
            if (body == null || body.isNull() || (body.isTextual() && body.asText().isBlank())) {
                return true;
            }
            if (!body.isTextual()) {
                logWebhookBodyNotJson(trigger);
                return false;
            }
            configuration.put("body", webhookBodyWriter.writeValueAsString(webhookBodyReader.readTree(body.asText())));
            notification.setConfiguration(mapper.writeValueAsString(configuration));
            return true;
        } catch (JsonProcessingException | IllegalArgumentException e) {
            logWebhookBodyNotJson(trigger);
            return false;
        }
    }

    private static void logWebhookBodyNotJson(final AlertTriggerEntity trigger) {
        log.warn("Webhook body of application alert [{}] is not JSON, it is not sent", trigger.getId());
    }

    /**
     * On a multi-tenant installation, events can carry the organization's Cockpit id instead of its APIM id, so the
     * organization pattern accepts both. Cockpit ids are looked up once per organization through {@code cockpitIds}.
     */
    private String organizationPattern(String organizationId, Map<String, Optional<String>> cockpitIds) {
        String cockpitId = cockpitIds.computeIfAbsent(organizationId, this::findCockpitId).orElse(null);
        if (cockpitId == null || cockpitId.isBlank() || cockpitId.equals(organizationId)) {
            return Pattern.quote(organizationId);
        }
        return "(?:" + Pattern.quote(organizationId) + "|" + Pattern.quote(cockpitId) + ")";
    }

    private Optional<String> findCockpitId(String organizationId) {
        try {
            return Optional.ofNullable(organizationService.findById(organizationId).getCockpitId());
        } catch (OrganizationNotFoundException e) {
            log.warn("Organization [{}] not found, its alerts only match its APIM id", organizationId);
            return Optional.empty();
        }
    }

    private void setDefaultEmailNotifier(final ExecutionContext executionContext, Notification notification) {
        EmailNotifierConfiguration configuration = new EmailNotifierConfiguration();

        if (host() == null) {
            configuration.setHost(parameterService.find(executionContext, Key.EMAIL_HOST, ParameterReferenceType.ORGANIZATION));
            final String emailPort = parameterService.find(executionContext, Key.EMAIL_PORT, ParameterReferenceType.ORGANIZATION);
            if (emailPort != null) {
                configuration.setPort(Integer.parseInt(emailPort));
            }
            configuration.setUsername(parameterService.find(executionContext, Key.EMAIL_USERNAME, ParameterReferenceType.ORGANIZATION));
            configuration.setPassword(parameterService.find(executionContext, Key.EMAIL_PASSWORD, ParameterReferenceType.ORGANIZATION));
            configuration.setStartTLSEnabled(
                parameterService.findAsBoolean(executionContext, Key.EMAIL_HOST, ParameterReferenceType.ORGANIZATION)
            );
        } else {
            configuration.setHost(host());
            configuration.setPort(port());
            configuration.setUsername(username());
            configuration.setPassword(password());
            configuration.setStartTLSEnabled(startTLSEnabled());
            configuration.setSslKeyStore(sslKeyStore());
            configuration.setSslKeyStorePassword(sslKeyStorePassword());
            configuration.setSslTrustAll(sslTrustAll());
        }

        configuration.setAuthMethods(authMethods());

        try {
            JsonNode emailNode = mapper.readTree(notification.getConfiguration());
            configuration.setFrom(emailNode.path("from").asText());
            configuration.setTo(emailNode.path("to").asText());
            configuration.setSubject(String.format(subject(), emailNode.path("subject").asText()));
            configuration.setBody(emailNode.path("body").asText());

            notification.setConfiguration(mapper.writeValueAsString(configuration));
            notification.setType("email-notifier");
        } catch (IOException e) {
            log.error("Unexpected error while converting system email configuration to email notifier");
        }
    }

    private void checkAlert(final ExecutionContext executionContext, final Trigger trigger) {
        boolean alertsEnabled = parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION);

        boolean noTriggerProviders = triggerProviderManager.findAll().isEmpty();

        if (!alertsEnabled || noTriggerProviders) {
            throw new AlertUnavailableException();
        }

        checkConditions(trigger);

        ConsoleConfigEntity config = configService.getConsoleConfig(executionContext);

        if (Boolean.TRUE.equals(config.getCloudHosted().getEnabled()) && trigger.getSource().startsWith("NODE")) {
            throw new NodeAlertNotAllowedInCloudException(trigger.getSource());
        }
    }

    private void checkConditions(final Trigger trigger) {
        if (trigger.getConditions() == null) {
            return;
        }
        for (Condition condition : trigger.getConditions()) {
            if (condition == null) {
                throw new AlertConditionInvalidException("unknown", "type");
            }
            if (
                condition instanceof ComparisonBasedAccumulatorCondition accumulatorCondition &&
                accumulatorCondition.getComparison() == null
            ) {
                throw new AlertConditionInvalidException(condition.getType().name(), "comparison");
            }
        }
    }

    private static void checkTemplate(final String alertId, final AlertTriggerEntity alert) {
        if (!alert.isTemplate() || !acceptsTemplates(alert.getReferenceType())) {
            throw new AlertTemplateInvalidException(alertId);
        }
        if (mixesWindowBasedCondition(alert)) {
            throw new AlertConditionsUnsupportedException();
        }
    }

    private static boolean acceptsTemplates(final AlertReferenceType referenceType) {
        return referenceType == AlertReferenceType.ENVIRONMENT;
    }

    private static boolean mixesWindowBasedCondition(final Trigger trigger) {
        return (
            trigger.getConditions() != null &&
            trigger.getConditions().size() > 1 &&
            trigger.getConditions().stream().anyMatch(WindowBasedCondition.class::isInstance)
        );
    }

    private void triggerOrCancelAlert(final Trigger trigger) {
        if (trigger.isEnabled()) {
            pushTrigger(trigger);
        } else {
            disableTrigger(trigger);
        }
    }

    private void pushTrigger(final Trigger trigger) {
        triggerProvider.register(trigger);
    }

    private void disableTrigger(Trigger trigger) {
        trigger.setEnabled(false);
        triggerProvider.unregister(trigger);
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        triggerProvider.addListener(
            (TriggerProvider.OnConnectionListener) () -> {
                log.info("Connected to alerting system. Sync alert triggers...");
                Map<String, Optional<String>> cockpitIds = new HashMap<>();
                // On reconnect, ensure to push all the triggers again
                findAll()
                    .stream()
                    .filter(alertTriggerEntity -> !alertTriggerEntity.isTemplate())
                    .forEach(alertTriggerEntity -> {
                        if (mixesWindowBasedCondition(alertTriggerEntity)) {
                            var message =
                                "Alert [{}] is not synchronized with the alerting system: it mixes an aggregation, rate or missing-data condition with other conditions";
                            if (alertTriggerEntity.isEnabled()) {
                                log.warn(message, alertTriggerEntity.getId());
                            } else {
                                log.debug(message, alertTriggerEntity.getId());
                            }
                            return;
                        }
                        ExecutionContext executionContext = new ExecutionContext(
                            environmentService.findById(alertTriggerEntity.getEnvironmentId())
                        );

                        fillNotificationsAndFilters(
                            executionContext,
                            alertTriggerEntity,
                            alertTriggerEntity.getReferenceType(),
                            alertTriggerEntity.getReferenceId(),
                            cockpitIds
                        );
                        triggerOrCancelAlert(alertTriggerEntity);
                    });
                log.info("Alert triggers synchronized with the alerting system.");
            }
        );

        triggerProvider.addListener(
            (TriggerProvider.OnDisconnectionListener) () -> log.error("Connection with the alerting system has been loose.")
        );

        triggerProvider.addListener(
            (TriggerProvider.OnCommandListener) command -> {
                if (command instanceof AlertNotificationCommand) {
                    handleAlertNotificationCommand((AlertNotificationCommand) command);
                } else {
                    log.warn("Unknown alert command: {}", command);
                }
            }
        );

        triggerProvider.addListener(
            new TriggerProvider.OnCommandResultListener() {
                @Override
                public <T> void doOnCommand(Command command, Handler<T> resultHandler) {
                    Supplier<T> supplier = null;

                    if (command instanceof ResolvePropertyCommand) {
                        supplier = (Supplier<T>) new ResolvePropertyCommandHandler((ResolvePropertyCommand) command);
                    } else {
                        log.warn("Unknown alert command: {}", command);
                    }

                    if (supplier != null) {
                        resultHandler.handle(supplier.get());
                    } else {
                        resultHandler.handle(null);
                    }
                }
            }
        );
    }

    private void handleAlertNotificationCommand(AlertNotificationCommand command) {
        try {
            AlertEvent alertEvent = new AlertEvent();

            alertEvent.setId(UUID.toString(UUID.random()));
            alertEvent.setAlert(command.getTrigger());
            alertEvent.setCreatedAt(new Date(command.getTimestamp()));
            alertEvent.setUpdatedAt(alertEvent.getCreatedAt());
            alertEvent.setMessage(command.getMessage());

            alertEventRepository.create(alertEvent);
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to create an alert event from command {}" + command;
            throw new TechnicalManagementException(message, ex);
        }
    }

    private final class ResolvePropertyCommandHandler implements Supplier<Map<String, Map<String, Object>>> {

        private final ResolvePropertyCommand command;

        ResolvePropertyCommandHandler(ResolvePropertyCommand command) {
            this.command = command;
        }

        @Override
        public Map<String, Map<String, Object>> get() {
            Map<String, String> properties = command.getProperties();
            Map<String, Map<String, Object>> values = new HashMap<>();

            if (properties != null) {
                properties.forEach((key, value) -> {
                    switch (key) {
                        case FIELD_API:
                            values.put(key, getAPIMetadata(value));
                            break;
                        case FIELD_APPLICATION:
                            values.put(key, getApplicationMetadata(value));
                            break;
                        case FIELD_PLAN:
                            values.put(key, getPlanMetadata(value));
                            break;
                    }
                });
            }

            return values;
        }

        private Map<String, Object> getAPIMetadata(String api) {
            Map<String, Object> metadata = new HashMap<>();

            try {
                if (api.equals(UNKNOWN_SERVICE)) {
                    metadata.put(METADATA_NAME, METADATA_UNKNOWN_API_NAME);
                    metadata.put(METADATA_UNKNOWN, Boolean.TRUE.toString());
                } else {
                    return retainProperties(apiService.findByIdAsMap(api), API_TEMPLATE_PROPERTIES);
                }
            } catch (ApiNotFoundException anfe) {
                metadata.put(METADATA_DELETED, Boolean.TRUE.toString());
                metadata.put(METADATA_NAME, METADATA_DELETED_API_NAME);
            } catch (TechnicalException e) {
                log.error("Failed to retrieve API {} metadata", api, e);
            }

            return metadata;
        }

        private Map<String, Object> getApplicationMetadata(String application) {
            Map<String, Object> metadata = new HashMap<>();

            try {
                if (application.equals(UNKNOWN_SERVICE)) {
                    metadata.put(METADATA_NAME, METADATA_UNKNOWN_APPLICATION_NAME);
                    metadata.put(METADATA_UNKNOWN, Boolean.TRUE.toString());
                } else {
                    return applicationService.findByIdAsMap(application);
                }
            } catch (ApplicationNotFoundException anfe) {
                metadata.put(METADATA_DELETED, Boolean.TRUE.toString());
                metadata.put(METADATA_NAME, METADATA_DELETED_APPLICATION_NAME);
            } catch (TechnicalException e) {
                log.error("Failed to retrieve application {} metadata", application, e);
            }

            return metadata;
        }

        private Map<String, Object> getPlanMetadata(String plan) {
            Map<String, Object> metadata = new HashMap<>();

            try {
                return retainProperties(planService.findByIdAsMap(plan), PLAN_TEMPLATE_PROPERTIES);
            } catch (PlanNotFoundException anfe) {
                metadata.put(METADATA_DELETED, Boolean.TRUE.toString());
                metadata.put(METADATA_NAME, METADATA_DELETED_PLAN_NAME);
            } catch (TechnicalException e) {
                log.error("Failed to retrieve plan {} metadata", plan, e);
            }

            return metadata;
        }
    }

    private static Map<String, Object> retainProperties(Map<String, Object> values, Set<String> properties) {
        Map<String, Object> retained = new HashMap<>(values);
        retained.keySet().retainAll(properties);
        return retained;
    }

    private int countEvents(final String triggerId, final long from, final long to) {
        AlertEventCriteria criteria = new AlertEventCriteria.Builder().alert(triggerId).from(from).to(to).build();
        return Math.toIntExact(alertEventRepository.count(criteria));
    }

    private StringCondition stringMatchesCondition(ReferenceContext.Type key, String value) {
        return StringCondition.matches(key.name().toLowerCase(), "(?:.*,|^)" + value + "(?:,.*|$)|\\*").build();
    }

    private String subject() {
        return this.configuration.getProperty("notifiers.email.subject", "[Gravitee.io] %s");
    }

    private String host() {
        return this.configuration.getProperty("notifiers.email.host");
    }

    private Integer port() {
        return this.configuration.getProperty("notifiers.email.port", Integer.class);
    }

    private String username() {
        return this.configuration.getProperty("notifiers.email.username");
    }

    private String password() {
        return this.configuration.getProperty("notifiers.email.password");
    }

    private Set<String> authMethods() {
        return Optional.ofNullable(this.configuration.getProperty("notifiers.email.authMethods", String[].class)).map(Set::of).orElse(null);
    }

    private boolean startTLSEnabled() {
        return this.configuration.getProperty("notifiers.email.starttls.enabled", Boolean.class, false);
    }

    private boolean sslTrustAll() {
        return this.configuration.getProperty("notifiers.email.ssl.trustAll", Boolean.class, false);
    }

    private String sslKeyStore() {
        return this.configuration.getProperty("notifiers.email.ssl.keyStore");
    }

    private String sslKeyStorePassword() {
        return this.configuration.getProperty("notifiers.email.ssl.keyStorePassword");
    }
}
