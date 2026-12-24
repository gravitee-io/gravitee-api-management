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
package io.gravitee.repository.mongodb.management.internal.model;

import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
@Getter
@Setter
@NoArgsConstructor
@Document(collection = "#{@environment.getProperty('management.mongodb.prefix')}integrations")
public class IntegrationMongo extends DeprecatedAuditable {

    public enum AgentStatus {
        CONNECTED,
        DISCONNECTED,
    }

    @Id
    private String id;

    private String name;

    private String description;

    private String provider;

    private String environmentId;

    private AgentStatus agentStatus;

    private Set<String> groups;

    private Collection<A2aWellKnownUrl> wellKnownUrls = new HashSet<>();

    private AgentState agentState;

    public record A2aWellKnownUrl(String url) {}

    @Getter
    @Setter
    @NoArgsConstructor
    public static class AgentState {

        private Set<String> capabilities;
        private boolean identityReported;
        private String recordedOrganizationId;
        private String lastOrganizationId;
        // A list, not a map keyed by product id: a document key cannot contain "." nor start with "$".
        private List<ProductPlanSetting> productPlanSettings;
        private List<Broker> brokers;
        private String statusSyncFailure;
        private Date heldSince;
        private Date couldNotSyncSince;
        private List<SelfHostedDeclaration> selfHostedDeclarations;
        private boolean tokenRefused;
        private long revision;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class ProductPlanSetting {

        private String productId;
        private List<String> planTypes;
        private String source;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Broker {

        private String productId;
        private String messagingServiceId;
        private String cloudServiceId;
        private String serviceState;
        private String basicAuth;
        private String managementPort;
        private Date issueSince;
        private String msgVpnName;
        private String basicAuthSource;
        private Date basicAuthReadAt;
        /** Set on the one row that keeps a product with no broker. */
        private Boolean noBroker;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class SelfHostedDeclaration {

        private String messagingServiceId;
        private String declaredBy;
        private Date declaredAt;
        private String acceptance;
        private Date droppedAt;
    }
}
