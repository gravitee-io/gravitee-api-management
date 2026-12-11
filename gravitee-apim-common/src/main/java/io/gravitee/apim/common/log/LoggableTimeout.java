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
package io.gravitee.apim.common.log;

import io.vertx.core.impl.NoStackTraceTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Vert.x writes the request target, query string included, into its request timeout message
 * ({@code ... while executing GET /path?api-key=... for server host:port}). That message reaches log lines and the
 * analytics diagnostic, so it is rebuilt with the query values masked.
 *
 * <p>A top-level timeout keeps its type. A timeout found deeper in the cause chain is rebuilt the same way, and each
 * exception wrapping it is replaced by a {@link MaskedFailure} carrying its class, its masked message and its stack
 * trace: the wrappers' types are lost, so classify a failure before sanitizing it.</p>
 */
public final class LoggableTimeout {

    private LoggableTimeout() {}

    public static Throwable sanitize(Throwable throwable) {
        final List<Throwable> wrappers = new ArrayList<>();
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = throwable;
        while (current != null && !(current instanceof NoStackTraceTimeoutException) && seen.add(current)) {
            wrappers.add(current);
            current = current.getCause();
        }
        if (!(current instanceof NoStackTraceTimeoutException timeout)) {
            return throwable;
        }
        final String message = timeout.getMessage();
        final String safeMessage = LoggableUri.sanitizeUrisIn(message);
        if (Objects.equals(message, safeMessage)) {
            return throwable;
        }
        Throwable safe = new NoStackTraceTimeoutException(safeMessage);
        for (int i = wrappers.size() - 1; i >= 0; i--) {
            safe = new MaskedFailure(wrappers.get(i), safe);
        }
        return safe;
    }

    /**
     * Stands for an exception that wraps a timeout, so that the wrapper can be logged without its original message.
     */
    public static final class MaskedFailure extends RuntimeException {

        private MaskedFailure(Throwable wrapper, Throwable safeCause) {
            super(LoggableUri.sanitizeUrisIn(wrapper.toString()), safeCause);
            setStackTrace(wrapper.getStackTrace());
        }
    }
}
