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
package io.gravitee.apim.core.subscription.model;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * Message VPNs where ending an mTLS access request removes the application's last one, so Solace may delete the broker
 * username equal to the certificate CN there. A warning computed from Gravitee's records, not a promise of what Solace does.
 */
public record DeletionWarning(List<String> messageVpns, boolean computed, List<FederatedAccessRequest> accessRequestsToRemove) {
    public static final DeletionWarning NONE = new DeletionWarning(List.of(), true);
    public static final DeletionWarning NOT_COMPUTED = new DeletionWarning(List.of(), false);

    private static final String PREFIX = "Solace may delete the broker username equal to the application's certificate CN";

    public DeletionWarning(List<String> messageVpns, boolean computed) {
        this(messageVpns, computed, List.of());
    }

    /** No warning on the username, but the accesses of these subscriptions may remain: to remove in the provider. */
    public static DeletionWarning toRemove(Collection<SubscriptionEntity> leftovers) {
        return new DeletionWarning(List.of(), true, leftovers.stream().map(FederatedAccessRequest::of).toList());
    }

    /** Whether Solace may delete the broker username; the accesses to remove are read on their own. */
    public boolean present() {
        return !computed || !messageVpns.isEmpty();
    }

    public String message() {
        if (!computed) {
            return PREFIX + ": Gravitee could not compute on which Message VPNs.";
        }
        if (messageVpns.isEmpty()) {
            return null;
        }
        return (
            PREFIX +
            (messageVpns.size() == 1 ? " on Message VPN " : " on Message VPNs ") +
            String.join(", ", messageVpns) +
            ", where Gravitee knows of no other access request of the application. Brokers Gravitee does not resolve are not named."
        );
    }

    /** Both warnings in one, as a bulk action answers them. */
    public DeletionWarning and(DeletionWarning other) {
        return new DeletionWarning(
            Stream.concat(messageVpns.stream(), other.messageVpns.stream()).distinct().sorted().toList(),
            computed && other.computed,
            Stream.concat(accessRequestsToRemove.stream(), other.accessRequestsToRemove.stream()).distinct().toList()
        );
    }
}
