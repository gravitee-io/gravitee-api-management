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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.AlertConditionsUnsupportedException;
import io.gravitee.rest.api.service.exceptions.AlertNotFoundException;
import io.gravitee.rest.api.service.exceptions.AlertTemplateInvalidException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author GraviteeSource Team
 */
@MockitoSettings(strictness = Strictness.WARN)
@ExtendWith(MockitoExtension.class)
public class AlertService_ApplyDefaultsTest extends AlertServiceTest {

    @Test
    public void applyDefaults_should_call_apiRepository_to_find_apis_using_environment_as_criteria()
        throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        when(alertTriggerRepository.findById("my-alert")).thenReturn(Optional.of(alertTrigger));

        when(
            apiRepository.searchIds(
                argThat(criteria -> criteria.get(0).getEnvironmentId().equals(GraviteeContext.getCurrentEnvironment())),
                any(Pageable.class),
                isNull()
            )
        ).thenReturn(new Page<>(null, 0, 1, 0));

        alertService.applyDefaults(GraviteeContext.getExecutionContext(), "my-alert", AlertReferenceType.API);
    }

    @Test
    public void must_throw_AlertNotFoundException_when_apply_defaults_new_alert_trigger_entity_with_email_notifier_definition()
        throws TechnicalException {
        assertThrows(AlertNotFoundException.class, () -> {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();

            when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.empty());

            alertService.applyDefaults(executionContext, alert.getId(), alert.getReferenceType());
        });
    }

    @Test
    public void must_throw_AlertTemplateInvalidException_when_apply_defaults_new_alert_trigger_entity_with_email_notifier_definition()
        throws TechnicalException, JsonProcessingException {
        assertThrows(AlertTemplateInvalidException.class, () -> {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
            final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

            when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(alertTrigger));

            alertService.applyDefaults(executionContext, alert.getId(), alert.getReferenceType());
        });
    }

    @Test
    public void must_throw_AlertNotFoundException_when_template_belongs_to_another_environment()
        throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert, "ANOTHER_ENVIRONMENT");

        when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(alertTrigger));

        assertThrows(AlertNotFoundException.class, () ->
            alertService.applyDefaults(executionContext, alert.getId(), AlertReferenceType.API)
        );

        verify(apiRepository, never()).searchIds(anyList(), any(Pageable.class), any());
        verify(alertTriggerRepository, never()).create(any());
    }

    @Test
    public void must_reject_applying_template_mixing_window_based_condition_with_others()
        throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity template = getNewAlertTriggerEntity(true);
        template.setConditions(conditions(List.of(THRESHOLD_CONDITION, AGGREGATION_CONDITION)));

        when(alertTriggerRepository.findById(template.getId())).thenReturn(Optional.of(getAlertTriggerFromNew(template)));

        assertThrows(AlertConditionsUnsupportedException.class, () ->
            alertService.applyDefaults(executionContext, template.getId(), AlertReferenceType.API)
        );

        verify(alertTriggerRepository, never()).create(any());
    }

    @Test
    public void must_apply_defaults_new_alert_trigger_entity_with_email_notifier_definition()
        throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
        final AlertTrigger alertTrigger = getAlertTriggerFromNew(alert);

        alertTrigger.setDefinition(objectMapper.writeValueAsString(alert));

        when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(alertTrigger));
        when(alertTriggerRepository.create(any())).thenReturn(alertTrigger);

        when(apiRepository.searchIds(anyList(), any(Pageable.class), isNull())).thenReturn(
            new Page<>(List.of(UUID.randomUUID().toString()), 0, 1, 1)
        );

        alertService.applyDefaults(executionContext, alert.getId(), AlertReferenceType.API);

        verify(alertTriggerRepository).create(argThat(created -> alert.getId().equals(created.getParentId())));
    }

    @Test
    public void must_throw_AlertTemplateInvalidException_when_environment_alert_is_not_a_template()
        throws TechnicalException, JsonProcessingException {
        final NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        alert.setReferenceType(AlertReferenceType.ENVIRONMENT);

        when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(getAlertTriggerFromNew(alert)));

        assertThrows(AlertTemplateInvalidException.class, () ->
            alertService.applyDefaults(executionContext, alert.getId(), AlertReferenceType.API)
        );
    }

    @Test
    public void must_throw_AlertTemplateInvalidException_when_template_is_not_defined_on_environment()
        throws TechnicalException, JsonProcessingException {
        for (AlertReferenceType referenceType : List.of(AlertReferenceType.API, AlertReferenceType.APPLICATION)) {
            final NewAlertTriggerEntity alert = getNewAlertTriggerEntity(true);
            alert.setReferenceType(referenceType);

            when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(getAlertTriggerFromNew(alert)));

            assertThrows(AlertTemplateInvalidException.class, () ->
                alertService.applyDefaults(executionContext, alert.getId(), AlertReferenceType.API)
            );
        }

        verify(alertTriggerRepository, never()).create(any());
    }
}
