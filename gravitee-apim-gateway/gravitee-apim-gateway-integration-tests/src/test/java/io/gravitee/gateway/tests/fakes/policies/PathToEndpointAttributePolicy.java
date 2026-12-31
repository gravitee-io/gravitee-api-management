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
package io.gravitee.gateway.tests.fakes.policies;

import static io.gravitee.gateway.reactive.api.context.ContextAttributes.ATTR_REQUEST_ENDPOINT;

import io.gravitee.gateway.reactive.api.context.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.policy.Policy;
import io.gravitee.policy.api.PolicyConfiguration;
import io.reactivex.rxjava3.core.Completable;

/**
 * Sets the request endpoint to the configured target followed by the request path, as a dynamic-routing rule with a
 * capture group does: the target is either an endpoint reference ({@code default:}) or an absolute URL.
 *
 * @author GraviteeSource Team
 */
public class PathToEndpointAttributePolicy implements Policy {

    private final String target;

    public PathToEndpointAttributePolicy(final PathToEndpointAttributeConfiguration configuration) {
        this.target = configuration.getTarget();
    }

    @Override
    public String id() {
        return "path-to-endpoint-attribute";
    }

    @Override
    public Completable onRequest(final HttpExecutionContext ctx) {
        return Completable.fromRunnable(() -> ctx.setAttribute(ATTR_REQUEST_ENDPOINT, target + ctx.request().pathInfo()));
    }

    public static class PathToEndpointAttributeConfiguration implements PolicyConfiguration {

        private String target;

        public String getTarget() {
            return target;
        }

        public void setTarget(final String target) {
            this.target = target;
        }
    }
}
