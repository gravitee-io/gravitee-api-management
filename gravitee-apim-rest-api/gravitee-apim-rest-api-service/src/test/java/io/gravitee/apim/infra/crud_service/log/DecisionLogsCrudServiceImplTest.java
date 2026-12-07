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
package io.gravitee.apim.infra.crud_service.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.log.model.DecisionLogFilters;
import io.gravitee.apim.core.log.model.DecisionLogLookup;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DecisionLogsCrudServiceImplTest {

    private static final ExecutionContext CONTEXT = new ExecutionContext("org-1", "env-1");

    private MetricsRepository metricsRepository;
    private DecisionLogsCrudServiceImpl service;

    @BeforeEach
    void setUp() {
        metricsRepository = mock(MetricsRepository.class);
        service = new DecisionLogsCrudServiceImpl(metricsRepository);
    }

    @Test
    void does_not_query_the_index_when_no_api_is_in_scope() throws Exception {
        var response = service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder().decisionPointType("routing").apiIds(Set.of()).build(),
            new PageableImpl(1, 20)
        );

        assertThat(response.total()).isZero();
        verify(metricsRepository, never()).searchDecisionLogs(any(), any());
    }

    @Test
    void keeps_a_total_the_store_counted_as_a_lower_bound() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenReturn(LogResponse.lowerBound(10_000L, List.of()));

        var response = service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder().decisionPointType("routing").apiIds(Set.of("api-1")).build(),
            new PageableImpl(1, 20)
        );

        assertThat(response.totalIsLowerBound()).isTrue();
    }

    @Test
    void carries_the_kind_the_scope_the_filters_and_the_page_into_the_query() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenReturn(new LogResponse<>(0L, List.of()));

        service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder()
                .decisionPointType("routing")
                .apiIds(Set.of("api-1"))
                .from(1000L)
                .to(2000L)
                .decisionPointIds(Set.of("routed"))
                .reasons(Set.of("RULE"))
                .matchedRuleIds(Set.of("rule-urgent"))
                .matchedRuleEffects(Set.of("MATCHED"))
                .build(),
            new PageableImpl(2, 50)
        );

        var context = ArgumentCaptor.forClass(QueryContext.class);
        var query = ArgumentCaptor.forClass(DecisionLogQuery.class);
        verify(metricsRepository).searchDecisionLogs(context.capture(), query.capture());
        assertThat(context.getValue().getOrgId()).isEqualTo("org-1");
        assertThat(context.getValue().getEnvId()).isEqualTo("env-1");
        assertThat(query.getValue())
            .extracting(
                DecisionLogQuery::getDecisionPointType,
                DecisionLogQuery::getApiIds,
                DecisionLogQuery::getFrom,
                DecisionLogQuery::getTo,
                DecisionLogQuery::getDecisionPointIds,
                DecisionLogQuery::getReasons,
                DecisionLogQuery::getMatchedRuleIds,
                DecisionLogQuery::getMatchedRuleEffects,
                DecisionLogQuery::getPage,
                DecisionLogQuery::getSize
            )
            .containsExactly(
                "routing",
                Set.of("api-1"),
                1000L,
                2000L,
                Set.of("routed"),
                Set.of("RULE"),
                Set.of("rule-urgent"),
                Set.of("MATCHED"),
                2,
                50
            );
    }

    @Test
    void carries_the_filters_every_kind_of_decision_shares_into_the_query() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenReturn(new LogResponse<>(0L, List.of()));

        service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder()
                .decisionPointType("authz")
                .apiIds(Set.of("api-1"))
                .matchedRuleNames(Set.of("deny-writers"))
                .matchedRuleNamePrefixes(Set.of("deny-writers#"))
                .decisionPointVersions(Set.of("8"))
                .checkpoints(Set.of("request"))
                .callers(Set.of("pep"))
                .actions(Set.of("read"))
                .statuses(Set.of("error"))
                .indeterminateCauses(Set.of("ERROR"))
                .errorTypes(Set.of("evaluation_timeout"))
                .subjects(Set.of(new DecisionLogFilters.EntityRef("User", "alice")))
                .resources(
                    Set.of(
                        new DecisionLogFilters.EntityRef("Doc", "d1"),
                        new DecisionLogFilters.EntityRef(null, "d2"),
                        new DecisionLogFilters.EntityRef("Folder", null)
                    )
                )
                .reasonContains("applicable")
                .text("req-1")
                .textApiIds(Set.of("api-2"))
                .build(),
            new PageableImpl(1, 20)
        );

        var query = ArgumentCaptor.forClass(DecisionLogQuery.class);
        verify(metricsRepository).searchDecisionLogs(any(), query.capture());
        assertThat(query.getValue())
            .extracting(
                DecisionLogQuery::getMatchedRuleNames,
                DecisionLogQuery::getMatchedRuleNamePrefixes,
                DecisionLogQuery::getDecisionPointVersions,
                DecisionLogQuery::getCheckpoints,
                DecisionLogQuery::getCallers,
                DecisionLogQuery::getActions,
                DecisionLogQuery::getStatuses,
                DecisionLogQuery::getIndeterminateCauses,
                DecisionLogQuery::getErrorTypes,
                DecisionLogQuery::getSubjects,
                DecisionLogQuery::getResources,
                DecisionLogQuery::getReasonContains,
                DecisionLogQuery::getText,
                DecisionLogQuery::getTextApiIds
            )
            .containsExactly(
                Set.of("deny-writers"),
                Set.of("deny-writers#"),
                Set.of("8"),
                Set.of("request"),
                Set.of("pep"),
                Set.of("read"),
                Set.of("error"),
                Set.of("ERROR"),
                Set.of("evaluation_timeout"),
                Set.of(new DecisionLogQuery.EntityRef("User", "alice")),
                Set.of(
                    new DecisionLogQuery.EntityRef("Doc", "d1"),
                    new DecisionLogQuery.EntityRef(null, "d2"),
                    new DecisionLogQuery.EntityRef("Folder", null)
                ),
                "applicable",
                "req-1",
                Set.of("api-2")
            );
    }

    @Test
    void finds_a_decision_by_its_event_within_the_calling_environment() throws Exception {
        when(metricsRepository.findDecisionLog(any(), any())).thenReturn(
            Optional.of(DecisionLog.builder().eventId("evt-1").organizationId("org-1").environmentId("env-1").verdict("PERMIT").build())
        );

        var decision = service.findDecisionLog(
            CONTEXT,
            DecisionLogLookup.builder().decisionPointType("authz").apiId("api-1").eventId("evt-1").phase("RESOLVED").build()
        );

        var context = ArgumentCaptor.forClass(QueryContext.class);
        verify(metricsRepository).findDecisionLog(
            context.capture(),
            argThat(
                l ->
                    l.decisionPointType().equals("authz") &&
                    l.apiId().equals("api-1") &&
                    l.eventId().equals("evt-1") &&
                    "RESOLVED".equals(l.phase())
            )
        );
        assertThat(context.getValue().getOrgId()).isEqualTo("org-1");
        assertThat(context.getValue().getEnvId()).isEqualTo("env-1");
        assertThat(decision)
            .get()
            .extracting(d -> d.eventId(), d -> d.organizationId(), d -> d.environmentId(), d -> d.verdict())
            .containsExactly("evt-1", "org-1", "env-1", "PERMIT");
    }

    @Test
    void finds_nothing_when_no_decision_has_the_event() throws Exception {
        when(metricsRepository.findDecisionLog(any(), any())).thenReturn(Optional.empty());

        assertThat(service.findDecisionLog(CONTEXT, lookup("authz", "api-1", "evt-1"))).isEmpty();
    }

    @Test
    void reports_a_lookup_without_a_kind_as_the_caller_s_error() throws Exception {
        assertThatThrownBy(() -> service.findDecisionLog(CONTEXT, lookup(null, "api-1", "evt-1")))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("decisionPointType must be given");
        verify(metricsRepository, never()).findDecisionLog(any(), any());
    }

    @Test
    void reports_a_lookup_without_an_event_as_the_caller_s_error() throws Exception {
        assertThatThrownBy(() -> service.findDecisionLog(CONTEXT, lookup("authz", "api-1", " ")))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("eventId must be given");
        verify(metricsRepository, never()).findDecisionLog(any(), any());
    }

    @Test
    void reports_a_failed_lookup_as_technical() throws Exception {
        when(metricsRepository.findDecisionLog(any(), any())).thenThrow(new AnalyticsException("down"));

        assertThatThrownBy(() -> service.findDecisionLog(CONTEXT, lookup("authz", "api-1", "evt-1"))).isInstanceOf(
            TechnicalManagementException.class
        );
    }

    @Test
    void reads_a_decision_as_reported() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenReturn(
            new LogResponse<>(
                1L,
                List.of(
                    DecisionLog.builder()
                        .eventId("rt-1")
                        .decisionPointType("routing")
                        .verdict("gpt-4o")
                        .reasons(List.of("RULE"))
                        .matchedRules(
                            List.of(
                                DecisionLog.MatchedRule.builder()
                                    .id("rule-urgent")
                                    .name("Urgent")
                                    .effect("MATCHED")
                                    .annotations(Map.of("position", "2"))
                                    .build()
                            )
                        )
                        .additionalMetrics(Map.of("json_aihub_routing", "{}"))
                        .build()
                )
            )
        );

        var response = service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder().decisionPointType("routing").apiIds(Set.of("api-1")).build(),
            new PageableImpl(1, 20)
        );

        var decision = response.logs().getFirst();
        assertThat(response.total()).isEqualTo(1);
        assertThat(decision.eventId()).isEqualTo("rt-1");
        assertThat(decision.decisionPointType()).isEqualTo("routing");
        assertThat(decision.verdict()).isEqualTo("gpt-4o");
        assertThat(decision.reasons()).containsExactly("RULE");
        assertThat(decision.matchedRules())
            .extracting(r -> r.id(), r -> r.name(), r -> r.version(), r -> r.effect(), r -> r.annotations())
            .containsExactly(tuple("rule-urgent", "Urgent", null, "MATCHED", Map.of("position", "2")));
        assertThat(decision.additionalMetrics()).containsEntry("json_aihub_routing", "{}");
    }

    @Test
    void reports_a_query_the_repository_refuses_as_the_caller_s_error() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenThrow(
            new IllegalArgumentException("Page 11 of 1000 goes past the 10000 decisions a search serves. Narrow the search instead.")
        );

        assertThatThrownBy(() ->
            service.searchDecisionLogs(
                CONTEXT,
                DecisionLogFilters.builder().decisionPointType("routing").apiIds(Set.of("api-1")).build(),
                new PageableImpl(11, 1_000)
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageStartingWith("Page 11 of 1000");
    }

    @Test
    void reports_a_search_without_a_kind_as_the_caller_s_error_even_without_an_api() throws Exception {
        assertThatThrownBy(() ->
            service.searchDecisionLogs(CONTEXT, DecisionLogFilters.builder().apiIds(Set.of()).build(), new PageableImpl(1, 20))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("decisionPointType must be given");
        verify(metricsRepository, never()).searchDecisionLogs(any(), any());
    }

    @Test
    void reports_a_reference_without_a_type_or_an_id_as_the_caller_s_error() {
        assertThatThrownBy(() ->
            service.searchDecisionLogs(
                CONTEXT,
                DecisionLogFilters.builder()
                    .decisionPointType("authz")
                    .apiIds(Set.of("api-1"))
                    .subjects(Set.of(new DecisionLogFilters.EntityRef(null, null)))
                    .build(),
                new PageableImpl(1, 20)
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("an entity reference needs a type, an id or both");
    }

    @Test
    void keeps_the_order_of_the_subjects_and_resources_given() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenReturn(new LogResponse<>(0L, List.of()));
        var resources = new LinkedHashSet<DecisionLogFilters.EntityRef>();
        resources.add(new DecisionLogFilters.EntityRef("Doc", "d2"));
        resources.add(new DecisionLogFilters.EntityRef("Doc", "d1"));

        service.searchDecisionLogs(
            CONTEXT,
            DecisionLogFilters.builder().decisionPointType("authz").apiIds(Set.of("api-1")).resources(resources).build(),
            new PageableImpl(1, 20)
        );

        var query = ArgumentCaptor.forClass(DecisionLogQuery.class);
        verify(metricsRepository).searchDecisionLogs(any(), query.capture());
        assertThat(query.getValue().getResources()).containsExactly(
            new DecisionLogQuery.EntityRef("Doc", "d2"),
            new DecisionLogQuery.EntityRef("Doc", "d1")
        );
    }

    @Test
    void reports_a_failed_search_as_technical() throws Exception {
        when(metricsRepository.searchDecisionLogs(any(), any())).thenThrow(new AnalyticsException("down"));

        assertThatThrownBy(() ->
            service.searchDecisionLogs(
                CONTEXT,
                DecisionLogFilters.builder().decisionPointType("routing").apiIds(Set.of("api-1")).build(),
                new PageableImpl(1, 20)
            )
        ).isInstanceOf(TechnicalManagementException.class);
    }

    private static DecisionLogLookup lookup(String kind, String apiId, String eventId) {
        return DecisionLogLookup.builder().decisionPointType(kind).apiId(apiId).eventId(eventId).build();
    }
}
