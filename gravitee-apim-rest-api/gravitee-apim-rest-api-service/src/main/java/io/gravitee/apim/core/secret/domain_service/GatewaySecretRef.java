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
package io.gravitee.apim.core.secret.domain_service;

import jakarta.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A {@code {#secrets.get(...)}} reference as the gateway reads it when it deploys a definition, ported from
 * {@code com.graviteesource.service.secrets.discovery.RefParser} of gravitee-service-secrets 4.1.3 (unchanged since
 * 4.1.2), the version the distribution ships ({@code gravitee-service-secrets.version}). The gateway does not evaluate the
 * text: it cuts the first argument at the first comma and the query at the last {@code ?} or comma, strips the spaces and quotes around them, and
 * resolves a path with a key once, whatever SpEL would make of the rest.
 * <p>
 * That plugin is not on this module's classpath, so {@code GatewaySecretRefTest} pins the parser's own cases instead.
 * When the distribution moves to another version, diff its {@code RefParser}, {@code Ref} and {@code RefFinder} against
 * 4.1.3 (the separators, the trimming, the {@code #} that makes a part an expression, what a {@code Ref} refuses) and
 * port any change here and to that test.
 *
 * @param spec the first argument as the gateway reads it, without its key and query for a URI; for an unreadable
 *             reference, as far as the gateway read it, or {@code null}
 */
record GatewaySecretRef(Kind kind, @Nullable String spec, @Nullable String key, Map<String, String> query) {
    enum Kind {
        /** A path with a key, resolved at deploy time. */
        URI,
        /** The name of a secret spec of the gateway. */
        NAME,
        /** An expression evaluated per request into a path or a name. */
        EL,
        /** A reference the gateway fails to read. */
        UNREADABLE,
    }

    private static final String BEGIN = "{#secrets.get(";
    private static final String END = ")}";
    private static final String CHILD = "child(";
    private static final String ENV_ID = "envId";

    static GatewaySecretRef read(String reference) {
        String spec = null;
        try {
            var buffer = new StringBuilder(reference);
            buffer.delete(0, BEGIN.length());
            var query = queryParameters(buffer);
            var hasSecondArgument = buffer.indexOf(",") > -1;
            spec = firstArgument(buffer);
            if (hasSecondArgument && buffer.length() <= END.length()) {
                return unreadable(spec);
            }
            if (spec.isEmpty()) {
                return unreadable(null);
            }
            var kind = kindOf(spec);
            if (kind == Kind.URI && spec.contains(":")) {
                return withKeyInPath(spec, query);
            }
            return accepted(kind, spec, secondArgument(buffer), query, spec);
        } catch (RuntimeException e) {
            // The gateway's parser throws on the same text, and then resolves nothing.
            return unreadable(spec);
        }
    }

    /** The path a URI names, as /provider/path:key with the environment it is bound to: the parts the checks of a secret read. */
    Optional<String> path() {
        if (kind != Kind.URI) {
            return Optional.empty();
        }
        var environmentId = query.get(ENV_ID);
        return Optional.of(spec + ":" + key + (environmentId == null ? "" : "?" + ENV_ID + "=" + environmentId));
    }

    private static GatewaySecretRef unreadable(@Nullable String spec) {
        return new GatewaySecretRef(Kind.UNREADABLE, spec, null, Map.of());
    }

    private static GatewaySecretRef withKeyInPath(String spec, Map<String, String> query) {
        var queryStart = spec.indexOf('?');
        var pathAndKey = queryStart < 0 ? spec : spec.substring(0, queryStart);
        var keyStart = pathAndKey.indexOf(':');
        if (keyStart < 0) {
            return unreadable(spec);
        }
        query.putAll(parseQuery(queryStart < 0 ? null : spec.substring(queryStart + 1)));
        return accepted(Kind.URI, pathAndKey.substring(0, keyStart).trim(), pathAndKey.substring(keyStart + 1).trim(), query, spec);
    }

    // The constraints of the gateway's Ref record, which refuses the reference otherwise.
    private static GatewaySecretRef accepted(Kind kind, String value, @Nullable String key, Map<String, String> query, String spec) {
        if (value.isBlank() || (key != null && key.isBlank())) {
            return unreadable(spec);
        }
        var keyIsExpression = key != null && isExpression(key);
        var accepted = switch (kind) {
            case URI -> key != null;
            case EL -> !keyIsExpression;
            case NAME -> key == null || keyIsExpression;
            case UNREADABLE -> false;
        };
        return accepted ? new GatewaySecretRef(kind, value, key, query) : unreadable(spec);
    }

    private static Kind kindOf(String spec) {
        if (isExpression(spec)) {
            return Kind.EL;
        }
        return spec.charAt(0) == '/' ? Kind.URI : Kind.NAME;
    }

    private static boolean isExpression(String text) {
        return text.charAt(0) == '#';
    }

    private static Map<String, String> queryParameters(StringBuilder buffer) {
        var content = buffer.toString().trim();
        var separator = Math.max(content.lastIndexOf('?'), content.lastIndexOf(','));
        if (separator < END.length()) {
            return new LinkedHashMap<>();
        }
        var query = content.substring(separator + 1, content.length() - END.length()).trim();
        if (query.isEmpty()) {
            return new LinkedHashMap<>();
        }
        if (query.startsWith("'")) {
            query = query.substring(1);
        }
        if (query.endsWith("'")) {
            query = query.substring(0, query.length() - 1);
        }
        if (query.startsWith("?")) {
            query = query.substring(1);
        }
        var parameters = parseQuery(query);
        if (!parameters.isEmpty()) {
            // As the gateway does, with the index found in the trimmed text.
            buffer.delete(separator, buffer.length() - END.length());
        }
        return parameters;
    }

    private static Map<String, String> parseQuery(@Nullable String query) {
        var parameters = new LinkedHashMap<String, String>();
        if (query == null || query.isBlank()) {
            return parameters;
        }
        for (var pair : query.split("&")) {
            var separator = pair.indexOf('=');
            if (!pair.isBlank() && separator > 0) {
                parameters.put(pair.substring(0, separator).trim(), pair.substring(separator + 1).trim());
            }
        }
        return parameters;
    }

    private static String firstArgument(StringBuilder buffer) {
        var firstArgumentEnd = buffer.indexOf(",");
        String first;
        int end;
        if (firstArgumentEnd > -1) {
            first = buffer.substring(0, firstArgumentEnd);
            end = firstArgumentEnd + 1;
        } else {
            first = buffer.substring(0, buffer.length() - END.length());
            end = first.length();
        }
        buffer.delete(0, end);
        return trim(first);
    }

    /** @return the key the second argument names, {@code null} when there is none or it names a child secret */
    @Nullable
    private static String secondArgument(StringBuilder buffer) {
        for (var token : List.of(CHILD, END)) {
            var end = buffer.indexOf(token);
            if (end < 0) {
                continue;
            }
            var argument = buffer.substring(0, end);
            buffer.delete(0, end);
            if (token.equals(CHILD)) {
                var child = buffer.substring(CHILD.length(), buffer.length() - END.length());
                var childEnd = child.lastIndexOf(')');
                // The gateway trims spaces and quotes only, then refuses a child with no text.
                if (trim(child.substring(0, childEnd > -1 ? childEnd : child.length())).isBlank()) {
                    throw new IllegalArgumentException("The child is empty");
                }
                return null;
            }
            if (argument.isEmpty()) {
                return null;
            }
            var key = trim(argument);
            if (key.isEmpty()) {
                throw new IllegalArgumentException("The second argument is empty");
            }
            return key;
        }
        return null;
    }

    private static String trim(String text) {
        var start = 0;
        var end = text.length();
        while (start < end && isTrimmed(text.charAt(start))) {
            start++;
        }
        while (end > start && isTrimmed(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isTrimmed(char character) {
        return character == ' ' || character == '\'';
    }
}
