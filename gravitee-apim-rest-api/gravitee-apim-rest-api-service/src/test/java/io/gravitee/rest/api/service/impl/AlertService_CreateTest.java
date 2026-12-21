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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.alert.api.condition.Filter;
import io.gravitee.alert.api.condition.RateCondition;
import io.gravitee.alert.api.condition.StringCondition;
import io.gravitee.alert.api.trigger.Trigger;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.notifier.api.Notification;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.exceptions.AlertConditionInvalidException;
import io.gravitee.rest.api.service.exceptions.AlertConditionsUnsupportedException;
import io.gravitee.rest.api.service.exceptions.AlertTemplateNotAllowedException;
import io.gravitee.rest.api.service.exceptions.AlertUnavailableException;
import io.gravitee.rest.api.service.exceptions.NodeAlertNotAllowedInCloudException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@MockitoSettings(strictness = Strictness.WARN)
@ExtendWith(MockitoExtension.class)
public class AlertService_CreateTest extends AlertServiceTest {

    @Test
    public void must_throw_AlertUnavailableException_when_create_new_alert_trigger_entity() {
        assertThrows(AlertUnavailableException.class, () -> {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();

            when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(
                false
            );

            alertService.create(executionContext, alert);
        });
    }

    @Test
    public void must_throw_TechnicalManagementException_when_create_new_alert_trigger_entity_with_email_notifier_definition()
        throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();

            when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
            when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
            when(alertTriggerRepository.create(any())).thenThrow(new TechnicalException("An unexpected error has occurred"));

