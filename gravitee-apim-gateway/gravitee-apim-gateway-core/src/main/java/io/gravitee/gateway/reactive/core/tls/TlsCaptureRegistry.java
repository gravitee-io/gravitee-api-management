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
package io.gravitee.gateway.reactive.core.tls;

/**
 * Provides the effective {@link TlsCapturePolicy} for a request's environment on the gateway data plane.
 */
@FunctionalInterface
public interface TlsCaptureRegistry {
    String CONTEXT_ATTRIBUTE = "gravitee.attribute.tls.capture.registry";

    TlsCapturePolicy policyFor(String environmentId);

    default boolean isActiveFor(String environmentId) {
        return policyFor(environmentId).enabled();
    }

    static TlsCaptureRegistry alwaysEnabled() {
        return environmentId -> TlsCapturePolicy.ENABLED_DEFAULT;
    }

    static TlsCaptureRegistry disabled() {
        return environmentId -> TlsCapturePolicy.DISABLED;
    }
}
