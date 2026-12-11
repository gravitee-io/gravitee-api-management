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
package io.gravitee.gateway.reactive.handlers.api.v4;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The requests a live session captures: their method and URL, read from the start of the request, and their response
 * status, only known once it ends.
 *
 * <p>A request is selected when its method is one of the methods <b>and</b> its URL contains one of the paths; an empty
 * list restricts nothing. The URL is the request URI as received, path and query string. The URL and the paths have only
 * their percent escapes decoded as UTF-8, so that a path matches whether it was typed with a space or an accented letter
 * or copied encoded: no dot segment is resolved, no slash merged and {@code +} stays a plus. A malformed escape is kept
 * as received. Case is kept. {@code OTHER} selects every method the gateway does not name.</p>
 *
 * <p>A response status is selected when it is one of the statuses; an empty list restricts nothing, and a missing status
 * is selected only then.</p>
 */
public final class LiveSessionRequestFilter {

    private final Set<HttpMethod> methods;
    private final List<String> paths;
    private final Set<Long> statuses;

    private LiveSessionRequestFilter(final Set<HttpMethod> methods, final List<String> paths, final Set<Long> statuses) {
        this.methods = methods;
        this.paths = paths;
        this.statuses = statuses;
    }

    /**
     * @throws IllegalArgumentException when a method is not one the contract names
     */
    public static LiveSessionRequestFilter of(final TracingPayload payload) {
        var methods = EnumSet.noneOf(HttpMethod.class);
        payload
            .methods()
            .forEach(method -> {
                try {
                    methods.add(HttpMethod.valueOf(method));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Unknown method [" + method + "] in the filters of a live session", e);
                }
            });
        return new LiveSessionRequestFilter(
            methods,
            payload.paths().stream().map(LiveSessionRequestFilter::percentDecoded).toList(),
            payload.statuses().stream().map(Integer::longValue).collect(Collectors.toUnmodifiableSet())
        );
    }

    public boolean selects(final HttpMethod method, final String uri) {
        return selectsMethod(method) && selectsUri(uri);
    }

    public boolean hasStatuses() {
        return !statuses.isEmpty();
    }

    public boolean selectsStatus(final Long status) {
        return statuses.isEmpty() || (status != null && statuses.contains(status));
    }

    private boolean selectsMethod(final HttpMethod method) {
        return methods.isEmpty() || (method != null && methods.contains(method));
    }

    private boolean selectsUri(final String uri) {
        if (paths.isEmpty()) {
            return true;
        }
        if (uri == null) {
            return false;
        }
        var decoded = percentDecoded(uri);
        return paths.stream().anyMatch(decoded::contains);
    }

    private static String percentDecoded(final String uri) {
        if (uri.indexOf('%') < 0) {
            return uri;
        }
        var decoded = new StringBuilder(uri.length());
        var escaped = new ByteArrayOutputStream();
        var i = 0;
        while (i < uri.length()) {
            var escape = uri.charAt(i) == '%' && i + 2 < uri.length();
            var high = escape ? hexDigit(uri.charAt(i + 1)) : -1;
            var low = escape ? hexDigit(uri.charAt(i + 2)) : -1;
            if (high >= 0 && low >= 0) {
                escaped.write((high << 4) + low);
                i += 3;
                continue;
            }
            flush(escaped, decoded);
            decoded.append(uri.charAt(i));
            i++;
        }
        flush(escaped, decoded);
        return decoded.toString();
    }

    private static int hexDigit(final char c) {
        // Character.digit also reads non-ASCII digits, such as the fullwidth ones, which do not form an escape
        return c < 0x80 ? Character.digit(c, 16) : -1;
    }

    private static void flush(final ByteArrayOutputStream escaped, final StringBuilder decoded) {
        if (escaped.size() > 0) {
            decoded.append(escaped.toString(StandardCharsets.UTF_8));
            escaped.reset();
        }
    }
}
