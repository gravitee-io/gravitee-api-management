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

import java.util.Date;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * @author GraviteeSource Team
 */
@Document(collection = "#{@environment.getProperty('management.mongodb.prefix')}federated_subscription_statuses")
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(of = "id")
public class FederatedSubscriptionStatusMongo {

    @Id
    private String id;

    private String integrationId;
    private String environmentId;
    private String apiId;
    private String organizationId;
    private String commonName;
    private String status;
    private String message;
    private Date statusSince;
    private Date lastReadAt;
    private Date unreadableSince;
    private int consecutiveReadFailures;
    private String notifiedStatus;
    private String closedByProvider;
    private Date liveAccessOnClosedSince;
    private Date releasedAt;
    private String deletionState;
    private String deletionKind;
    private Date deletionListedAt;
    private String deletionLastOutcome;
    private Date updatedAt;
}
