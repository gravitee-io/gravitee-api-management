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

import static java.util.stream.Collectors.toList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.alert.api.condition.Condition;
import io.gravitee.alert.api.condition.StringCondition;
import io.gravitee.alert.api.trigger.Dampening;
import io.gravitee.alert.api.trigger.Trigger.Severity;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.notifier.api.Notification;
import io.gravitee.plugin.alert.AlertTriggerProviderManager;
import io.gravitee.repository.management.api.AlertEventRepository;
import io.gravitee.repository.management.api.AlertTriggerRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.model.AlertEvent;
import io.gravitee.repository.management.model.AlertEventRule;
import io.gravitee.repository.management.model.AlertEventType;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.AlertEventRuleEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.alert.UpdateAlertTriggerEntity;
import io.gravitee.rest.api.model.settings.CloudHosted;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.converter.AlertTriggerConverter;
import io.gravitee.rest.api.service.notification.NotificationTemplateService;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Rémi SULTAN (remi.sultan at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
public class AlertServiceTest {

    private static final String RATE_CONDITION_WITHOUT_COMPARISON =
        "[{\"operator\":\"GT\",\"threshold\":2.0,\"duration\":5,\"timeUnit\":\"MINUTES\",\"sampleSize\":1,\"type\":\"RATE\"}]";

    protected static final String THRESHOLD_CONDITION =
        "{\"type\":\"THRESHOLD\",\"property\":\"response.response_time\",\"operator\":\"GT\",\"threshold\":100}";
    protected static final String AGGREGATION_CONDITION =
        "{\"type\":\"AGGREGATION\",\"function\":\"AVG\",\"property\":\"response.response_time\",\"operator\":\"GT\",\"threshold\":100,\"duration\":5,\"timeUnit\":\"MINUTES\"}";
    protected static final String RATE_CONDITION =
        "{\"type\":\"RATE\",\"operator\":\"GT\",\"threshold\":2,\"duration\":5,\"timeUnit\":\"MINUTES\",\"comparison\":{\"type\":\"THRESHOLD\",\"property\":\"response.status\",\"operator\":\"GTE\",\"threshold\":500}}";
    protected static final String MISSING_DATA_CONDITION = "{\"type\":\"MISSING_DATA\",\"duration\":5,\"timeUnit\":\"MINUTES\"}";

    protected final ObjectMapper objectMapper = new ObjectMapper();
    protected final AlertTriggerConverter alertTriggerConverter = new AlertTriggerConverter(objectMapper);

    @Mock
    protected AlertTriggerRepository alertTriggerRepository;

    @Mock
    protected ApiService apiService;

    @Mock
    protected ApplicationService applicationService;

    @Mock
    protected PlanService planService;

    @Mock
    protected AlertEventRepository alertEventRepository;

    @Mock
    protected TriggerProvider triggerProvider;

    @Mock
    protected AlertTriggerProviderManager alertTriggerProviderManager;

    @Mock
    protected ParameterService parameterService;

    @Mock
    protected ApiRepository apiRepository;

    @Mock
    protected ApiMetadataService apiMetadataService;

    @Mock
    protected EnvironmentService environmentService;

    @Mock
    protected Configuration configuration;

    @Mock
    protected ConfigService configService;

    @Mock
    protected CloudHosted cloudHosted;

    @Mock
    protected OrganizationService organizationService;

    @Mock
    protected InstallationTypeDomainService installationTypeDomainService;

    @Mock
    protected NotificationTemplateService notificationTemplateService;

    protected AlertServiceImpl alertService;

    protected ExecutionContext executionContext = new ExecutionContext("DEFAULT", "DEFAULT");

    @BeforeEach
    public void setup() throws Exception {
        alertService = getAlertService();
        alertService.afterPropertiesSet();

        lenient().when(configuration.getProperty(eq("notifiers.email.subject"), anyString())).thenReturn("[Gravitee.io %s]");
        lenient().when(configuration.getProperty("notifiers.email.host")).thenReturn("my.host.io");
        lenient().when(configuration.getProperty(eq("notifiers.email.port"), eq(Integer.class))).thenReturn(587);
        lenient().when(configuration.getProperty("notifiers.email.username")).thenReturn("username");
        lenient().when(configuration.getProperty("notifiers.email.password")).thenReturn("password");
        lenient()
            .when(configuration.getProperty("notifiers.email.authMethods", String[].class))
            .thenReturn(new String[] { "LOGIN", "PLAIN" });
        lenient().when(configuration.getProperty("notifiers.email.starttls.enabled", Boolean.class, false)).thenReturn(false);
        lenient().when(configuration.getProperty("notifiers.email.ssl.trustAll", Boolean.class, false)).thenReturn(false);
        var consoleConfigEntity = mock(ConsoleConfigEntity.class);
        lenient().when(cloudHosted.getEnabled()).thenReturn(Boolean.FALSE);
        lenient().when(consoleConfigEntity.getCloudHosted()).thenReturn(cloudHosted);
        lenient().when(configService.getConsoleConfig(executionContext)).thenReturn(consoleConfigEntity);
    }

    protected AlertServiceImpl getAlertService() {
        return new AlertServiceImpl(
            configuration,
            objectMapper,
            alertTriggerRepository,
            apiService,
            applicationService,
            planService,
            alertEventRepository,
            triggerProvider,
            alertTriggerProviderManager,
            parameterService,
            apiRepository,
            alertTriggerConverter,
            environmentService,
            configService,
            organizationService,
            installationTypeDomainService,
            notificationTemplateService
        );
    }

    protected AlertEvent newAlertEvent() {
        AlertEvent entity = new AlertEvent();
        entity.setId(UUID.randomUUID().toString());
        entity.setAlert(EventType.ALERT_NOTIFICATION.name());
        entity.setMessage("Alert ! Alert !");
        entity.setCreatedAt(new Date());
        entity.setUpdatedAt(new Date());
        return entity;
    }

    protected NewAlertTriggerEntity getNewAlertTriggerEntity() {
        return getNewAlertTriggerEntity(false);
    }

    protected NewAlertTriggerEntity getNewAlertTriggerEntity(boolean isTemplate) {
        final NewAlertTriggerEntity alert = new NewAlertTriggerEntity();
        alert.setId(UUID.randomUUID().toString());
        alert.setName("New alert");
        alert.setDescription("New alert description");
        alert.setReferenceId(UUID.randomUUID().toString());
        alert.setReferenceType(isTemplate ? AlertReferenceType.ENVIRONMENT : AlertReferenceType.API);
        alert.setSeverity(Severity.CRITICAL);
        alert.setSource("REQUEST");
        alert.setType("API");

        final Notification emailNotification = new Notification();
        emailNotification.setType("default-email");
        emailNotification.setConfiguration(
            "{\"from\":\"from@example.com\", \"to\":\"from@example.com\", \"subject\":\"[New Alert !]\", \"body\":\"Alert ! Alert !\"}"
        );

        alert.setNotifications(List.of(emailNotification));
        alert.setConditions(List.of(StringCondition.equals("property", "value").build()));
        alert.setEnabled(true);
        alert.setTemplate(isTemplate);
        final AlertEventRuleEntity alertEventRuleEntity = new AlertEventRuleEntity();
        alertEventRuleEntity.setEvent(AlertEventType.API_CREATE.name());
        alert.setEventRules(List.of(alertEventRuleEntity));
        alert.setFilters(List.of(StringCondition.equals("apiId", UUID.randomUUID().toString()).build()));
        alert.setDampening(Dampening.strictCount(1));
        return alert;
    }

    protected UpdateAlertTriggerEntity getUpdateAlertTriggerEntity() {
        final UpdateAlertTriggerEntity alert = new UpdateAlertTriggerEntity();
        alert.setId(UUID.randomUUID().toString());
        alert.setName("New alert");
        alert.setDescription("New alert description");
        alert.setReferenceId(UUID.randomUUID().toString());
        alert.setReferenceType(AlertReferenceType.APPLICATION);
        alert.setSeverity(Severity.CRITICAL);
        alert.setSource("REQUEST");

        final Notification emailNotification = new Notification();
        emailNotification.setType("default-email");
        emailNotification.setConfiguration(
            "{\"from\":\"from@example.com\", \"to\":\"from@example.com\", \"subject\":\"[New Alert !]\", \"body\":\"Alert ! Alert !\"}"
        );

        alert.setNotifications(List.of(emailNotification));
        alert.setConditions(List.of(StringCondition.equals("property", "value").build()));
        alert.setEnabled(true);

        final AlertEventRuleEntity alertEventRuleEntity = new AlertEventRuleEntity();
        alertEventRuleEntity.setEvent(AlertEventType.API_CREATE.name());
        alert.setEventRules(List.of(alertEventRuleEntity));
        alert.setFilters(List.of(StringCondition.equals("apiId", UUID.randomUUID().toString()).build()));
        alert.setDampening(Dampening.strictCount(1));
        return alert;
    }

    protected static List<Condition> conditions(List<String> jsonConditions) throws JsonProcessingException {
        final GraviteeMapper mapper = new GraviteeMapper();
        final List<Condition> conditions = new ArrayList<>();
        for (String jsonCondition : jsonConditions) {
            conditions.add(mapper.readValue(jsonCondition, Condition.class));
        }
        return conditions;
    }

    protected AlertTrigger getAlertTriggerFromNew(NewAlertTriggerEntity alertEntity) throws JsonProcessingException {
        return getAlertTriggerFromNew(alertEntity, executionContext.getEnvironmentId());
    }

    protected AlertTrigger getAlertTriggerFromNew(NewAlertTriggerEntity alertEntity, String environmentId) throws JsonProcessingException {
        var alert = new AlertTrigger();
        alert.setId(alertEntity.getId());
        alert.setName(alertEntity.getName());
        alert.setDescription(alertEntity.getDescription());
        alert.setReferenceId(alertEntity.getReferenceId());
        alert.setReferenceType(alertEntity.getReferenceType().name());
        alert.setEnabled(alertEntity.isTemplate() || alertEntity.isEnabled());
        alert.setType(alertEntity.getType());
        alert.setSeverity(alertEntity.getSeverity().name());
        alert.setTemplate(alertEntity.isTemplate());
        if (alertEntity.getEventRules() != null && !alertEntity.getEventRules().isEmpty()) {
            alert.setEventRules(
                alertEntity
                    .getEventRules()
                    .stream()
                    .map(alertEventRuleEntity -> new AlertEventRule(AlertEventType.valueOf(alertEventRuleEntity.getEvent().toUpperCase())))
                    .collect(toList())
            );
        }
        alert.setEnabled(false);
        alert.setDefinition(objectMapper.writeValueAsString(alertEntity));
        alert.setEnvironmentId(environmentId);
        return alert;
    }

    @NotNull
    protected AlertTrigger getAlertTriggerWithUnreadableDefinition(NewAlertTriggerEntity alertEntity) throws JsonProcessingException {
        final AlertTrigger alert = getAlertTriggerFromNew(alertEntity);
        final ObjectNode definition = (ObjectNode) objectMapper.readTree(alert.getDefinition());
        definition.set("conditions", objectMapper.readTree(RATE_CONDITION_WITHOUT_COMPARISON));
        alert.setDefinition(objectMapper.writeValueAsString(definition));
        return alert;
    }

    @NotNull
    protected AlertTrigger getAlertTriggerFromUpdate(UpdateAlertTriggerEntity alertEntity) throws JsonProcessingException {
        var alert = new AlertTrigger();
        alert.setId(alertEntity.getId());
        alert.setName(alertEntity.getName());
        alert.setDescription(alertEntity.getDescription());
        alert.setReferenceId(alertEntity.getReferenceId());
        alert.setReferenceType(alertEntity.getReferenceType().name());
        alert.setEnabled(true);
        alert.setType(EventType.ALERT_NOTIFICATION.name());
        alert.setSeverity(alertEntity.getSeverity().name());
        alert.setTemplate(false);
        if (alertEntity.getEventRules() != null && !alertEntity.getEventRules().isEmpty()) {
            alert.setEventRules(
                alertEntity
                    .getEventRules()
                    .stream()
                    .map(alertEventRuleEntity -> new AlertEventRule(AlertEventType.valueOf(alertEventRuleEntity.getEvent().toUpperCase())))
                    .collect(toList())
            );
        }
        alert.setEnabled(true);
        alert.setDefinition(objectMapper.writeValueAsString(alertEntity));
        return alert;
    }
}
