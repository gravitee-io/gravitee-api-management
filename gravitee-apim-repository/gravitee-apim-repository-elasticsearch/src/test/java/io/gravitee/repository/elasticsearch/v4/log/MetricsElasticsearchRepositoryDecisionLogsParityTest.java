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
package io.gravitee.repository.elasticsearch.v4.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.gravitee.definition.model.v4.guardrail.GuardrailDecisionReasonLine;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.elasticsearch.TimeProvider;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.authz.AuthzDecisionLog;
import io.gravitee.repository.log.v4.model.authz.AuthzDecisionLogQuery;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.EntityRef;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLogQuery;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The decision search answers every search the authz and the Guardrail searches answer, with the same decisions in the same
 * order and the same total, on the same Elasticsearch data. Each case is one filter of theirs and its generic writing.
 *
 * <p>Authz conventions stay with authz and are written here as its caller would: a policy name also matches its rules
 * reported as {@code name#index}; a reference such as {@code docs::User::alice} is every reading of it as a type and an
 * id, plus the whole reference as an id of any type; and typed readings stop at authz's own budget.
 */
public class MetricsElasticsearchRepositoryDecisionLogsParityTest extends AbstractElasticsearchRepositoryTest {

    private static final String AUTHZ_API_ID = "authz-api-001";
    private static final String ENTITY_REFS_API_ID = "authz-api-entity-refs";
    private static final String SCOPING_API_ID = "authz-api-scoping";
    private static final String UIQA_API_ID = "authz-api-uiqa";
    private static final String GUARDRAIL_API_ID = "guardrail-api-001";
    private static final String LEGACY_GUARDRAIL_API_ID = "guardrail-api-legacy";
    private static final int AUTHZ_TYPED_BUDGET = 128;
    private static final String RESOLVED = "RESOLVED";
    private static final long FROM_MILLIS = TimeProvider.now().minusSeconds(600).toEpochMilli();
    private static final long TO_MILLIS = TimeProvider.now().plusSeconds(600).toEpochMilli();

    private final QueryContext queryContext = new QueryContext("org#1", "env#1");

    @Autowired
    private MetricsElasticsearchRepository metricsV4Repository;

    static Stream<Arguments> authz_searches() {
        return Stream.of(
            authz("every decision", AUTHZ_API_ID, q -> q, q -> q),
            authz("first page of a tie", AUTHZ_API_ID, q -> q.page(1).size(2), q -> q.page(1).size(2)),
            authz("second page of a tie", AUTHZ_API_ID, q -> q.page(2).size(2), q -> q.page(2).size(2)),
            authz("decision", AUTHZ_API_ID, q -> q.decisions(Set.of("PERMIT")), q -> q.verdicts(Set.of("PERMIT"))),
            authz("action", AUTHZ_API_ID, q -> q.actions(Set.of("read")), q -> q.actions(Set.of("read"))),
            authz("caller", AUTHZ_API_ID, q -> q.callers(Set.of("authzen")), q -> q.callers(Set.of("authzen"))),
            authz("status", AUTHZ_API_ID, q -> q.statuses(Set.of("error")), q -> q.statuses(Set.of("error"))),
            authz("pdp", AUTHZ_API_ID, q -> q.targetPdpIds(Set.of("pdp-b")), q -> q.decisionPointIds(Set.of("pdp-b"))),
            authz("policy generation", AUTHZ_API_ID, q -> q.policyGenerations(Set.of("8")), q -> q.decisionPointVersions(Set.of("8"))),
            authz(
                "indeterminate cause",
                AUTHZ_API_ID,
                q -> q.indeterminateCauses(Set.of("NOT_APPLICABLE")),
                q -> q.indeterminateCauses(Set.of("NOT_APPLICABLE"))
            ),
            authz("request", AUTHZ_API_ID, q -> q.requestIds(Set.of("req-004")), q -> q.requestIds(Set.of("req-004"))),
            authz("reason fragment", AUTHZ_API_ID, q -> q.reasonContains("applicable"), q -> q.reasonContains("applicable")),
            authz("reason fragment with wildcards", AUTHZ_API_ID, q -> q.reasonContains("a*"), q -> q.reasonContains("a*")),
            authz("policy name", AUTHZ_API_ID, q -> q.matchedPolicyNames(Set.of("deny-writers")), q -> policyNames(q, "deny-writers")),
            authz(
                "policy name shared by rules",
                UIQA_API_ID,
                q -> q.matchedPolicyNames(Set.of("QA default")),
                q -> policyNames(q, "QA default")
            ),
            authz(
                "one rule of a policy",
                UIQA_API_ID,
                q -> q.matchedPolicyNames(Set.of("QA default#0", "QA")),
                q -> policyNames(q, "QA default#0", "QA")
            ),
            authz("partial policy name", UIQA_API_ID, q -> q.matchedPolicyNames(Set.of("QA def")), q -> policyNames(q, "QA def")),
            authz(
                "error type",
                UIQA_API_ID,
                q -> q.errorTypes(Set.of("evaluation_timeout", "pdp_unavailable")),
                q -> q.errorTypes(Set.of("evaluation_timeout", "pdp_unavailable"))
            ),
            authz("bare subject id", ENTITY_REFS_API_ID, q -> q.subjectIds(Set.of("alice")), q -> q.subjects(refs(id("alice")))),
            authz(
                "typed subject",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::alice")),
                q -> q.subjects(refs(id("User::alice"), ref("User", "alice")))
            ),
            authz(
                "quoted subject with separators",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::\"a::b\"")),
                q -> q.subjects(refs(id("User::\"a::b\""), ref("User", "a::b")))
            ),
            authz(
                "subject with a namespaced type",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("docs::User::alice")),
                q -> q.subjects(refs(id("docs::User::alice"), ref("docs", "User::alice"), ref("docs::User", "alice")))
            ),
            authz(
                "any subject of a type",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::*")),
                q -> q.subjects(refs(id("User::*"), anyIdOf("User")))
            ),
            authz(
                "several subjects",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("alice", "User::\"a::b\"")),
                q -> q.subjects(refs(id("alice"), id("User::\"a::b\""), ref("User", "a::b")))
            ),
            authz(
                "subject split more than once",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::a::b")),
                q -> q.subjects(refs(id("User::a::b"), ref("User", "a::b"), ref("User::a", "b")))
            ),
            authz(
                "quoted subject with an escaped quote",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::\"say \\\"hi\\\"\"")),
                q -> q.subjects(refs(id("User::\"say \\\"hi\\\"\""), ref("User", "say \"hi\"")))
            ),
            authz(
                "quoted subject with an escaped backslash",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::\"C:\\\\temp\"")),
                q -> q.subjects(refs(id("User::\"C:\\\\temp\""), ref("User", "C:\\temp")))
            ),
            authz(
                "subject whose id is a star",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("User::\"*\"")),
                q -> q.subjects(refs(id("User::\"*\""), ref("User", "*")))
            ),
            authz(
                "subject id that reads as a reference",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("x::y")),
                q -> q.subjects(refs(id("x::y"), ref("x", "y")))
            ),
            authz(
                "subjects of several types",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(Set.of("Agent::alice", "User::\"a::b\"")),
                q -> q.subjects(refs(id("Agent::alice"), id("User::\"a::b\""), ref("Agent", "alice"), ref("User", "a::b")))
            ),
            authz(
                "more typed readings than authz matches on",
                ENTITY_REFS_API_ID,
                q -> q.subjectIds(beyondTheAuthzBudget()),
                q -> q.subjects(withinTheAuthzBudget(beyondTheAuthzBudget()))
            ),
            authz(
                "resource id that reads as a reference",
                ENTITY_REFS_API_ID,
                q -> q.resourceIds(Set.of("r::s")),
                q -> q.resources(refs(id("r::s"), ref("r", "s")))
            ),
            authz("bare resource id", ENTITY_REFS_API_ID, q -> q.resourceIds(Set.of("d1")), q -> q.resources(refs(id("d1")))),
            authz(
                "quoted resource with a namespaced type",
                ENTITY_REFS_API_ID,
                q -> q.resourceIds(Set.of("docs::Doc::\"d1\"")),
                q -> q.resources(refs(id("docs::Doc::\"d1\""), ref("docs::Doc", "d1")))
            ),
            authz("only resolved decisions of the environment", SCOPING_API_ID, q -> q, q -> q)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("authz_searches")
    void should_answer_an_authz_search_as_the_authz_search_does(
        String name,
        String apiId,
        UnaryOperator<AuthzDecisionLogQuery.AuthzDecisionLogQueryBuilder> authz,
        UnaryOperator<DecisionLogQuery.DecisionLogQueryBuilder> generic
    ) throws AnalyticsException {
        var expected = metricsV4Repository.searchAuthzDecisionLogs(
            queryContext,
            authz.apply(AuthzDecisionLogQuery.builder().apiIds(Set.of(apiId)).from(FROM_MILLIS).to(TO_MILLIS)).build()
        );
        var actual = metricsV4Repository.searchDecisionLogs(queryContext, generic.apply(resolved("authz", apiId)).build());

        assertSameDecisions(actual, expected, AuthzDecisionLog::eventId);
    }

    static Stream<Arguments> guardrail_searches() {
        return Stream.of(
            guardrail("every decision", GUARDRAIL_API_ID, q -> q, q -> q),
            guardrail("first page of a tie", GUARDRAIL_API_ID, q -> q.page(1).size(1), q -> q.page(1).size(1)),
            guardrail("second page of a tie", GUARDRAIL_API_ID, q -> q.page(2).size(1), q -> q.page(2).size(1)),
            guardrail(
                "guardrail",
                GUARDRAIL_API_ID,
                q -> q.guardrailIds(Set.of("guardrail-b")),
                q -> q.decisionPointIds(Set.of("guardrail-b"))
            ),
            guardrail(
                "outcome",
                GUARDRAIL_API_ID,
                q -> q.outcomes(Set.of("DENY", "TRANSFORM")),
                q -> q.outcomes(Set.of("DENY", "TRANSFORM"))
            ),
            guardrail("start of a request id in any case", GUARDRAIL_API_ID, q -> q.text("REQ-G-3"), q -> q.text("REQ-G-3")),
            guardrail("fragment inside a request id", GUARDRAIL_API_ID, q -> q.text("g-3"), q -> q.text("g-3")),
            guardrail("guardrail policy in any case", GUARDRAIL_API_ID, q -> q.text("BLOCK CREDENTIALS"), q -> q.text("BLOCK CREDENTIALS")),
            guardrail("rule name", GUARDRAIL_API_ID, q -> q.text("phone"), q -> q.text("phone")),
            guardrail(
                "apis the text names",
                GUARDRAIL_API_ID,
                q -> q.text("Support assistant").textApiIds(Set.of(GUARDRAIL_API_ID)),
                q -> q.text("Support assistant").textApiIds(Set.of(GUARDRAIL_API_ID))
            ),
            guardrail(
                "api the text names outside the search",
                GUARDRAIL_API_ID,
                q -> q.text("nothing-holds-this").textApiIds(Set.of(AUTHZ_API_ID)),
                q -> q.text("nothing-holds-this").textApiIds(Set.of(AUTHZ_API_ID))
            ),
            guardrail("text nothing holds", GUARDRAIL_API_ID, q -> q.text("nothing-holds-this"), q -> q.text("nothing-holds-this")),
            guardrail("api with authz decisions too", AUTHZ_API_ID, q -> q, q -> q),
            guardrail("decisions of a gateway naming its policies the legacy way", LEGACY_GUARDRAIL_API_ID, q -> q, q -> q),
            guardrail("text with wildcards", GUARDRAIL_API_ID, q -> q.text("*"), q -> q.text("*")),
            guardrail(
                "window closed on both sides",
                GUARDRAIL_API_ID,
                q -> q.from(TimeProvider.now().minusSeconds(150).toEpochMilli()).to(TimeProvider.now().minusSeconds(30).toEpochMilli()),
                q -> q.from(TimeProvider.now().minusSeconds(150).toEpochMilli()).to(TimeProvider.now().minusSeconds(30).toEpochMilli())
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardrail_searches")
    void should_answer_a_guardrail_search_as_the_guardrail_search_does(
        String name,
        String apiId,
        UnaryOperator<GuardrailDecisionLogQuery.GuardrailDecisionLogQueryBuilder> guardrail,
        UnaryOperator<DecisionLogQuery.DecisionLogQueryBuilder> generic
    ) throws AnalyticsException {
        var expected = metricsV4Repository.searchGuardrailDecisionLogs(
            queryContext,
            guardrail.apply(GuardrailDecisionLogQuery.builder().apiIds(Set.of(apiId)).from(FROM_MILLIS).to(TO_MILLIS)).build()
        );
        var actual = metricsV4Repository.searchDecisionLogs(queryContext, generic.apply(resolved("guardrail", apiId)).build());

        assertSameDecisions(actual, expected, GuardrailDecisionLog::eventId);
    }

    static Stream<Arguments> guardrail_apis() {
        return Stream.of(arguments(GUARDRAIL_API_ID), arguments(LEGACY_GUARDRAIL_API_ID));
    }

    /** Every finding and every step the Guardrail search reads, rebuilt from what the decision search reads. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("guardrail_apis")
    void should_read_what_the_guardrail_search_reads(String apiId) throws AnalyticsException {
        var expected = metricsV4Repository.searchGuardrailDecisionLogs(
            queryContext,
            GuardrailDecisionLogQuery.builder().apiIds(Set.of(apiId)).from(FROM_MILLIS).to(TO_MILLIS).build()
        );
        var actual = metricsV4Repository.searchDecisionLogs(queryContext, resolved("guardrail", apiId).build());

        assertThat(expected.data()).isNotEmpty();
        assertThat(actual.data()).map(this::asGuardrail).containsExactlyElementsOf(expected.data());
    }

    @Test
    void should_find_the_decision_the_authz_find_finds_with_what_it_reads() throws AnalyticsException {
        var expected = metricsV4Repository.findAuthzDecisionLog(queryContext, AUTHZ_API_ID, "evt-005").orElseThrow();

        var decision = metricsV4Repository.findDecisionLog(queryContext, resolvedLookup(AUTHZ_API_ID, "evt-005")).orElseThrow();

        assertThat(decision.eventId()).isEqualTo(expected.eventId());
        assertThat(decision.timestamp()).isEqualTo(expected.timestamp());
        assertThat(decision.organizationId()).isEqualTo(expected.organizationId());
        assertThat(decision.environmentId()).isEqualTo(expected.environmentId());
        assertThat(decision.gatewayId()).isEqualTo(expected.gatewayId());
        assertThat(decision.requestId()).isEqualTo(expected.requestId());
        assertThat(decision.status()).isEqualTo(expected.status());
        assertThat(decision.caller()).isEqualTo(expected.caller());
        assertThat(decision.decisionPointId()).isEqualTo(expected.targetPdpId());
        assertThat(decision.decisionPointVersion()).isEqualTo(expected.policyGeneration());
        assertThat(decision.verdict()).isEqualTo(expected.decision());
        assertThat(decision.outcome()).isEqualTo(expected.outcome());
        assertThat(decision.enforced()).isEqualTo(expected.enforced());
        assertThat(decision.subjectType()).isEqualTo(expected.subjectType());
        assertThat(decision.subjectId()).isEqualTo(expected.subjectId());
        assertThat(decision.action()).isEqualTo(expected.action());
        assertThat(decision.resourceType()).isEqualTo(expected.resourceType());
        assertThat(decision.resourceId()).isEqualTo(expected.resourceId());
        assertThat(decision.batchId()).isEqualTo(expected.batchId());
        assertThat(decision.durationNanos()).isEqualTo(expected.durationNanos());
        assertThat(decision.reasons()).isEqualTo(expected.reasons());
        assertThat(decision.matchedRules())
            .extracting(
                DecisionLog.MatchedRule::id,
                DecisionLog.MatchedRule::name,
                DecisionLog.MatchedRule::version,
                DecisionLog.MatchedRule::effect
            )
            .containsExactlyElementsOf(
                expected
                    .matchedRules()
                    .stream()
                    .map(r -> tuple(r.id(), r.name(), r.version(), r.effect()))
                    .toList()
            );
        assertThat(decision.additionalMetrics()).containsEntry("int_authz_batch-index", expected.batchIndex());
        assertThat(decision.additionalMetrics()).containsEntry("int_authz_batch-size", expected.batchSize());
    }

    static Stream<Arguments> authz_lookups() {
        return Stream.of(
            arguments("authz-envA"),
            arguments("authz-envB"),
            arguments("authz-orgB"),
            arguments("guardrail-envA"),
            arguments("authz-requested"),
            arguments("no-such-event")
        );
    }

    /** The authz find reads resolved decisions only: a caller switching asks the lookup for that phase. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("authz_lookups")
    void should_find_or_not_find_by_event_as_the_authz_find_does(String eventId) throws AnalyticsException {
        var expected = metricsV4Repository.findAuthzDecisionLog(queryContext, SCOPING_API_ID, eventId).map(AuthzDecisionLog::eventId);

        var actual = metricsV4Repository.findDecisionLog(queryContext, resolvedLookup(SCOPING_API_ID, eventId)).map(DecisionLog::eventId);

        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void should_find_a_decision_that_is_not_resolved_yet() throws AnalyticsException {
        assertThat(metricsV4Repository.findDecisionLog(queryContext, lookup(SCOPING_API_ID, "authz-requested")))
            .get()
            .extracting(DecisionLog::phase)
            .isNotEqualTo(RESOLVED);
    }

    /** A policy name as the authz search reads it: the name itself, or one of its rules reported as {@code name#index}. */
    private static DecisionLogQuery.DecisionLogQueryBuilder policyNames(DecisionLogQuery.DecisionLogQueryBuilder query, String... names) {
        return query
            .matchedRuleNames(Set.of(names))
            .matchedRuleNamePrefixes(
                Arrays.stream(names)
                    .map(name -> name + "#")
                    .collect(Collectors.toSet())
            );
    }

    /** More references than authz has typed readings for, the one it would match on last. */
    private static Set<String> beyondTheAuthzBudget() {
        var references = new LinkedHashSet<String>();
        IntStream.range(0, AUTHZ_TYPED_BUDGET).forEach(i -> references.add("User::u-" + i));
        references.add("User::alice");
        return references;
    }

    /**
     * The references as authz would write them on the decision search: every one as an id of any type, and typed readings
     * until its budget runs out. Authz stops reading there; the decision search would refuse a query past its own limit.
     */
    private static Set<EntityRef> withinTheAuthzBudget(Set<String> references) {
        var refs = new LinkedHashSet<EntityRef>();
        references.forEach(reference -> refs.add(id(reference)));
        references
            .stream()
            .limit(AUTHZ_TYPED_BUDGET)
            .forEach(reference -> refs.add(ref("User", reference.substring("User::".length()))));
        return refs;
    }

    private static DecisionLogLookup lookup(String apiId, String eventId) {
        return DecisionLogLookup.builder().decisionPointType("authz").apiId(apiId).eventId(eventId).build();
    }

    private static DecisionLogLookup resolvedLookup(String apiId, String eventId) {
        return DecisionLogLookup.builder().decisionPointType("authz").apiId(apiId).eventId(eventId).phase(RESOLVED).build();
    }

    /**
     * A guardrail decision as a caller of the decision search reads it: findings are the matched rules, named by their
     * {@code evaluator} annotation, or the {@code guardrail} one older gateways write; steps are the reason lines.
     */
    private GuardrailDecisionLog asGuardrail(DecisionLog decision) {
        var findings = decision
            .matchedRules()
            .stream()
            .map(rule -> {
                var policy = rule.annotations().getOrDefault("evaluator", rule.annotations().get("guardrail"));
                return new GuardrailDecisionLog.Finding(policy, rule.name(), rule.annotations().get("location"), rule.effect());
            })
            .toList();
        var known = findings.stream().map(GuardrailDecisionLog.Finding::guardrailPolicy).filter(Objects::nonNull).distinct().toList();
        var steps = decision
            .reasons()
            .stream()
            .map(line -> GuardrailDecisionReasonLine.parse(line, known))
            .map(line -> new GuardrailDecisionLog.Step(line.guardrailPolicy(), line.verdict(), line.reason()))
            .toList();
        return GuardrailDecisionLog.builder()
            .eventId(decision.eventId())
            .timestamp(decision.timestamp())
            .apiId(decision.apiId())
            .requestId(decision.requestId())
            .guardrailId(decision.decisionPointId())
            .revision(decision.decisionPointVersion())
            .checkpoint(decision.checkpoint())
            .outcome(decision.outcome())
            .enforced(decision.enforced())
            .transformationType(decision.transformationType())
            .verdict(decision.verdict())
            .steps(steps)
            .findings(findings)
            .durationNanos(decision.durationNanos())
            .build();
    }

    private static Set<EntityRef> refs(EntityRef... refs) {
        return Set.of(refs);
    }

    private static EntityRef ref(String type, String id) {
        return new EntityRef(type, id);
    }

    private static EntityRef id(String id) {
        return new EntityRef(null, id);
    }

    private static EntityRef anyIdOf(String type) {
        return new EntityRef(type, null);
    }

    private static <T> void assertSameDecisions(LogResponse<DecisionLog> actual, LogResponse<T> expected, Function<T, String> eventId) {
        assertThat(actual.total()).isEqualTo(expected.total());
        assertThat(actual.data())
            .extracting(DecisionLog::eventId)
            .containsExactlyElementsOf(expected.data().stream().map(eventId).toList());
    }

    private static DecisionLogQuery.DecisionLogQueryBuilder resolved(String kind, String apiId) {
        return DecisionLogQuery.builder()
            .decisionPointType(kind)
            .apiIds(Set.of(apiId))
            .phases(Set.of(RESOLVED))
            .from(FROM_MILLIS)
            .to(TO_MILLIS);
    }

    private static Arguments authz(
        String name,
        String apiId,
        UnaryOperator<AuthzDecisionLogQuery.AuthzDecisionLogQueryBuilder> authz,
        UnaryOperator<DecisionLogQuery.DecisionLogQueryBuilder> generic
    ) {
        return arguments(name, apiId, authz, generic);
    }

    private static Arguments guardrail(
        String name,
        String apiId,
        UnaryOperator<GuardrailDecisionLogQuery.GuardrailDecisionLogQueryBuilder> guardrail,
        UnaryOperator<DecisionLogQuery.DecisionLogQueryBuilder> generic
    ) {
        return arguments(name, apiId, guardrail, generic);
    }
}
