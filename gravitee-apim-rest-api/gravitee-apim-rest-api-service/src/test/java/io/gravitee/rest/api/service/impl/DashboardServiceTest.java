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

import static io.gravitee.repository.management.model.Audit.AuditProperties.DASHBOARD;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_CREATED;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_DELETED;
import static io.gravitee.repository.management.model.Dashboard.AuditEvent.DASHBOARD_UPDATED;
import static io.gravitee.rest.api.model.DashboardReferenceType.ENVIRONMENT;
import static io.gravitee.rest.api.model.DashboardType.API;
import static io.gravitee.rest.api.model.DashboardType.APPLICATION;
import static io.gravitee.rest.api.model.DashboardType.PLATFORM;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static java.util.Optional.empty;
import static java.util.Optional.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.common.collect.ImmutableMap;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.DashboardRepository;
import io.gravitee.repository.management.model.Dashboard;
import io.gravitee.repository.management.model.DashboardType;
import io.gravitee.rest.api.model.DashboardEntity;
import io.gravitee.rest.api.model.NewDashboardEntity;
import io.gravitee.rest.api.model.UpdateDashboardEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.DashboardService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.DashboardNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.assertj.core.api.Assertions;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Azize ELAMRANI (azize at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DashboardServiceTest {

    private static final String DASHBOARD_ID = "id-dashboard";

    @InjectMocks
    private DashboardService dashboardService = new DashboardServiceImpl();

    @Mock
    private DashboardRepository dashboardRepository;

    @Mock
    private AuditService auditService;

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);

    @Spy
    private EndUserDisplaySettingDomainService endUserDisplaySetting = new EndUserDisplaySettingDomainService(parametersQueryService);

    @Test
    void should_find_by_reference_and_type() throws TechnicalException {
        final Dashboard dashboard = Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT.name())
            .type(PLATFORM.name())
            .queryFilter("QUERY FILTER")
            .createdAt(new Date(1))
            .updatedAt(new Date(2))
            .build();
        when(dashboardRepository.findByReferenceAndType("ENVIRONMENT", "REF_ID", PLATFORM.name())).thenReturn(singletonList(dashboard));

        final List<DashboardEntity> dashboards = dashboardService.findByReferenceAndType(ENVIRONMENT, "REF_ID", DashboardType.PLATFORM);
        final DashboardEntity dashboardEntity = dashboards.iterator().next();
        assertThat(dashboardEntity.getId()).isEqualTo(DASHBOARD_ID);
        assertThat(dashboardEntity.getName()).isEqualTo("NAME");
        assertThat(dashboardEntity.getDefinition()).isEqualTo("DEFINITION");
        assertThat(dashboardEntity.getOrder()).isOne();
        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        assertThat(dashboardEntity.getReferenceType()).isEqualTo(ENVIRONMENT.name());
        assertThat(dashboardEntity.getType()).isEqualTo(PLATFORM.name());
        assertThat(dashboardEntity.getQueryFilter()).isEqualTo("QUERY FILTER");
        assertThat(dashboardEntity.getCreatedAt()).isEqualTo(new Date(1));
        assertThat(dashboardEntity.getUpdatedAt()).isEqualTo(new Date(2));
    }

    @Test
    void should_find_by_reference_and_id() throws TechnicalException {
        final Dashboard dashboard = Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("ENV_ID")
            .referenceType(ENVIRONMENT.name())
            .type(PLATFORM.name())
            .queryFilter("QUERY FILTER")
            .createdAt(new Date(1))
            .updatedAt(new Date(2))
            .build();
        when(dashboardRepository.findByReferenceAndId("ENVIRONMENT", "ENV_ID", DASHBOARD_ID)).thenReturn(of(dashboard));

        final DashboardEntity dashboardEntity = dashboardService.findByReferenceAndId(ENVIRONMENT, "ENV_ID", DASHBOARD_ID);
        assertThat(dashboardEntity.getId()).isEqualTo(DASHBOARD_ID);
        assertThat(dashboardEntity.getName()).isEqualTo("NAME");
        assertThat(dashboardEntity.getDefinition()).isEqualTo("DEFINITION");
        assertThat(dashboardEntity.getOrder()).isOne();
        assertThat(dashboardEntity.getReferenceId()).isEqualTo("ENV_ID");
        assertThat(dashboardEntity.getReferenceType()).isEqualTo(ENVIRONMENT.name());
        assertThat(dashboardEntity.getType()).isEqualTo(PLATFORM.name());
        assertThat(dashboardEntity.getQueryFilter()).isEqualTo("QUERY FILTER");
        assertThat(dashboardEntity.getCreatedAt()).isEqualTo(new Date(1));
        assertThat(dashboardEntity.getUpdatedAt()).isEqualTo(new Date(2));
    }

    @Test
    void should_not_find_by_id() throws TechnicalException {
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "ENV_ID", DASHBOARD_ID)).thenReturn(empty());
        Assertions.assertThatThrownBy(() -> dashboardService.findByReferenceAndId(ENVIRONMENT, "ENV_ID", DASHBOARD_ID)).isInstanceOf(
            DashboardNotFoundException.class
        );
    }

    @Test
    void should_find_all() throws TechnicalException {
        final Dashboard dashboard = Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT.name())
            .type(PLATFORM.name())
            .queryFilter("QUERY FILTER")
            .createdAt(new Date(1))
            .updatedAt(new Date(2))
            .build();
        when(dashboardRepository.findAll()).thenReturn(singleton(dashboard));

        final List<DashboardEntity> dashboards = dashboardService.findAll();
        final DashboardEntity dashboardEntity = dashboards.iterator().next();
        assertThat(dashboardEntity.getId()).isEqualTo(DASHBOARD_ID);
        assertThat(dashboardEntity.getName()).isEqualTo("NAME");
        assertThat(dashboardEntity.getDefinition()).isEqualTo("DEFINITION");
        assertThat(dashboardEntity.getOrder()).isOne();
        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        assertThat(dashboardEntity.getReferenceType()).isEqualTo(ENVIRONMENT.name());
        assertThat(dashboardEntity.getType()).isEqualTo(PLATFORM.name());
        assertThat(dashboardEntity.getQueryFilter()).isEqualTo("QUERY FILTER");
        assertThat(dashboardEntity.getCreatedAt()).isEqualTo(new Date(1));
        assertThat(dashboardEntity.getUpdatedAt()).isEqualTo(new Date(2));
    }

    @Test
    void should_create() throws TechnicalException {
        final NewDashboardEntity newDashboardEntity = NewDashboardEntity.builder()
            .name("NAME")
            .definition("DEFINITION")
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT)
            .type(PLATFORM)
            .queryFilter("QUERY FILTER")
            .build();

        final Dashboard createdDashboard = Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT.name())
            .type(PLATFORM.name())
            .queryFilter("QUERY FILTER")
            .createdAt(new Date())
            .updatedAt(new Date())
            .build();
        when(dashboardRepository.create(any())).thenReturn(createdDashboard);

        final Dashboard d = new Dashboard();
        d.setOrder(0);
        when(dashboardRepository.findByReferenceAndType("ENVIRONMENT", "DEFAULT", PLATFORM.name())).thenReturn(singletonList(d));

        final DashboardEntity dashboardEntity = dashboardService.create(GraviteeContext.getExecutionContext(), newDashboardEntity);

        assertThat(dashboardEntity.getId()).isNotNull();
        assertThat(dashboardEntity.getName()).isEqualTo("NAME");
        assertThat(dashboardEntity.getDefinition()).isEqualTo("DEFINITION");
        assertThat(dashboardEntity.getOrder()).isOne();
        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        assertThat(dashboardEntity.getReferenceType()).isEqualTo(ENVIRONMENT.name());
        assertThat(dashboardEntity.getType()).isEqualTo(PLATFORM.name());
        assertThat(dashboardEntity.getQueryFilter()).isEqualTo("QUERY FILTER");
        assertThat(dashboardEntity.getCreatedAt()).isNotNull();
        assertThat(dashboardEntity.getUpdatedAt()).isNotNull();

        verify(dashboardRepository, times(1)).create(
            argThat(
                argument ->
                    "NAME".equals(argument.getName()) &&
                    "DEFINITION".equals(argument.getDefinition()) &&
                    "REF_ID".equals(argument.getReferenceId()) &&
                    ENVIRONMENT.name().equals(argument.getReferenceType()) &&
                    PLATFORM.name().equals(argument.getType()) &&
                    "QUERY FILTER".equals(argument.getQueryFilter()) &&
                    Integer.valueOf(1).equals(argument.getOrder()) &&
                    !argument.getId().isEmpty() &&
                    argument.getCreatedAt() != null &&
                    argument.getUpdatedAt() != null
            )
        );
        verify(auditService, times(1)).createAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(
                auditLogData ->
                    auditLogData.getProperties().equals(ImmutableMap.of(DASHBOARD, DASHBOARD_ID)) &&
                    auditLogData.getEvent().equals(DASHBOARD_CREATED) &&
                    auditLogData.getOldValue() == null
            )
        );
    }

    @Test
    void should_update() throws TechnicalException {
        final UpdateDashboardEntity updateDashboardEntity = UpdateDashboardEntity.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT)
            .type(PLATFORM)
            .queryFilter("QUERY FILTER")
            .build();

        final Dashboard updatedDashboard = Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .definition("DEFINITION")
            .order(1)
            .referenceId("REF_ID")
            .referenceType(ENVIRONMENT.name())
            .type(PLATFORM.name())
            .queryFilter("QUERY FILTER")
            .createdAt(new Date())
            .updatedAt(new Date())
            .build();
        when(dashboardRepository.update(any())).thenReturn(updatedDashboard);
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(updatedDashboard));

        final DashboardEntity dashboardEntity = dashboardService.update(
            GraviteeContext.getExecutionContext(),
            ENVIRONMENT,
            "REF_ID",
            updateDashboardEntity
        );

        assertThat(dashboardEntity.getId()).isNotNull();
        assertThat(dashboardEntity.getName()).isEqualTo("NAME");
        assertThat(dashboardEntity.getDefinition()).isEqualTo("DEFINITION");
        assertThat(dashboardEntity.getOrder()).isOne();
        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        assertThat(dashboardEntity.getReferenceType()).isEqualTo("ENVIRONMENT");
        assertThat(dashboardEntity.getType()).isEqualTo(PLATFORM.name());
        assertThat(dashboardEntity.getQueryFilter()).isEqualTo("QUERY FILTER");
        assertThat(dashboardEntity.getCreatedAt()).isNotNull();
        assertThat(dashboardEntity.getUpdatedAt()).isNotNull();

        verify(dashboardRepository, times(1)).update(
            argThat(
                argument ->
                    "NAME".equals(argument.getName()) &&
                    "DEFINITION".equals(argument.getDefinition()) &&
                    "REF_ID".equals(argument.getReferenceId()) &&
                    ENVIRONMENT.name().equals(argument.getReferenceType()) &&
                    PLATFORM.name().equals(argument.getType()) &&
                    "QUERY FILTER".equals(argument.getQueryFilter()) &&
                    Integer.valueOf(1).equals(argument.getOrder()) &&
                    DASHBOARD_ID.equals(argument.getId()) &&
                    argument.getCreatedAt() == null &&
                    argument.getUpdatedAt() != null
            )
        );
        verify(auditService, times(1)).createAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(
                auditLogData ->
                    auditLogData.getProperties().equals(ImmutableMap.of(DASHBOARD, DASHBOARD_ID)) &&
                    auditLogData.getEvent().equals(DASHBOARD_UPDATED)
            )
        );
    }

    @Test
    void should_not_update() throws TechnicalException {
        final UpdateDashboardEntity updateDashboardEntity = UpdateDashboardEntity.builder().id(DASHBOARD_ID).build();

        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(empty());

        Assertions.assertThatThrownBy(() ->
            dashboardService.update(GraviteeContext.getExecutionContext(), ENVIRONMENT, "REF_ID", updateDashboardEntity)
        ).isInstanceOf(DashboardNotFoundException.class);
    }

    @Test
    void should_keep_the_stored_environment_when_body_names_another_one() throws TechnicalException {
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(aStoredDashboard(1)));
        when(dashboardRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final DashboardEntity dashboardEntity = dashboardService.update(
            GraviteeContext.getExecutionContext(),
            ENVIRONMENT,
            "REF_ID",
            anUpdateWithReference("OTHER_ENV", 1)
        );

        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        verify(dashboardRepository).update(argThat(argument -> "REF_ID".equals(argument.getReferenceId())));
        verify(dashboardRepository, never()).update(argThat(argument -> "OTHER_ENV".equals(argument.getReferenceId())));
    }

    @Test
    void should_reorder_within_the_stored_environment_when_body_names_another_one() throws TechnicalException {
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(aStoredDashboard(1)));
        when(dashboardRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final DashboardEntity dashboardEntity = dashboardService.update(
            GraviteeContext.getExecutionContext(),
            ENVIRONMENT,
            "REF_ID",
            anUpdateWithReference("OTHER_ENV", 2)
        );

        assertThat(dashboardEntity.getReferenceId()).isEqualTo("REF_ID");
        verify(dashboardRepository).findByReferenceAndType(ENVIRONMENT.name(), "REF_ID", PLATFORM.name());
        verify(dashboardRepository, never()).findByReferenceAndType(any(), eq("OTHER_ENV"), any());
        verify(dashboardRepository, never()).update(argThat(argument -> "OTHER_ENV".equals(argument.getReferenceId())));
    }

    @Test
    void should_delete() throws TechnicalException {
        final Dashboard dashboard = mock(Dashboard.class);
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(dashboard));

        dashboardService.delete(GraviteeContext.getExecutionContext(), ENVIRONMENT, "REF_ID", DASHBOARD_ID);

        verify(dashboardRepository, times(1)).delete(DASHBOARD_ID);
        verify(auditService, times(1)).createAuditLog(
            eq(GraviteeContext.getExecutionContext()),
            argThat(
                auditLogData ->
                    auditLogData.getProperties().equals(ImmutableMap.of(DASHBOARD, DASHBOARD_ID)) &&
                    auditLogData.getEvent().equals(DASHBOARD_DELETED) &&
                    auditLogData.getOldValue() == null &&
                    auditLogData.getNewValue().equals(dashboard)
            )
        );
    }

    @Test
    void should_swap_a_dashboard_moved_up_with_the_one_above() throws TechnicalException {
        final Dashboard first = aStoredDashboard(1).toBuilder().id("first").build();
        final Dashboard second = aStoredDashboard(2).toBuilder().id("second").build();
        final Dashboard moved = aStoredDashboard(3);
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(moved));
        when(dashboardRepository.findByReferenceAndType(ENVIRONMENT.name(), "REF_ID", PLATFORM.name())).thenReturn(
            List.of(first, second, moved)
        );
        when(dashboardRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final DashboardEntity dashboardEntity = dashboardService.update(
            GraviteeContext.getExecutionContext(),
            ENVIRONMENT,
            "REF_ID",
            anUpdateWithReference("REF_ID", 2)
        );

        assertThat(dashboardEntity.getOrder()).isEqualTo(2);
        final ArgumentCaptor<Dashboard> updated = ArgumentCaptor.forClass(Dashboard.class);
        verify(dashboardRepository, times(2)).update(updated.capture());
        assertThat(updated.getAllValues())
            .extracting(Dashboard::getId, Dashboard::getOrder)
            .containsExactlyInAnyOrder(Tuple.tuple("second", 3), Tuple.tuple(DASHBOARD_ID, 2));
    }

    @Test
    void should_move_a_dashboard_ordered_past_the_last_one_to_the_last_position() throws TechnicalException {
        final Dashboard moved = aStoredDashboard(1);
        final Dashboard second = aStoredDashboard(2).toBuilder().id("second").build();
        final Dashboard third = aStoredDashboard(3).toBuilder().id("third").build();
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(moved));
        when(dashboardRepository.findByReferenceAndType(ENVIRONMENT.name(), "REF_ID", PLATFORM.name())).thenReturn(
            List.of(moved, second, third)
        );
        when(dashboardRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final DashboardEntity dashboardEntity = dashboardService.update(
            GraviteeContext.getExecutionContext(),
            ENVIRONMENT,
            "REF_ID",
            anUpdateWithReference("REF_ID", 9)
        );

        assertThat(dashboardEntity.getOrder()).isEqualTo(3);
        final ArgumentCaptor<Dashboard> updated = ArgumentCaptor.forClass(Dashboard.class);
        verify(dashboardRepository, times(3)).update(updated.capture());
        assertThat(updated.getAllValues())
            .extracting(Dashboard::getId, Dashboard::getOrder)
            .containsExactlyInAnyOrder(Tuple.tuple("second", 1), Tuple.tuple("third", 2), Tuple.tuple(DASHBOARD_ID, 3));
    }

    @Test
    void should_renumber_the_remaining_dashboards_of_the_same_type_from_one_on_delete() throws TechnicalException {
        final Dashboard first = aStoredDashboard(1).toBuilder().id("first").build();
        final Dashboard third = aStoredDashboard(4).toBuilder().id("third").build();
        final Dashboard fourth = aStoredDashboard(5).toBuilder().id("fourth").build();
        when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(aStoredDashboard(2)));
        when(dashboardRepository.findByReferenceAndType(ENVIRONMENT.name(), "REF_ID", PLATFORM.name())).thenReturn(
            List.of(first, third, fourth)
        );

        dashboardService.delete(GraviteeContext.getExecutionContext(), ENVIRONMENT, "REF_ID", DASHBOARD_ID);

        final ArgumentCaptor<Dashboard> updated = ArgumentCaptor.forClass(Dashboard.class);
        verify(dashboardRepository, times(2)).update(updated.capture());
        assertThat(updated.getAllValues())
            .extracting(Dashboard::getId, Dashboard::getOrder)
            .containsExactlyInAnyOrder(Tuple.tuple("third", 2), Tuple.tuple("fourth", 3));
    }

    @SneakyThrows
    @Test
    void should_find_all_by_reference() {
        var firstApiDashboard = Dashboard.builder()
            .id("firstApiDashboard")
            .referenceType(ENVIRONMENT.name())
            .referenceId("ENV_ID")
            .type(API.name())
            .order(0)
            .build();
        var secondApiDashboard = firstApiDashboard.toBuilder().id("secondApiDashboard").order(1).build();
        var thirdApiDashboard = firstApiDashboard.toBuilder().id("thirdApiDashboard").order(2).build();
        var firstAppDashboard = firstApiDashboard.toBuilder().id("firstAppDashboard").type(APPLICATION.name()).build();
        var secondAppDashboard = secondApiDashboard.toBuilder().id("secondAppDashboard").type(APPLICATION.name()).build();
        var firstPlatformDashboard = firstApiDashboard.toBuilder().id("firstPlatformDashboard").type(PLATFORM.name()).build();

        when(dashboardRepository.findByReference(ENVIRONMENT.name(), "ENV_ID"))
            // returns an unordered list
            .thenReturn(
                List.of(
                    secondApiDashboard,
                    firstPlatformDashboard,
                    thirdApiDashboard,
                    firstAppDashboard,
                    firstApiDashboard,
                    secondAppDashboard
                )
            );
        final List<DashboardEntity> result = dashboardService.findAllByReference(ENVIRONMENT, "ENV_ID");
        assertThat(result)
            .hasSize(6)
            .extracting(DashboardEntity::getId)
            .containsExactly(
                "firstApiDashboard",
                "secondApiDashboard",
                "thirdApiDashboard",
                "firstAppDashboard",
                "secondAppDashboard",
                "firstPlatformDashboard"
            );
    }

    @SneakyThrows
    @Test
    void should_initialize_environment() {
        when(dashboardRepository.findByReferenceAndType(eq(ENVIRONMENT.name()), eq("ENV_ID"), any())).thenReturn(List.of());
        when(dashboardRepository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
        dashboardService.initialize(new ExecutionContext("ORG_ID", "ENV_ID"));
        final ArgumentCaptor<Dashboard> dashboardArgumentCaptor = ArgumentCaptor.forClass(Dashboard.class);
        verify(dashboardRepository, times(9)).create(dashboardArgumentCaptor.capture());

        assertThat(dashboardArgumentCaptor.getAllValues())
            .hasSize(9)
            .extracting(Dashboard::getReferenceId, Dashboard::getType, Dashboard::getName)
            .containsExactly(
                Tuple.tuple("ENV_ID", PLATFORM.name(), "Global dashboard"),
                Tuple.tuple("ENV_ID", PLATFORM.name(), "Geo dashboard"),
                Tuple.tuple("ENV_ID", PLATFORM.name(), "User dashboard"),
                Tuple.tuple("ENV_ID", API.name(), "Global dashboard"),
                Tuple.tuple("ENV_ID", API.name(), "Geo dashboard"),
                Tuple.tuple("ENV_ID", API.name(), "User dashboard"),
                Tuple.tuple("ENV_ID", APPLICATION.name(), "Global dashboard"),
                Tuple.tuple("ENV_ID", APPLICATION.name(), "Geo dashboard"),
                Tuple.tuple("ENV_ID", APPLICATION.name(), "User dashboard")
            );
    }

    private static Dashboard aStoredDashboard(int order) {
        return Dashboard.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .referenceType(ENVIRONMENT.name())
            .referenceId("REF_ID")
            .type(PLATFORM.name())
            .order(order)
            .build();
    }

    private static UpdateDashboardEntity anUpdateWithReference(String referenceId, int order) {
        return UpdateDashboardEntity.builder()
            .id(DASHBOARD_ID)
            .name("NAME")
            .order(order)
            .referenceType(ENVIRONMENT)
            .referenceId(referenceId)
            .type(PLATFORM)
            .build();
    }

    @Nested
    class EndUser {

        private static final ExecutionContext ORGANIZATION_CONTEXT = new ExecutionContext("organization-id", "environment-id");
        private static final ObjectMapper JSON = new ObjectMapper();
        private static final String HIDDEN = DashboardServiceImpl.HIDDEN_END_USER_SUBHEAD;

        @Test
        void should_explain_the_hidden_end_user_in_the_subhead_of_its_widgets_while_the_organization_does_not_display_it()
            throws Exception {
            var stored = aDashboard(defaultDefinition("api_user.json"));

            var shown = dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(stored)).getFirst();

            var shownWidgets = JSON.readTree(shown.getDefinition());
            var storedWidgets = JSON.readTree(stored.getDefinition());
            assertThat(shownWidgets.size()).isEqualTo(storedWidgets.size());
            assertThat(shownWidgets.get(0).path("title").asText()).isEqualTo("Hits by users");
            assertThat(shownWidgets.get(0).path("subhead").asText()).isEqualTo(HIDDEN);
            assertThat(withoutSubhead(shownWidgets.get(0))).isEqualTo(withoutSubhead(storedWidgets.get(0)));
            for (int position = 1; position < storedWidgets.size(); position++) {
                assertThat(shownWidgets.get(position)).isEqualTo(storedWidgets.get(position));
            }
        }

        @Test
        void should_explain_the_hidden_end_user_in_a_widget_histogramming_it() throws Exception {
            var stored = aDashboard(
                "[" +
                    widget("Users over time", "\"aggs\": \"avg:response-time%3Bfield:user\"") +
                    "," +
                    widget("Statuses over time", "\"aggs\": \"field:status\"") +
                    "]"
            );

            var shown = JSON.readTree(
                dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(stored)).getFirst().getDefinition()
            );

            assertThat(shown.get(0).path("subhead").asText()).isEqualTo(HIDDEN);
            assertThat(shown.get(1).has("subhead")).isFalse();
        }

        @Test
        void should_leave_the_stored_dashboard_unchanged() throws Exception {
            var definition = defaultDefinition("api_user.json");
            var stored = aDashboard(definition);

            dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(stored));

            assertThat(stored.getDefinition()).isEqualTo(definition);
            verifyNoInteractions(dashboardRepository);
        }

        @Test
        void should_show_the_dashboards_as_stored_while_the_organization_displays_the_end_user() throws Exception {
            givenTheOrganizationDisplaysTheEndUser();
            var stored = aDashboard(defaultDefinition("api_user.json"));

            var shown = dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(stored));

            assertThat(shown.getFirst().getDefinition()).isEqualTo(stored.getDefinition());
        }

        @Test
        void should_not_read_the_setting_when_no_widget_names_the_end_user() throws Exception {
            dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(aDashboard(defaultDefinition("api_global.json"))));

            verifyNoInteractions(parametersQueryService);
        }

        @Test
        void should_keep_a_definition_that_is_not_json_as_is() {
            var shown = dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(aDashboard("not json")));

            assertThat(shown.getFirst().getDefinition()).isEqualTo("not json");
        }

        @Test
        void should_read_a_definition_holding_a_stray_percent_sign() throws Exception {
            var stored = aDashboard(
                "[" + widget("Custom", "\"aggs\": \"field:custom.a%b\"") + "," + widget("Users", "\"field\": \"user\"") + "]"
            );

            var shown = JSON.readTree(
                dashboardService.explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(stored)).getFirst().getDefinition()
            );

            assertThat(shown.get(0).has("subhead")).isFalse();
            assertThat(shown.get(1).path("subhead").asText()).isEqualTo(HIDDEN);
        }

        /** The Console settings page reads the dashboards, then saves a whole one back to reorder or toggle it. */
        @Test
        void should_put_the_stored_subhead_back_when_a_read_dashboard_is_saved_back() throws Exception {
            var stored = aStoredDashboard(defaultDefinition("api_user.json"));
            var read = dashboardService
                .explainingHiddenEndUser(ORGANIZATION_CONTEXT, List.of(aDashboard(stored.getDefinition())))
                .getFirst();
            givenStored(stored);

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(read.getDefinition(), false));

            var saved = savedDashboard();
            assertThat(JSON.readTree(saved.getDefinition())).isEqualTo(JSON.readTree(stored.getDefinition()));
            assertThat(saved.isEnabled()).isFalse();
        }

        /** The editor's grid moves and resizes widgets: an end-user widget is kept where it was sent, with its stored subhead. */
        @Test
        void should_keep_an_end_user_widget_moved_by_the_editor_with_its_stored_subhead() throws Exception {
            givenStored(
                aStoredDashboard(
                    "[" +
                        placed("Users", "Who calls", "\"field\": \"user\"", 0, 0) +
                        "," +
                        placed("Statuses", "Codes", "\"field\": \"status\"", 0, 2) +
                        "]"
                )
            );
            var sent =
                "[" +
                placed("Statuses", "Codes", "\"field\": \"status\"", 0, 0) +
                "," +
                placed("Users", HIDDEN, "\"field\": \"user\"", 1, 0) +
                "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            assertThat(JSON.readTree(savedDashboard().getDefinition())).isEqualTo(
                JSON.readTree(
                    "[" +
                        placed("Statuses", "Codes", "\"field\": \"status\"", 0, 0) +
                        "," +
                        placed("Users", "Who calls", "\"field\": \"user\"", 1, 0) +
                        "]"
                )
            );
        }

        /** The Console tags each widget it loads with a random {@code $uid}, which {@code angular.toJson} keeps. */
        @Test
        void should_keep_an_end_user_widget_tagged_by_the_editor_with_its_stored_subhead() throws Exception {
            var users = placed("Users", "Who calls", "\"field\": \"user\"", 0, 0);
            var statuses = placed("Statuses", "Codes", "\"field\": \"status\"", 0, 2);
            givenStored(aStoredDashboard("[" + users + "," + statuses + "]"));
            var taggedStatuses = tagged(statuses);
            var sent = "[" + tagged(placed("Users", HIDDEN, "\"field\": \"user\"", 0, 0)) + "," + taggedStatuses + "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            var saved = JSON.readTree(savedDashboard().getDefinition());
            assertThat(saved.get(0).path("subhead").asText()).isEqualTo("Who calls");
            assertThat(saved.get(0).has("$uid")).isTrue();
            assertThat(saved.get(1)).isEqualTo(JSON.readTree(taggedStatuses));
        }

        @Test
        void should_place_an_end_user_widget_stored_without_a_position_where_it_was_sent() throws Exception {
            givenStored(aStoredDashboard("[" + widget("Users", "\"field\": \"user\"") + "]"));
            var sent = "[" + placed("Users", HIDDEN, "\"field\": \"user\"", 0, 0) + "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            var saved = JSON.readTree(savedDashboard().getDefinition()).get(0);
            assertThat(saved.path("row").asInt()).isZero();
            assertThat(saved.has("subhead")).isFalse();
        }

        /** The reads no longer leave end-user widgets out, so one missing from an update was deleted on purpose. */
        @Test
        void should_delete_an_end_user_widget_left_out_of_a_saved_back_definition() throws Exception {
            givenStored(
                aStoredDashboard(
                    "[" +
                        widget("Users", "\"field\": \"user\"") +
                        "," +
                        widget("Statuses", "\"field\": \"status\"") +
                        "," +
                        widget("Users over time", "\"aggs\": \"field:user\"") +
                        "]"
                )
            );
            var sent = "[" + widget("Users", "\"field\": \"user\"") + "," + widget("Statuses", "\"field\": \"status\"") + "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            assertThat(titles(savedDashboard().getDefinition())).containsExactly("Users", "Statuses");
        }

        /** The Console's table configuration rewrites the columns and the sort order when its pencil is clicked. */
        @Test
        void should_keep_presentation_changes_to_an_end_user_widget() throws Exception {
            givenStored(
                aStoredDashboard(
                    "[{\"title\": \"Hits by users\", \"subhead\": \"Who calls\", \"chart\": {\"type\": \"table\", \"columns\": [\"Users\", \"Hits\"], \"request\": {\"type\": \"group_by\", \"field\": \"user\"}}}]"
                )
            );
            var sent =
                "[{\"title\": \"Top users\", \"subhead\": \"" +
                HIDDEN.replace("\"", "\\\"") +
                "\", \"chart\": {\"type\": \"table\", \"columns\": [\"User\", \"Count\"], \"request\": {\"type\": \"group_by\", \"field\": \"user\", \"order\": \"-count:_key\"}}}]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            var saved = JSON.readTree(savedDashboard().getDefinition()).get(0);
            assertThat(saved.path("title").asText()).isEqualTo("Top users");
            assertThat(saved.path("subhead").asText()).isEqualTo("Who calls");
            assertThat(saved.path("chart").path("columns").get(0).asText()).isEqualTo("User");
            assertThat(saved.path("chart").path("request").path("order").asText()).isEqualTo("-count:_key");
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{\"title\": \"Users\", \"chart\": {\"type\": \"table\", \"request\": {\"field\": \"user.email\"}}}",
                "{\"title\": \"Users\", \"chart\": {\"type\": \"table\", \"request\": {\"type\": \"date_histo\", \"field\": \"user\"}}}",
                "{\"title\": \"Users\", \"chart\": {\"type\": \"table\", \"request\": {\"aggs\": \"field:user\"}}}",
                "{\"title\": \"Users\", \"chart\": {\"type\": \"table\", \"request\": {\"field\": \"user\", \"ranges\": \"0:10\"}}}",
            }
        )
        void should_refuse_changing_the_data_an_end_user_widget_asks_for_while_the_organization_does_not_display_it(String changed)
            throws Exception {
            when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(
                of(aStoredDashboard("[{\"title\": \"Users\", \"chart\": {\"type\": \"table\", \"request\": {\"field\": \"user\"}}}]"))
            );

            var refusal = catchThrowable(() ->
                dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack("[" + changed + "]", true))
            );

            assertThat(refusal).isInstanceOf(InvalidQueryException.class);
            verify(dashboardRepository, never()).update(any());
        }

        @Test
        void should_refuse_a_new_end_user_widget_while_the_organization_does_not_display_it() throws Exception {
            when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(
                of(aStoredDashboard("[" + widget("Users", "\"field\": \"user\"") + "]"))
            );
            var changed = "[" + widget("Users", "\"field\": \"user\"") + "," + widget("Users over time", "\"aggs\": \"field:user\"") + "]";

            var refusal = catchThrowable(() ->
                dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(changed, true))
            );

            assertThat(refusal).isInstanceOfSatisfying(InvalidQueryException.class, error -> {
                assertThat(error.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed");
                assertThat(error.getMessage()).isEqualTo(
                    "Dashboard widgets grouping or histogramming on the end user (user) cannot be added or changed while the organization setting 'logging.user.displayed' is off: remove them or enable the setting"
                );
            });
            verify(dashboardRepository, never()).update(any());
        }

        @Test
        void should_save_a_definition_holding_a_stray_percent_sign() throws Exception {
            var definition = "[" + widget("Custom", "\"aggs\": \"field:custom.a%b\"") + "," + widget("Users", "\"field\": \"user\"") + "]";
            givenStored(aStoredDashboard(definition));

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(definition, true));

            assertThat(JSON.readTree(savedDashboard().getDefinition())).isEqualTo(JSON.readTree(definition));
        }

        /** Deleting the only end-user widget sends none: the setting is not even read. */
        @Test
        void should_delete_the_only_end_user_widget_without_reading_the_setting() throws Exception {
            var stored = aStoredDashboard(defaultDefinition("api_user.json"));
            givenStored(stored);
            var withoutHitsByUsers = JSON.createArrayNode();
            JSON.readTree(stored.getDefinition()).forEach(widget -> {
                if (!"Hits by users".equals(widget.path("title").asText())) {
                    withoutHitsByUsers.add(widget);
                }
            });

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(withoutHitsByUsers.toString(), true));

            assertThat(titles(savedDashboard().getDefinition())).containsExactly("Hits by user agent", "Hits by OS", "Geomap");
            verifyNoInteractions(parametersQueryService);
        }

        /** Only the server's hidden-user text is replaced: a subhead the admin wrote in the editor is saved as written. */
        @Test
        void should_keep_a_subhead_written_by_the_admin_while_the_organization_does_not_display_the_end_user() throws Exception {
            givenStored(aStoredDashboard("[" + placed("Users", "Who calls", "\"field\": \"user\"", 0, 0) + "]"));
            var sent = "[" + placed("Users", "Our callers", "\"field\": \"user\"", 0, 0) + "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            assertThat(JSON.readTree(savedDashboard().getDefinition()).get(0).path("subhead").asText()).isEqualTo("Our callers");
        }

        /** An editor opened while the setting was off, saved once it is on: the server's hidden-user text is never stored. */
        @Test
        void should_never_store_the_hidden_end_user_subhead() throws Exception {
            givenTheOrganizationDisplaysTheEndUser();
            givenStored(aStoredDashboard("[" + placed("Users", "Who calls", "\"field\": \"user\"", 0, 0) + "]"));
            var sent =
                "[" +
                placed("Users", HIDDEN, "\"field\": \"user\"", 0, 0) +
                "," +
                placed("Users over time", HIDDEN, "\"aggs\": \"field:user\"", 1, 0) +
                "]";

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack(sent, true));

            var saved = JSON.readTree(savedDashboard().getDefinition());
            assertThat(saved.get(0).path("subhead").asText()).isEqualTo("Who calls");
            assertThat(saved.get(1).has("subhead")).isFalse();
        }

        @Test
        void should_store_the_sent_definition_while_the_organization_displays_the_end_user() throws Exception {
            givenTheOrganizationDisplaysTheEndUser();
            givenStored(aStoredDashboard(defaultDefinition("api_user.json")));

            dashboardService.update(ORGANIZATION_CONTEXT, ENVIRONMENT, "REF_ID", aSaveBack("[]", true));

            assertThat(savedDashboard().getDefinition()).isEqualTo("[]");
        }

        private void givenTheOrganizationDisplaysTheEndUser() {
            when(
                parametersQueryService.findAsBoolean(
                    Key.LOGGING_USER_DISPLAYED,
                    new ParameterContext(null, ORGANIZATION_CONTEXT.getOrganizationId(), ParameterReferenceType.ORGANIZATION)
                )
            ).thenReturn(true);
        }

        private void givenStored(Dashboard stored) throws TechnicalException {
            when(dashboardRepository.findByReferenceAndId(ENVIRONMENT.name(), "REF_ID", DASHBOARD_ID)).thenReturn(of(stored));
            when(dashboardRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));
        }

        private Dashboard savedDashboard() throws TechnicalException {
            var saved = ArgumentCaptor.forClass(Dashboard.class);
            verify(dashboardRepository).update(saved.capture());
            return saved.getValue();
        }

        private static JsonNode withoutSubhead(JsonNode widget) {
            var copy = widget.<ObjectNode>deepCopy();
            copy.remove("subhead");
            return copy;
        }

        private static String placed(String title, String subhead, String request, int row, int col) {
            return (
                "{\"row\": " +
                row +
                ", \"col\": " +
                col +
                ", \"sizeX\": 2, \"sizeY\": 1, \"title\": \"" +
                title +
                "\", \"subhead\": \"" +
                subhead.replace("\"", "\\\"") +
                "\", \"chart\": {\"request\": {" +
                request +
                "}}}"
            );
        }

        private static String tagged(String widget) {
            return "{\"$uid\": \"" + UUID.randomUUID() + "\", " + widget.substring(1);
        }

        private static String widget(String title, String request) {
            return "{\"title\": \"" + title + "\", \"chart\": {\"request\": {" + request + "}}}";
        }

        private static Dashboard aStoredDashboard(String definition) {
            return Dashboard.builder()
                .id(DASHBOARD_ID)
                .name("Users")
                .definition(definition)
                .order(1)
                .enabled(true)
                .referenceId("REF_ID")
                .referenceType(ENVIRONMENT.name())
                .type(API.name())
                .createdAt(new Date(1))
                .updatedAt(new Date(2))
                .build();
        }

        private static UpdateDashboardEntity aSaveBack(String definition, boolean enabled) {
            return UpdateDashboardEntity.builder()
                .id(DASHBOARD_ID)
                .name("Users")
                .definition(definition)
                .order(1)
                .enabled(enabled)
                .referenceId("REF_ID")
                .referenceType(ENVIRONMENT)
                .type(API)
                .build();
        }

        private static DashboardEntity aDashboard(String definition) {
            return DashboardEntity.builder().id(DASHBOARD_ID).name("Users").type(API.name()).definition(definition).build();
        }

        private static String defaultDefinition(String file) throws Exception {
            try (var definition = DashboardServiceTest.class.getResourceAsStream("/dashboards/" + file)) {
                return new String(definition.readAllBytes(), StandardCharsets.UTF_8);
            }
        }

        private static List<String> titles(String definition) throws Exception {
            var titles = new ArrayList<String>();
            JSON.readTree(definition).forEach(widget -> titles.add(widget.path("title").asText()));
            return titles;
        }
    }
}
