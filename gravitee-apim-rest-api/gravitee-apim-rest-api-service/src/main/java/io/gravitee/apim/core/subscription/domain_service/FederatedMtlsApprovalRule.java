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
package io.gravitee.apim.core.subscription.domain_service;

import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.util.Optional;

/**
 * A rule of the gate before the subscribe command of a federated mTLS approval. A rule that holds the approval leaves the
 * subscription pending with its reason, and nothing is sent to the provider.
 */
public interface FederatedMtlsApprovalRule {
    /** Why the approval is held, empty when this rule lets it through. */
    Optional<String> holdReason(SubscriptionEntity subscription, Plan plan);
}
