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
package io.gravitee.apim.core.log.crud_service;

import io.gravitee.apim.core.log.model.SearchWindow;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ConnectionLogsCrudService {
    /**
     * Search logs using the filters provided in logsFilters
     */
    SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    );
    /**
     * Search logs using the filters provided in logsFilters but overrider the API Ids with the value in @apiId
     */
    SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        String apiId,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    );
    /**
     * Search logs using the filters provided in logsFilters but overrider the API Ids with the values in @apiIds
     */
    SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        Set<String> apiIds,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    );
    /**
     * The same search, within a {@link SearchWindow}: a page cut at its last row, counted or not. The rows are those
     * the unbounded search serves for the same filters and page.
     *
     * @throws IllegalArgumentException when the page starts at or past the window's last row, or when a bounded window
     *     is combined with a body text filter (its pages are read from the body index, not cut there)
     */
    SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        Set<String> apiIds,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        SearchWindow window,
        List<DefinitionVersion> definitionVersions
    );

    SearchLogsResponse<BaseConnectionLog> searchApplicationConnectionLogs(
        ExecutionContext executionContext,
        String applicationId,
        SearchLogsFilters logsFilters,
        Pageable pageable
    );
    Optional<ConnectionLogDetail> searchApiConnectionLog(ExecutionContext executionContext, String apiId, String requestId);

    /**
     * Returns distinct error keys found in connection logs for the given API
     */
    List<String> searchApiConnectionLogErrorKeys(ExecutionContext executionContext, String apiId, Long from, Long to);

    /**
     * Returns distinct error keys found in connection logs for the given APIs of the environment
     */
    List<String> searchEnvironmentConnectionLogErrorKeys(ExecutionContext executionContext, Collection<String> apiIds, Long from, Long to);
}
