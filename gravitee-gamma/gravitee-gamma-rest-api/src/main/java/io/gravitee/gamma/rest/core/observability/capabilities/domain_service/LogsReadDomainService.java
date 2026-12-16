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
package io.gravitee.gamma.rest.core.observability.capabilities.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.gamma.rest.core.observability.analytics.model.DataKind;
import io.gravitee.gamma.rest.core.observability.analytics.port.service_provider.ObservabilityAnalyticsDataPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Whether the caller reads logs in an environment: the requests of at least one of its APIs, through {@code API_LOG[READ]}
 * or as an organization admin. The one rule behind the {@code logsRead} capability and the logs export gate, so the two
 * never disagree.
 *
 * <p>An export page reads its readable APIs here once: they open the gate, then scope the page. Two copies of the same
 * rule remain, to be consolidated by OBS-271: the {@code PER_REQUEST} branch of {@code TrafficReadPermissionPortAdapter},
 * and the readable APIs a search page is scoped by ({@code ObservabilityLogsDataPort.loadAccessibleApis}).
 *
 * @author GraviteeSource Team
 */
@DomainService
@RequiredArgsConstructor
public class LogsReadDomainService {

    private final ObservabilityAnalyticsDataPort analyticsDataPort;

    public boolean readsLogs(String organizationId, String environmentId) {
        return !readableApis(organizationId, environmentId).isEmpty();
    }

    /** The APIs whose requests the caller reads in the environment: none when it reads no logs there. */
    public List<AccessibleApi> readableApis(String organizationId, String environmentId) {
        return analyticsDataPort.loadAccessibleApis(organizationId, environmentId, DataKind.PER_REQUEST);
    }
}
