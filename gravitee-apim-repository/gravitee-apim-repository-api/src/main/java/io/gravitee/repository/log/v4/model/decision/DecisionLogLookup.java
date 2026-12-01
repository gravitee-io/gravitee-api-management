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
package io.gravitee.repository.log.v4.model.decision;

import lombok.Builder;

/**
 * One decision of a kind on an api, by the id of its event. Built by name, so the ids cannot be swapped.
 *
 * <p>A decision can be reported once per phase under the same event id ({@code REQUESTED}, then {@code RESOLVED}): with a
 * {@link #phase}, the lookup reads that one; without, the latest reported.
 *
 * @author GraviteeSource Team
 */
@Builder
public record DecisionLogLookup(String decisionPointType, String apiId, String eventId, String phase) {
    /** @throws IllegalArgumentException when an id is missing, or the phase is given blank. */
    public DecisionLogLookup {
        requireGiven("decisionPointType", decisionPointType);
        requireGiven("apiId", apiId);
        requireGiven("eventId", eventId);
        if (phase != null && phase.isBlank()) {
            throw new IllegalArgumentException("phase must not be blank");
        }
    }

    private static void requireGiven(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must be given");
        }
    }
}
