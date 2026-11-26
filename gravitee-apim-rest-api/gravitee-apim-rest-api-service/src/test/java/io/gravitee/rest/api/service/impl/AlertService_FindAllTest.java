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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
public class AlertService_FindAllTest extends AlertServiceTest {

    @Test
    public void findAll_should_find() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity newAlertTriggerEntity1 = getNewAlertTriggerEntity();
        NewAlertTriggerEntity newAlertTriggerEntity2 = getNewAlertTriggerEntity();
        NewAlertTriggerEntity newAlertTriggerEntity3 = getNewAlertTriggerEntity();

        Set<AlertTrigger> alertTriggers = Set.of(
            getAlertTriggerFromNew(newAlertTriggerEntity1),
            getAlertTriggerFromNew(newAlertTriggerEntity2),
            getAlertTriggerFromNew(newAlertTriggerEntity3)
        );

        when(alertTriggerRepository.findAll()).thenReturn(alertTriggers);

        List<AlertTriggerEntity> results = alertService.findAll();

        results
            .stream()
            .map(AlertTriggerEntity::getId)
            .forEach(id -> assertTrue(alertTriggers.stream().anyMatch(alertTrigger -> alertTrigger.getId().equals(id))));
    }

    @Test
    public void findAll_should_throw_TechnicalManagementException_when_technicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(alertTriggerRepository.findAll()).thenThrow(TechnicalException.class);

            alertService.findAll();
        });
    }

    @Test
    public void findAll_should_skip_unreadable_trigger() throws TechnicalException, JsonProcessingException {
        NewAlertTriggerEntity readable = getNewAlertTriggerEntity();

        when(alertTriggerRepository.findAll()).thenReturn(
            Set.of(getAlertTriggerWithUnreadableDefinition(getNewAlertTriggerEntity()), getAlertTriggerFromNew(readable))
        );

        List<AlertTriggerEntity> results = alertService.findAll();

        assertEquals(1, results.size());
        assertEquals(readable.getId(), results.get(0).getId());
    }
}
