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
package io.gravitee.repository.management.model;

import java.util.Date;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * What the provider last reported about the access of one federated subscription, one per subscription.
 *
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
public class FederatedSubscriptionStatus {

    /** The subscription id, also the id of the state. */
    private String id;
    private String integrationId;
    private String environmentId;
    private String apiId;
    /** The provider organization the integration recorded when the access was read. */
    private String organizationId;
    /** The common name of a federated mTLS subscription, lower case; null for other subscriptions. */
    private String commonName;
    /** The access status as last read; null until a read succeeded. */
    private String status;
    /** The provider's message for the status, null when it gave none. */
    private String message;
    /** When the stored status was first read. */
    private Date statusSince;
    /** When the provider was last read successfully for this access. */
    private Date lastReadAt;
    /** When the reads started failing, null after a successful read. */
    private Date unreadableSince;
    /** Failed reads in a row. */
    private int consecutiveReadFailures;
    /** The status the API owners were last notified of, null when none. */
    private String notifiedStatus;
    /** REJECTED or REVOKED when the provider's status closed the subscription, null otherwise. */
    private String closedByProvider;
    /** When the access was first read live or approved while its subscription was closed by the provider, null otherwise. */
    private Date liveAccessOnClosedSince;
    /** When an API owner released the access of a subscription closed by the provider, null until then. */
    private Date releasedAt;
    /** Where the deletion asked stands: PENDING, LISTED or DONE; null when none is asked. */
    private String deletionState;
    /** What the deletion asked removes: ACCESS_REQUEST or REGISTRATION; null when none is asked. */
    private String deletionKind;
    /** When the deletion was last listed to the agent. */
    private Date deletionListedAt;
    /** The agent's last outcome for the deletion: DELETED, SKIPPED or FAILED. */
    private String deletionLastOutcome;
    private Date updatedAt;
}
