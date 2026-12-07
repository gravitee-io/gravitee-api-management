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
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetail;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogRequestIds;
import io.gravitee.repository.log.v4.model.message.AggregatedMessageLog;
import io.gravitee.repository.log.v4.model.message.MessageLogQuery;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public interface LogRepository {
    /** How many logs the default {@link #searchConnectionLogRequestIds} reads: Elasticsearch's default result window. */
    int DEFAULT_REQUEST_IDS_LIMIT = 10_000;

    Optional<ConnectionLogDetail> searchConnectionLogDetail(QueryContext queryContext, ConnectionLogDetailQuery query)
        throws AnalyticsException;

    LogResponse<ConnectionLogDetail> searchConnectionLogDetails(QueryContext queryContext, ConnectionLogDetailQuery query)
        throws AnalyticsException;

    /**
     * The request ids of the newest connection logs the filter selects, as many as one terms filter of a later
     * search accepts.
     *
     * <p>This default reads one page of {@value #DEFAULT_REQUEST_IDS_LIMIT} logs through
     * {@link #searchConnectionLogDetails}, v2 and v4 alike whatever {@code definitionVersions} names. A store that
     * knows its own limits overrides it.
     *
     * @param definitionVersions the API definitions whose logs are read, as the later search reads them
     */
    default ConnectionLogRequestIds searchConnectionLogRequestIds(
        QueryContext queryContext,
        ConnectionLogDetailQuery.Filter filter,
        List<DefinitionVersion> definitionVersions
    ) throws AnalyticsException {
        var page = searchConnectionLogDetails(
            queryContext,
            ConnectionLogDetailQuery.builder()
                .filter(filter)
                .page(1)
                .size(DEFAULT_REQUEST_IDS_LIMIT)
                .projectionFields(List.of("_id", "request-id"))
                .build()
        );
        var requestIds = page.data().stream().map(ConnectionLogDetail::getRequestId).filter(Objects::nonNull).distinct().toList();
        return new ConnectionLogRequestIds(requestIds, page.total() <= page.data().size());
    }

    LogResponse<AggregatedMessageLog> searchAggregatedMessageLog(QueryContext queryContext, MessageLogQuery query)
        throws AnalyticsException;
}
