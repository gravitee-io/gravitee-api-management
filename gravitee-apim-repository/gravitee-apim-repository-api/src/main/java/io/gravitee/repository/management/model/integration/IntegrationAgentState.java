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
package io.gravitee.repository.management.model.integration;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@Data
public class IntegrationAgentState {

    private Set<String> capabilities;

    private boolean identityReported;

    private String recordedOrganizationId;

    private String lastOrganizationId;

    private Map<String, ProductPlanSetting> productPlanSettings;
    private Map<String, List<Broker>> brokers;
    private String statusSyncFailure;
    private Date heldSince;
    private Date couldNotSyncSince;
    private List<SelfHostedDeclaration> selfHostedDeclarations;
    private boolean tokenRefused;

    /**
     * Incremented by every write of the state, see {@code IntegrationRepository#updateAgentState}.
     */
    private long revision;

    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(toBuilder = true)
    @Data
    public static class ProductPlanSetting {

        private List<String> planTypes;

        private String source;
    }

    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(toBuilder = true)
    @Data
    public static class Broker {

        private String messagingServiceId;
        private String cloudServiceId;
        private String serviceState;
        private String basicAuth;
        private String managementPort;
        private Date issueSince;
        private String msgVpnName;
        private String basicAuthSource;
        private Date basicAuthReadAt;
    }

    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(toBuilder = true)
    @Data
    public static class SelfHostedDeclaration {

        private String messagingServiceId;
        private String declaredBy;
        private Date declaredAt;
        private String acceptance;
        private Date droppedAt;
    }
}
