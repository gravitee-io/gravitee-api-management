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

import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.alert.api.condition.Filter;
import io.gravitee.alert.api.condition.StringCondition;
import io.gravitee.alert.api.trigger.Trigger;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.OrganizationEntity;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.exceptions.OrganizationNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class AlertService_OrganizationFilterTest extends AlertServiceTest {

    // The organization of the execution context set up by AlertServiceTest.
    private static final String REQUEST_ORGANIZATION = "DEFAULT";
    private static final String REQUEST_COCKPIT_ID = "request-cockpit.organization";
    private static final String ENVIRONMENT_ID = "environment";
    private static final String ENVIRONMENT_ORGANIZATION = "environment-organization";
    private static final String ENVIRONMENT_COCKPIT_ID = "environment-cockpit-organization";

    @BeforeEach
    void enableAlerting() {
        lenient()
            .when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION))
            .thenReturn(true);
        lenient().when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        lenient()
            .when(environmentService.findById(ENVIRONMENT_ID))
            .thenReturn(EnvironmentEntity.builder().id(ENVIRONMENT_ID).organizationId(ENVIRONMENT_ORGANIZATION).build());
    }

    private enum Operation {
        CREATE,
        UPDATE,
    }

    static Stream<Arguments> requestOrganizationAlerts() {
        return Stream.of(AlertReferenceType.API, AlertReferenceType.APPLICATION).flatMap(referenceType ->
            Stream.of(Operation.values()).map(operation -> Arguments.of(referenceType, operation))
        );
    }

    @ParameterizedTest(name = "{1} {0}")
    @MethodSource("requestOrganizationAlerts")
    void should_match_exactly_the_apim_and_cockpit_ids_of_the_request_organization_on_multi_tenant(
        AlertReferenceType referenceType,
        Operation operation
    ) throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        organization(REQUEST_ORGANIZATION, REQUEST_COCKPIT_ID);

        var filters = operation == Operation.CREATE
            ? filtersSentToTriggerProvider(alertOn(referenceType))
            : filtersSentToTriggerProviderOnUpdate(referenceType);
        var pattern = organizationFilter(filters).getPattern();

        assertThat(REQUEST_ORGANIZATION).matches(pattern);
        assertThat(REQUEST_COCKPIT_ID).matches(pattern);
        assertThat("another-organization").doesNotMatch(pattern);
        assertThat("request-cockpitXorganization").doesNotMatch(pattern);
        assertThat("*").doesNotMatch(pattern);
        assertThat("another-organization," + REQUEST_ORGANIZATION).doesNotMatch(pattern);
    }

    @Test
    void should_match_the_apim_and_cockpit_ids_of_the_environment_organization_on_multi_tenant() throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        organization(ENVIRONMENT_ORGANIZATION, ENVIRONMENT_COCKPIT_ID);

        var pattern = organizationFilter(filtersSentToTriggerProvider(alertOn(AlertReferenceType.ENVIRONMENT))).getPattern();

        assertThat(ENVIRONMENT_ORGANIZATION).matches(pattern);
        assertThat(ENVIRONMENT_COCKPIT_ID).matches(pattern);
        assertThat(REQUEST_ORGANIZATION).doesNotMatch(pattern);
        assertThat("*").matches(pattern);
        assertThat("another-organization," + ENVIRONMENT_ORGANIZATION).matches(pattern);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void should_only_match_the_apim_id_when_the_organization_has_no_cockpit_id(String cockpitId) throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        organization(REQUEST_ORGANIZATION, cockpitId);

        var pattern = organizationFilter(filtersSentToTriggerProvider(alertOn(AlertReferenceType.API))).getPattern();

        assertThat(REQUEST_ORGANIZATION).matches(pattern);
        assertThat("another-organization").doesNotMatch(pattern);
        assertThat("").doesNotMatch(pattern);
        assertThat(" ").doesNotMatch(pattern);
    }

    @ParameterizedTest
    @EnumSource(value = AlertReferenceType.class, names = { "API", "APPLICATION" })
    void should_keep_standalone_api_and_application_filters_unchanged(AlertReferenceType referenceType) throws Exception {
        var filters = filtersSentToTriggerProvider(alertOn(referenceType));

        assertThat(filters).noneMatch(filter -> "organization".equals(((StringCondition) filter).getProperty()));
        verifyNoInteractions(organizationService);
    }

    @Test
    void should_keep_standalone_environment_filters_unchanged() throws Exception {
        var pattern = organizationFilter(filtersSentToTriggerProvider(alertOn(AlertReferenceType.ENVIRONMENT))).getPattern();

        assertThat(ENVIRONMENT_ORGANIZATION).matches(pattern);
        assertThat(ENVIRONMENT_COCKPIT_ID).doesNotMatch(pattern);
        verifyNoInteractions(organizationService);
    }

    @Test
    void should_look_up_each_organization_once_and_keep_each_alert_on_its_organization_when_resyncing_on_multi_tenant() throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        organization(REQUEST_ORGANIZATION, REQUEST_COCKPIT_ID);
        organization(ENVIRONMENT_ORGANIZATION, ENVIRONMENT_COCKPIT_ID);
        when(environmentService.findById(executionContext.getEnvironmentId())).thenReturn(
            EnvironmentEntity.builder().id(executionContext.getEnvironmentId()).organizationId(REQUEST_ORGANIZATION).build()
        );
        var apiAlert = alertOn(AlertReferenceType.API);
        var applicationAlert = alertOn(AlertReferenceType.APPLICATION);
        var otherOrganizationAlert = alertOn(AlertReferenceType.API);
        when(alertTriggerRepository.findAll()).thenReturn(
            Set.of(
                getAlertTriggerFromNew(apiAlert),
                getAlertTriggerFromNew(applicationAlert),
                getAlertTriggerFromNew(otherOrganizationAlert, ENVIRONMENT_ID)
            )
        );

        connectionListener().doOnConnect();

        var triggers = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider, times(3)).unregister(triggers.capture());
        var patterns = triggers
            .getAllValues()
            .stream()
            .collect(toMap(Trigger::getId, trigger -> organizationFilter(trigger.getFilters()).getPattern()));
        assertThat(List.of(patterns.get(apiAlert.getId()), patterns.get(applicationAlert.getId()))).allSatisfy(pattern -> {
            assertThat(REQUEST_COCKPIT_ID).matches(pattern);
            assertThat(ENVIRONMENT_COCKPIT_ID).doesNotMatch(pattern);
        });
        assertThat(ENVIRONMENT_COCKPIT_ID).matches(patterns.get(otherOrganizationAlert.getId()));
        assertThat(REQUEST_COCKPIT_ID).doesNotMatch(patterns.get(otherOrganizationAlert.getId()));
        verify(organizationService, times(1)).findById(REQUEST_ORGANIZATION);
        verify(organizationService, times(1)).findById(ENVIRONMENT_ORGANIZATION);
    }

    @Test
    void should_keep_resyncing_and_match_the_apim_id_when_an_organization_is_not_found_on_multi_tenant() throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        when(organizationService.findById(REQUEST_ORGANIZATION)).thenThrow(new OrganizationNotFoundException(REQUEST_ORGANIZATION));
        organization(ENVIRONMENT_ORGANIZATION, ENVIRONMENT_COCKPIT_ID);
        when(environmentService.findById(executionContext.getEnvironmentId())).thenReturn(
            EnvironmentEntity.builder().id(executionContext.getEnvironmentId()).organizationId(REQUEST_ORGANIZATION).build()
        );
        var missingOrganizationApiAlert = alertOn(AlertReferenceType.API);
        var missingOrganizationApplicationAlert = alertOn(AlertReferenceType.APPLICATION);
        var otherOrganizationAlert = alertOn(AlertReferenceType.API);
        when(alertTriggerRepository.findAll()).thenReturn(
            Set.of(
                getAlertTriggerFromNew(missingOrganizationApiAlert),
                getAlertTriggerFromNew(missingOrganizationApplicationAlert),
                getAlertTriggerFromNew(otherOrganizationAlert, ENVIRONMENT_ID)
            )
        );

        connectionListener().doOnConnect();

        var triggers = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider, times(3)).unregister(triggers.capture());
        var patterns = triggers
            .getAllValues()
            .stream()
            .collect(toMap(Trigger::getId, trigger -> organizationFilter(trigger.getFilters()).getPattern()));
        assertThat(REQUEST_ORGANIZATION).matches(patterns.get(missingOrganizationApiAlert.getId()));
        assertThat(REQUEST_ORGANIZATION).matches(patterns.get(missingOrganizationApplicationAlert.getId()));
        assertThat(ENVIRONMENT_COCKPIT_ID).matches(patterns.get(otherOrganizationAlert.getId()));
        verify(organizationService, times(1)).findById(REQUEST_ORGANIZATION);
    }

    @Test
    void should_stop_resyncing_on_other_organization_lookup_failures_on_multi_tenant() throws Exception {
        when(installationTypeDomainService.isMultiTenant()).thenReturn(true);
        when(organizationService.findById(REQUEST_ORGANIZATION)).thenThrow(new TechnicalManagementException("repository unavailable"));
        when(environmentService.findById(executionContext.getEnvironmentId())).thenReturn(
            EnvironmentEntity.builder().id(executionContext.getEnvironmentId()).organizationId(REQUEST_ORGANIZATION).build()
        );
        when(alertTriggerRepository.findAll()).thenReturn(Set.of(getAlertTriggerFromNew(alertOn(AlertReferenceType.API))));

        assertThatThrownBy(() -> connectionListener().doOnConnect()).isInstanceOf(TechnicalManagementException.class);
    }

    private void organization(String id, String cockpitId) {
        var organization = new OrganizationEntity();
        organization.setId(id);
        organization.setCockpitId(cockpitId);
        when(organizationService.findById(id)).thenReturn(organization);
    }

    private NewAlertTriggerEntity alertOn(AlertReferenceType referenceType) {
        var alert = getNewAlertTriggerEntity();
        alert.setReferenceType(referenceType);
        if (referenceType == AlertReferenceType.ENVIRONMENT) {
            alert.setReferenceId(ENVIRONMENT_ID);
        }
        return alert;
    }

    // The fixture alert is disabled, so the alert service hands it to the trigger provider through unregister.
    private List<Filter> filtersSentToTriggerProvider(NewAlertTriggerEntity alert) throws Exception {
        when(alertTriggerRepository.create(any())).thenReturn(getAlertTriggerFromNew(alert));

        alertService.create(executionContext, alert);

        var trigger = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider).unregister(trigger.capture());
        return trigger.getValue().getFilters();
    }

    private List<Filter> filtersSentToTriggerProviderOnUpdate(AlertReferenceType referenceType) throws Exception {
        var alert = getUpdateAlertTriggerEntity();
        alert.setReferenceType(referenceType);
        var stored = getAlertTriggerFromUpdate(alert);
        when(alertTriggerRepository.findById(alert.getId())).thenReturn(Optional.of(stored));
        when(alertTriggerRepository.update(any())).thenReturn(stored);

        alertService.update(executionContext, alert);

        var trigger = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider).register(trigger.capture());
        return trigger.getValue().getFilters();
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

    private static StringCondition organizationFilter(List<Filter> filters) {
        return filters
            .stream()
            .map(StringCondition.class::cast)
            .filter(filter -> "organization".equals(filter.getProperty()))
            .reduce((first, second) -> {
                throw new AssertionError("Expected a single organization filter");
            })
            .orElseThrow(() -> new AssertionError("Expected an organization filter"));
    }
}
