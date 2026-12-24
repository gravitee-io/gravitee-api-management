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
package io.gravitee.apim.infra.service_provider.subscription;

import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import lombok.CustomLog;
import org.springframework.stereotype.Service;

/**
 * Keeps nothing of its own: the subscriptions carry what the watch reads to find them (the time a subscribe command was sent,
 * the Gravitee-only close mark). A subscription rejected after its subscribe command was sent is watched from that mark.
 */
@CustomLog
@Service
public class NoFederatedSubscribeLeftoverWatch implements FederatedSubscribeLeftoverWatch {

    @Override
    public void watchRejectedAfterSubscribe(SubscriptionEntity rejected) {
        log.debug(
            "Subscription {} was rejected after its subscribe command was sent; it is watched until nothing it left remains",
            rejected.getId()
        );
    }

    @Override
    public void watchClosedInGraviteeOnly(SubscriptionEntity closed) {
        log.debug("Subscription {} was closed in Gravitee only; it is watched until its access is confirmed gone", closed.getId());
    }

    @Override
    public void endWatch(SubscriptionEntity leftover) {
        log.debug("Subscription {} is deleted with its access acknowledged as possibly remaining", leftover.getId());
    }
}