            alertService.create(executionContext, alert);
        });
    }

    @Test
    public void must_create_new_alert_trigger_entity_with_email_notifier_definition() throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        alertService.create(executionContext, alert);

        verify(triggerProvider, times(1)).unregister(any(Trigger.class));
    }

    @Test
    public void must_return_notifications_as_saved_and_send_email_notifier_to_alert_engine() throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        final AlertTriggerEntity created = alertService.create(executionContext, alert);

        final Notification returned = created.getNotifications().get(0);
        assertEquals("default-email", returned.getType());
        assertEquals(
            objectMapper.readTree(alert.getNotifications().get(0).getConfiguration()),
            objectMapper.readTree(returned.getConfiguration())
        );
        assertEquals(objectMapper.writeValueAsString(alert.getFilters()), objectMapper.writeValueAsString(created.getFilters()));

        final ArgumentCaptor<Trigger> pushed = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider).unregister(pushed.capture());
        assertEquals("email-notifier", pushed.getValue().getNotifications().get(0).getType());

        final List<Filter> expectedPushedFilters = new ArrayList<>(alert.getFilters());
        expectedPushedFilters.add(StringCondition.equals("api", alert.getReferenceId()).build());
        assertEquals(
            objectMapper.writeValueAsString(expectedPushedFilters),
            objectMapper.writeValueAsString(pushed.getValue().getFilters())
        );
    }

    @Test
    public void must_not_send_template_alert_to_alert_engine_and_keep_saved_notifications() throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        final AlertTriggerEntity created = alertService.create(executionContext, alert);

        assertEquals("default-email", created.getNotifications().get(0).getType());
        verify(triggerProvider, never()).register(any());
        verify(triggerProvider, never()).unregister(any());
    }

    @Test
    public void must_create_new_alert_trigger_entity_without_conditions() throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        alert.setConditions(null);
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        alertService.create(executionContext, alert);

        verify(alertTriggerRepository).create(any());
    }

    @Test
    public void must_create_new_alert_trigger_entity_with_email_notifier_definition_and_null_host() throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        alertService = getAlertService();
        alertService.afterPropertiesSet();
        alertService.create(executionContext, alert);

        verify(triggerProvider, times(1)).unregister(any(Trigger.class));
    }

    @Test
    public void must_throw_NodeAlertNotAllowedInCloudException_when_create_new_node_alert_on_cloud()
        throws JsonProcessingException, TechnicalException {
        assertThrows(NodeAlertNotAllowedInCloudException.class, () -> {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
            alert.setSource("NODE_HEALTHCHECK");

            when(cloudHosted.getEnabled()).thenReturn(true);
            when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
            when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));

            alertService.create(executionContext, alert);
        });
    }

    @Test
    public void must_reject_rate_condition_with_empty_comparison_and_persist_nothing() throws Exception {
        mustRejectRateConditionAndPersistNothing("{}");
    }

    @Test
    public void must_reject_rate_condition_with_null_comparison_and_persist_nothing() throws Exception {
        mustRejectRateConditionAndPersistNothing("null");
    }

    private void mustRejectRateConditionAndPersistNothing(String comparison) throws Exception {
        final NewAlertTriggerEntity alert = new GraviteeMapper().readValue(
            """
            {"name":"rate-no-comparison","enabled":true,"severity":"WARNING","source":"REQUEST","type":"METRICS_RATE",
             "reference_type":"API","reference_id":"api-id","template":false,
             "conditions":[{"type":"RATE","operator":"GT","threshold":2,"duration":5,"timeUnit":"MINUTES","comparison":%s}],
             "filters":[],"dampening":{"mode":"STRICT_COUNT","trueEvaluations":1},"notifications":[]}
            """.formatted(comparison),
            NewAlertTriggerEntity.class
        );
        assertNull(((RateCondition) alert.getConditions().get(0)).getComparison());

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));

        AlertConditionInvalidException exception = assertThrows(AlertConditionInvalidException.class, () ->
            alertService.create(executionContext, alert)
        );
        assertEquals(400, exception.getHttpStatusCode());
        assertEquals("alert.condition.invalid", exception.getTechnicalCode());

        verify(alertTriggerRepository, never()).create(any());
    }

    @Test
    public void must_reject_condition_with_unknown_type_and_persist_nothing() throws Exception {
        mustRejectUnreadableConditionAndPersistNothing("{\"type\":\"UNKNOWN\",\"operator\":\"GT\",\"threshold\":2}");
    }

    @Test
    public void must_reject_condition_without_type_and_persist_nothing() throws Exception {
        mustRejectUnreadableConditionAndPersistNothing("{\"operator\":\"GT\",\"threshold\":2}");
    }

    @Test
    public void must_reject_null_condition_and_persist_nothing() throws Exception {
        mustRejectUnreadableConditionAndPersistNothing("null");
    }

    @ParameterizedTest
    @MethodSource("mixedConditionsEnabledOrNot")
    public void must_reject_alert_mixing_window_based_condition_with_others_and_persist_nothing(
        List<String> mixedConditions,
        boolean enabled
    ) throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        alert.setEnabled(enabled);
        alert.setConditions(conditions(mixedConditions));

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));

        AlertConditionsUnsupportedException exception = assertThrows(AlertConditionsUnsupportedException.class, () ->
            alertService.create(executionContext, alert)
        );
        assertEquals(400, exception.getHttpStatusCode());
        assertEquals("alert.conditions.unsupported", exception.getTechnicalCode());

        verify(alertTriggerRepository, never()).create(any());
    }

    static Stream<Arguments> mixedConditionsEnabledOrNot() {
        return Stream.of(
            List.of(THRESHOLD_CONDITION, AGGREGATION_CONDITION),
            List.of(THRESHOLD_CONDITION, RATE_CONDITION),
            List.of(THRESHOLD_CONDITION, MISSING_DATA_CONDITION),
            List.of(AGGREGATION_CONDITION, AGGREGATION_CONDITION)
        ).flatMap(mixedConditions -> Stream.of(Arguments.of(mixedConditions, true), Arguments.of(mixedConditions, false)));
    }

    @ParameterizedTest
    @MethodSource("supportedConditions")
    public void must_create_enabled_alert_with_supported_conditions(List<String> supportedConditions) throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        alert.setConditions(conditions(supportedConditions));

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        when(alertTriggerRepository.create(any())).thenReturn(getAlertTriggerFromNew(alert));

        alertService.create(executionContext, alert);

        verify(alertTriggerRepository).create(any());
    }

    static Stream<List<String>> supportedConditions() {
        return Stream.of(List.of(AGGREGATION_CONDITION), List.of(THRESHOLD_CONDITION, THRESHOLD_CONDITION));
    }

    @Test
    public void must_reject_template_when_reference_is_not_an_environment() throws Exception {
        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));

        for (AlertReferenceType referenceType : List.of(AlertReferenceType.API, AlertReferenceType.APPLICATION)) {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
            alert.setReferenceType(referenceType);

            assertThrows(AlertTemplateNotAllowedException.class, () -> alertService.create(executionContext, alert));
        }

        verify(alertTriggerRepository, never()).create(any());
    }

    @Test
    public void must_report_alerting_unavailable_before_checking_the_template_reference() throws Exception {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
        alert.setReferenceType(AlertReferenceType.API);

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(false);

        assertThrows(AlertUnavailableException.class, () -> alertService.create(executionContext, alert));

        verify(alertTriggerRepository, never()).create(any());
    }

    private void mustRejectUnreadableConditionAndPersistNothing(String condition) throws Exception {
        final NewAlertTriggerEntity alert = new GraviteeMapper().readValue(
            """
            {"name":"unreadable-condition","enabled":true,"severity":"WARNING","source":"REQUEST","type":"METRICS_RATE",
             "reference_type":"API","reference_id":"api-id","template":false,
             "conditions":[%s],
             "filters":[],"dampening":{"mode":"STRICT_COUNT","trueEvaluations":1},"notifications":[]}
            """.formatted(condition),
            NewAlertTriggerEntity.class
        );
        assertNull(alert.getConditions().get(0));

        when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION)).thenReturn(true);
        when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));

        assertThrows(AlertConditionInvalidException.class, () -> alertService.create(executionContext, alert));

        verify(alertTriggerRepository, never()).create(any());
    }
}
