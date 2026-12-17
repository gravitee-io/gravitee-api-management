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
package io.gravitee.apim.core.subscription.service_provider;

import io.gravitee.apim.core.subscription.model.SubscriptionEntity;

/**
 * Watches what a federated subscription may have left in the provider: the access of a subscription rejected after its
 * subscribe command was sent, or closed in Gravitee only.
 */
public interface FederatedSubscribeLeftoverWatch {
    /** The subscription is rejected and carries the time its subscribe command was sent. */
    void watchRejectedAfterSubscribe(SubscriptionEntity rejected);

    /** The subscription is closed in Gravitee only: the access it created in the provider may remain. */
    default void watchClosedInGraviteeOnly(SubscriptionEntity closed) {}

    /** The subscription is deleted after the caller acknowledged that its access may remain: it is no longer watched. */
    default void endWatch(SubscriptionEntity leftover) {}
}
