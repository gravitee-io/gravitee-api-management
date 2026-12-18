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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.alert.api.trigger.Trigger;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public class AlertService_ResyncTest extends AlertServiceTest {

    @Test
    public void should_not_resend_enabled_alert_mixing_window_based_condition_with_others_when_resyncing() throws Exception {
        shouldOnlyResendSupportedAlertWhenResyncing(true);
    }

    @Test
    public void should_not_resend_disabled_alert_mixing_window_based_condition_with_others_when_resyncing() throws Exception {
        shouldOnlyResendSupportedAlertWhenResyncing(false);
    }

    private void shouldOnlyResendSupportedAlertWhenResyncing(boolean enabled) throws Exception {
        var supportedAlert = getNewAlertTriggerEntity();
        var mixedAlert = getNewAlertTriggerEntity();
        mixedAlert.setConditions(conditions(List.of(THRESHOLD_CONDITION, AGGREGATION_CONDITION)));
        when(environmentService.findById(executionContext.getEnvironmentId())).thenReturn(
            EnvironmentEntity.builder().id(executionContext.getEnvironmentId()).organizationId(executionContext.getOrganizationId()).build()
        );
        when(alertTriggerRepository.findAll()).thenReturn(Set.of(stored(supportedAlert, enabled), stored(mixedAlert, enabled)));

        connectionListener().doOnConnect();

        var registered = ArgumentCaptor.forClass(Trigger.class);
        var unregistered = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider, atLeast(0)).register(registered.capture());
        verify(triggerProvider, atLeast(0)).unregister(unregistered.capture());
        assertThat(
            Stream.concat(registered.getAllValues().stream(), unregistered.getAllValues().stream()).map(Trigger::getId)
        ).containsExactly(supportedAlert.getId());
    }

    private AlertTrigger stored(NewAlertTriggerEntity alert, boolean enabled) throws JsonProcessingException {
        var trigger = getAlertTriggerFromNew(alert);
        trigger.setEnabled(enabled);
        return trigger;
    }

    private TriggerProvider.OnConnectionListener connectionListener() {
        var listeners = ArgumentCaptor.forClass(TriggerProvider.Listener.class);
        verify(triggerProvider, atLeastOnce()).addListener(listeners.capture());
        return listeners
            .getAllValues()
            .stream()
            .filter(TriggerProvider.OnConnectionListener.class::isInstance)
            .map(TriggerProvider.OnConnectionListener.class::cast)
            .reduce((first, second) -> second)
            .orElseThrow();
    }
}
