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
package io.gravitee.repository.noop.log.v4;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.MetricsRepository;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public class NoOpMetricsRepository implements MetricsRepository {

    @Override
    public LogResponse<MessageMetrics> searchMessageMetrics(QueryContext queryContext, MessageMetricsQuery metricsQuery) {
        return new LogResponse<>(0L, new ArrayList<>());
    }

    @Override
    public LogResponse<Metrics> searchMetrics(QueryContext queryContext, MetricsQuery query, List<DefinitionVersion> definitionVersions) {
        return new LogResponse<>(0L, new ArrayList<>());
    }

    @Override
    public List<String> searchConnectionLogErrorKeys(QueryContext queryContext, Collection<String> apiIds, Long from, Long to) {
        return new ArrayList<>();
    }

    @Override
    public Optional<NativeApiMetrics> findNativeApiMetrics(QueryContext queryContext, String apiId, String requestId, Long from, Long to) {
        return Optional.empty();
    }

    @Override
    public LogResponse<NativeApiMetrics> searchNativeApiMetrics(QueryContext queryContext, NativeApiMetricsQuery query) {
        return new LogResponse<>(0L, new ArrayList<>());
    }

    @Override
    public LogResponse<AuthzDecisionLog> searchAuthzDecisionLogs(QueryContext queryContext, AuthzDecisionLogQuery query) {
        return new LogResponse<>(0, List.of());
    }

    @Override
    public Optional<AuthzDecisionLog> findAuthzDecisionLog(QueryContext queryContext, String apiId, String eventId) {
        return Optional.empty();
    }

    @Override
    public LogResponse<GuardrailDecisionLog> searchGuardrailDecisionLogs(QueryContext queryContext, GuardrailDecisionLogQuery query) {
        return new LogResponse<>(0, List.of());
    }

    @Override
    public LogResponse<DecisionLog> searchDecisionLogs(QueryContext queryContext, DecisionLogQuery query) {
        query.validate();
        return new LogResponse<>(0, List.of());
    }

    @Override
    public Optional<DecisionLog> findDecisionLog(QueryContext queryContext, DecisionLogLookup lookup) {
        return Optional.empty();
    }
}
