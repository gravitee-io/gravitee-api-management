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
package io.gravitee.gateway.reactive.policy.tracing;

import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;

/**
 * A policy whose span carries an identity that only the policy can resolve, such as the shared policy group it runs.
 * The identity is exposed even when the condition of the step skips the policy, so a skipped step still says what it is.
 */
public interface SpanIdentityPolicy {
    void exposeSpanIdentity(BaseExecutionContext ctx);
}
