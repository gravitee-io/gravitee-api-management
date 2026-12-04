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
package io.gravitee.gateway.reactive.core.hook;

import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;

/**
 * A hook that does nothing for some requests. When none of the hooks of a component is active for a request,
 * {@link HookHelper} runs the component without building the hook pipeline around it.
 * <p>
 * Contract:
 * <ul>
 *     <li>{@link #isActive(HttpExecutionContext)} is read once, when {@link HookHelper} assembles the pipeline of a component;</li>
 *     <li>its answer must not change during the request, or a step could start without its matching end;</li>
 *     <li>an inactive hook is still called when another hook of the same list is active (a logging or debug hook),
 *     so it must keep its own guard in each of its steps.</li>
 * </ul>
 */
public interface ConditionalHook {
    boolean isActive(HttpExecutionContext ctx);
}
