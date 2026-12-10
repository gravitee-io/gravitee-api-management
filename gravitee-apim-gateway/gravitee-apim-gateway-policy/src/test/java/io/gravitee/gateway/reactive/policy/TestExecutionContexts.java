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
package io.gravitee.gateway.reactive.policy;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.core.component.ComponentProvider;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableRequest;
import io.gravitee.gateway.reactive.core.context.MutableResponse;
import io.gravitee.node.api.Node;
import io.gravitee.reporter.api.v4.metric.Metrics;

/**
 * @author GraviteeSource Team
 */
public final class TestExecutionContexts {

    private TestExecutionContexts() {}

    /** A real execution context, enough to run a policy chain in a unit test. */
    public static DefaultExecutionContext httpExecutionContext() {
        final ComponentProvider componentProvider = mock(ComponentProvider.class);
        lenient().when(componentProvider.getComponent(Node.class)).thenReturn(mock(Node.class));
        final DefaultExecutionContext ctx = new DefaultExecutionContext(
            mock(MutableRequest.class),
            mock(MutableResponse.class)
        ).componentProvider(componentProvider);
        ctx.metrics(mock(Metrics.class));
        return ctx;
    }
}
