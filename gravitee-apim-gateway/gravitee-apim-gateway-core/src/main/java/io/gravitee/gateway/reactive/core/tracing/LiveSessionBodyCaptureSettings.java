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
package io.gravitee.gateway.reactive.core.tracing;

import io.gravitee.gateway.core.logging.LoggableContentType;
import java.util.function.BooleanSupplier;

/**
 * How a live session captures the request and response bodies, with the payload logging settings of the gateway.
 *
 * @param maxSize the size, in bytes, a captured body is cut to, and the largest body buffered to capture it
 * @param loggableContentType the content types captured as text; the others are marked binary
 * @param memoryPressureGuardActive whether the payload logging memory pressure guard is active: no body is buffered
 * nor captured while it is
 * @param budget the memory all the live sessions of the gateway may hold to capture bodies, shared by every capture
 */
public record LiveSessionBodyCaptureSettings(
    int maxSize,
    LoggableContentType loggableContentType,
    BooleanSupplier memoryPressureGuardActive,
    LiveSessionBodyBudget budget
) {
    /**
     * {@link LiveSessionBodyCaptureSettings}: adds the request or response body to the verbose events. Only a live session
     * that includes the bodies sets it.
     */
    public static final String ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE = "live-session.body.capture";
}
