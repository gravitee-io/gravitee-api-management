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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * How a live session captures the request and response bodies, with the payload logging settings of the gateway.
 *
 * @param loggableContentType the content types captured as text; the others are marked binary
 * @param memoryPressureGuardActive whether the payload logging memory pressure guard is active: no body is captured while
 * it is
 * @param destination where the bodies go, {@code null} when the gateway has no logs endpoint: no body is captured
 */
public record LiveSessionBodyCaptureSettings(
    LoggableContentType loggableContentType,
    BooleanSupplier memoryPressureGuardActive,
    @Nullable Destination destination
) {
    /**
     * {@link LiveSessionBodyCaptureSettings}: adds the id of the request or response body to the verbose events, and sends
     * the body. Only a live session that includes the bodies sets it.
     */
    public static final String ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE = "live-session.body.capture";

    /**
     * @param selection decides which requests the session keeps, {@code null} when it keeps them all
     * @param sessionEnded set once the session has ended
     */
    public record Destination(
        LiveSessionBodySender sender,
        LiveSessionBodyLog.Origin origin,
        @Nullable RequestSelection selection,
        AtomicBoolean sessionEnded
    ) {
        public Destination(
            final LiveSessionBodySender sender,
            final LiveSessionBodyLog.Origin origin,
            final @Nullable RequestSelection selection
        ) {
            this(sender, origin, selection, new AtomicBoolean());
        }

        /**
         * To call when the session ends: the bodies of the calls in progress are dropped, as their spans are.
         */
        public void endSession() {
            sessionEnded.set(true);
        }
    }

    /**
     * Decides, once a request has ended, whether the session keeps it. The spans and the bodies of a request follow the same
     * decision.
     */
    @FunctionalInterface
    public interface RequestSelection {
        /**
         * Calls {@link LiveSessionBodies#keep()} or {@link LiveSessionBodies#drop()} once the request is decided, whichever way.
         *
         * @param spanId any span of the request
         * @return {@code false} when no decision is to be expected: the request was refused or is already decided
         */
        boolean await(String spanId, LiveSessionBodies bodies);
    }
}
