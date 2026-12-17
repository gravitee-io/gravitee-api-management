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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import java.time.Duration;

/** The configurable bounds of the provider access of federated subscriptions. */
public interface FederatedAccessProperties {
    Duration DEFAULT_APPROVAL_WAIT_BOUND = Duration.ofMinutes(15);
    Duration DEFAULT_CLOSE_REQUEST_WINDOW = Duration.ofMinutes(5);
    Duration DEFAULT_HELD_APPROVAL_NOTICE = Duration.ofHours(24);
    Duration DEFAULT_FAILED_APPROVAL_MARGIN = Duration.ofMinutes(10);
    /** Longer than the reply timeout of a subscribe command: after it, no subscribe sent before creates anything more. */
    Duration SUBSCRIBE_REPLY_BOUND = Duration.ofMinutes(5);

    /** How long an access may stay approved in the provider without going live before it is shown overdue. */
    Duration approvalWaitBound();

    /** How long after a close request a report showing the access still present changes nothing. */
    Duration closeRequestWindow();

    /** How long a federated mTLS approval may stay held before the API and application owners are told. */
    Duration heldApprovalNotice();

    /**
     * How long after {@link #SUBSCRIBE_REPLY_BOUND} a subscription rejected after a failed approval stays watched at least, so
     * that what its subscribe left is found.
     */
    Duration failedApprovalMargin();
}
