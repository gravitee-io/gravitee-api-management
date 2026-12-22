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
package inmemory;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.subscription.domain_service.PauseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PauseSubscriptionDomainServiceInMemory implements PauseSubscriptionDomainService, InMemoryAlternative<String> {

    private final List<String> pausedSubscriptionIds = new ArrayList<>();
    private final Set<String> failingSubscriptionIds = new HashSet<>();

    @Override
    public void pause(SubscriptionEntity subscription, AuditInfo auditInfo) {
        if (failingSubscriptionIds.contains(subscription.getId())) {
            throw new IllegalStateException("Subscription " + subscription.getId() + " cannot be paused");
        }
        pausedSubscriptionIds.add(subscription.getId());
    }

    public void failsFor(String subscriptionId) {
        failingSubscriptionIds.add(subscriptionId);
    }

    @Override
    public void initWith(List<String> items) {
        pausedSubscriptionIds.addAll(items);
    }

    @Override
    public void reset() {
        pausedSubscriptionIds.clear();
        failingSubscriptionIds.clear();
    }

    @Override
    public List<String> storage() {
        return Collections.unmodifiableList(pausedSubscriptionIds);
    }
}
