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
package io.gravitee.repository.log.v4.api;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.authz.AuthzDecisionLog;
import io.gravitee.repository.log.v4.model.authz.AuthzDecisionLogQuery;
import io.gravitee.repository.log.v4.model.connection.Metrics;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetrics;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricsQuery;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLogQuery;
import io.gravitee.repository.log.v4.model.message.MessageMetrics;
import io.gravitee.repository.log.v4.model.message.MessageMetricsQuery;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * @author Benoit BORDIGONI (benoit.bordigoni at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface MetricsRepository {
    LogResponse<MessageMetrics> searchMessageMetrics(QueryContext queryContext, MessageMetricsQuery metricsQuery) throws AnalyticsException;

    /**
     * @throws IllegalArgumentException when the query's page starts at or past its {@link MetricsQuery#getMaxRows()
     *     maxRows}, when a query with {@code maxRows} reads v2 documents, or when a query without {@code countTotal}
     *     reads both v2 and v4 documents.
     */
    LogResponse<Metrics> searchMetrics(QueryContext queryContext, MetricsQuery query, List<DefinitionVersion> definitionVersions)
        throws AnalyticsException;

    /**
     * The deepest row a from/size search can reach: a page ending past it is refused by the store. A store without
     * such a limit keeps this default.
     */
    default int maxResultWindow() {
        return Integer.MAX_VALUE;
    }

    List<String> searchConnectionLogErrorKeys(QueryContext queryContext, Collection<String> apiIds, Long from, Long to)
        throws AnalyticsException;

    Optional<NativeApiMetrics> findNativeApiMetrics(QueryContext queryContext, String apiId, String requestId, Long from, Long to)
        throws AnalyticsException;

    LogResponse<NativeApiMetrics> searchNativeApiMetrics(QueryContext queryContext, NativeApiMetricsQuery query) throws AnalyticsException;

    LogResponse<AuthzDecisionLog> searchAuthzDecisionLogs(QueryContext queryContext, AuthzDecisionLogQuery query) throws AnalyticsException;

    /**
     * Reads one decision by its event id, scoped to an api. A batch stamps every decision with the
     * same request id, so the event id is the only key that identifies a single one.
     */
    Optional<AuthzDecisionLog> findAuthzDecisionLog(QueryContext queryContext, String apiId, String eventId) throws AnalyticsException;

    LogResponse<GuardrailDecisionLog> searchGuardrailDecisionLogs(QueryContext queryContext, GuardrailDecisionLogQuery query)
        throws AnalyticsException;

    /**
     * Decisions of any kind, read as the gateway reported them: a new kind of decision needs no change here, its
     * {@link DecisionLogQuery#getDecisionPointType() type} is a value of the query.
     *
     * <p>The total counts at most the decisions a search can page through ({@code max_result_window}), so a paginator never
     * offers a page that cannot be served; a page past them is refused.
     *
     * @throws IllegalArgumentException when the query is refused (see {@link DecisionLogQuery#validate()}) or its page
     *     reaches past the decisions a search serves: the caller's error, not a failed search.
     * @throws AnalyticsException when the search itself fails.
     */
    LogResponse<DecisionLog> searchDecisionLogs(QueryContext queryContext, DecisionLogQuery query) throws AnalyticsException;

    /** One decision of a kind on an api, by the id of its event, whatever its phase; empty when there is none. */
    Optional<DecisionLog> findDecisionLog(QueryContext queryContext, DecisionLogLookup lookup) throws AnalyticsException;
}
