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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.AlertEvent;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.alert.UpdateAlertTriggerEntity;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Optional;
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
public class AlertService_FindByReferenceTest extends AlertServiceTest {

    private static final AlertReferenceType REFERENCE_TYPE = AlertReferenceType.APPLICATION;
    private static final String REFERENCE_ID = "reference-id";

    @Test
    public void findByReference_should_find() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity newAlertTriggerEntity1 = getNewAlertTriggerEntity();
        NewAlertTriggerEntity newAlertTriggerEntity2 = getNewAlertTriggerEntity();
        NewAlertTriggerEntity newAlertTriggerEntity3 = getNewAlertTriggerEntity();

        List<AlertTrigger> alertTriggers = List.of(
            getAlertTriggerFromNew(newAlertTriggerEntity1),
            getAlertTriggerFromNew(newAlertTriggerEntity2),
            getAlertTriggerFromNew(newAlertTriggerEntity3)
        );

        when(alertTriggerRepository.findByReferenceAndReferenceId(REFERENCE_TYPE.name(), REFERENCE_ID)).thenReturn(alertTriggers);

        List<AlertTriggerEntity> results = alertService.findByReference(REFERENCE_TYPE, REFERENCE_ID);

        assertEquals(newAlertTriggerEntity1.getId(), results.get(0).getId());
        assertEquals(newAlertTriggerEntity2.getId(), results.get(1).getId());
        assertEquals(newAlertTriggerEntity3.getId(), results.get(2).getId());
    }

    @Test
    public void findByReference_should_throw_TechnicalManagementException_when_technicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(alertTriggerRepository.findByReferenceAndReferenceId(REFERENCE_TYPE.name(), REFERENCE_ID)).thenThrow(
                TechnicalException.class
            );

            alertService.findByReference(REFERENCE_TYPE, REFERENCE_ID);
        });
    }

    @Test
    public void must_TechnicalManagementException_when_find_alert_trigger_entity_by_reference() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            final UpdateAlertTriggerEntity alert = getUpdateAlertTriggerEntity();

            when(alertTriggerRepository.findByReferenceAndReferenceId(any(), any())).thenThrow(
                new TechnicalException("An unexpected error has occurred")
            );

            alertService.findByReference(alert.getReferenceType(), alert.getReferenceId());
        });
    }

    @Test
    public void findByReference_should_skip_unreadable_trigger() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity readable = getNewAlertTriggerEntity();
        AlertTrigger unreadable = getAlertTriggerWithUnreadableDefinition(getNewAlertTriggerEntity());

        when(alertTriggerRepository.findByReferenceAndReferenceId(REFERENCE_TYPE.name(), REFERENCE_ID)).thenReturn(
            List.of(unreadable, getAlertTriggerFromNew(readable))
        );

        List<AlertTriggerEntity> results = alertService.findByReference(REFERENCE_TYPE, REFERENCE_ID);

        assertEquals(1, results.size());
        assertEquals(readable.getId(), results.get(0).getId());
    }

    @Test
    public void findByReferenceWithEventCounts_should_skip_unreadable_trigger() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity readable = getNewAlertTriggerEntity();
        AlertTrigger unreadable = getAlertTriggerWithUnreadableDefinition(getNewAlertTriggerEntity());

        when(alertTriggerRepository.findByReferenceAndReferenceId(REFERENCE_TYPE.name(), REFERENCE_ID)).thenReturn(
            List.of(unreadable, getAlertTriggerFromNew(readable))
        );

        List<AlertTriggerEntity> results = alertService.findByReferenceWithEventCounts(REFERENCE_TYPE, REFERENCE_ID);

        assertEquals(1, results.size());
        assertEquals(readable.getId(), results.get(0).getId());
    }

    @Test
    public void findByReferenceWithEventCounts_should_expose_last_event_of_each_alert() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity trigger = getNewAlertTriggerEntity();
        AlertEvent lastEvent = newAlertEvent();

        when(alertTriggerRepository.findByReferenceAndReferenceId(REFERENCE_TYPE.name(), REFERENCE_ID)).thenReturn(
            List.of(getAlertTriggerFromNew(trigger))
        );
        when(alertEventRepository.findLastByAlert(trigger.getId())).thenReturn(Optional.of(lastEvent));

        List<AlertTriggerEntity> results = alertService.findByReferenceWithEventCounts(REFERENCE_TYPE, REFERENCE_ID);

        assertEquals(lastEvent.getCreatedAt(), results.get(0).getLastAlertAt());
        assertEquals(lastEvent.getMessage(), results.get(0).getLastAlertMessage());
        verify(alertEventRepository, never()).search(any(), any());
    }
}
