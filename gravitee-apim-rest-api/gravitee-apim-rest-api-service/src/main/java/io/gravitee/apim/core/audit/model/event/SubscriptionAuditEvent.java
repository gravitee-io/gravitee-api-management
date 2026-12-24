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
package io.gravitee.apim.core.audit.model.event;

public enum SubscriptionAuditEvent implements AuditEvent {
    SUBSCRIPTION_CREATED,
    SUBSCRIPTION_UPDATED,
    SUBSCRIPTION_DELETED,
    SUBSCRIPTION_CLOSED,
    SUBSCRIPTION_CLOSE_REFUSED,
    SUBSCRIPTION_CLOSED_BY_PROVIDER,
    SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED,
    SUBSCRIPTION_ACCESS_RELEASED,
    SUBSCRIPTION_ACCESS_DELETED,
    SUBSCRIPTION_ACCESS_RECREATED,
    SUBSCRIPTION_CLOSED_IN_GRAVITEE_ONLY,
    SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED,
    SUBSCRIPTION_UPGRADE_FLAG_DISMISSED,
    SUBSCRIPTION_WATCH_DISMISSED,
    SUBSCRIPTION_PAUSED,
    SUBSCRIPTION_RESUMED,
    SUBSCRIPTION_PAUSED_BY_CONSUMER,
    SUBSCRIPTION_RESUMED_BY_CONSUMER,
}
