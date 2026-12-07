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

/**
 * A URI made safe to write in a log line: scheme, host, port and path are kept, so the line still says which backend
 * was called; the userinfo and the fragment are dropped, and every query parameter value is replaced by {@code ***}.
 * A query often carries credentials (an API key, a signature, a token) that must not end up in log storage.
 *
 * <p>The URI is scanned by index, never parsed with {@link java.net.URI}: the input may be anything a backend target
 * can hold, Gravitee EL templates and illegal characters included, and making it loggable must never fail.
 * Parameters are split on {@code &} and {@code ;}, as the gateway itself splits them.</p>
 */
public final class LoggableUri {

    static final String MASK = "***";

    private static final String SCHEME_SEPARATOR = "://";
    private static final String SCHEME_RELATIVE_PREFIX = "//";
    private static final char IPV6_HOST_START = '[';
    private static final char IPV6_HOST_END = ']';
    private static final char PORT_SEPARATOR = ':';
    private static final char USERINFO_SEPARATOR = '@';
    private static final char PATH_SEPARATOR = '/';
    private static final char QUERY_SEPARATOR = '?';
    private static final char FRAGMENT_SEPARATOR = '#';
    private static final char EL_TEMPLATE_START = '{';
    private static final char PARAMETER_SEPARATOR = '&';
    private static final char ALTERNATE_PARAMETER_SEPARATOR = ';';
    private static final char VALUE_SEPARATOR = '=';

    private final String uri;
    private String sanitized;

    private LoggableUri(String uri) {
        this.uri = uri;
    }

    /**
     * A log argument rendering {@code uri} sanitized, computed only if the line is actually written.
     */
    public static LoggableUri of(String uri) {
        return new LoggableUri(uri);
    }

    @Override
    public String toString() {
        if (sanitized == null) {
            sanitized = String.valueOf(sanitize(uri));
        }
        return sanitized;
    }

    /**
     * @return {@code uri} without userinfo nor fragment, and with every query parameter value masked; {@code null}
     * for {@code null}.
     */
    public static String sanitize(String uri) {
        if (uri == null) {
            return null;
        }
        final StringBuilder safe = new StringBuilder(uri.length());

        int pathStart = 0;
        final int authorityStart = authorityStart(uri);
        if (authorityStart >= 0) {
            final int authorityEnd = authorityEnd(uri, authorityStart);
            final int userinfoEnd = uri.lastIndexOf(USERINFO_SEPARATOR, authorityEnd - 1);
            if (userinfoEnd < authorityStart && mayEndOnPassword(uri, authorityStart, authorityEnd)) {
                // No part of what follows the scheme can be told to be the host rather than a password.
                return safe.append(uri, 0, authorityStart).append(MASK).toString();
            }
            final int hostStart = userinfoEnd >= authorityStart ? userinfoEnd + 1 : authorityStart;
            safe.append(uri, 0, authorityStart).append(uri, hostStart, authorityEnd);
            pathStart = authorityEnd;
        }

        final int end = fragmentStart(uri, pathStart);
        final int querySeparator = uri.indexOf(QUERY_SEPARATOR, pathStart);
        if (querySeparator < 0 || querySeparator >= end) {
            return safe.append(uri, pathStart, end).toString();
        }
        safe.append(uri, pathStart, querySeparator + 1);
        appendMaskedQuery(safe, uri, querySeparator + 1, end);
        return safe.toString();
    }

    /**
     * Sanitizes, as {@link #sanitize(String)} does, every whitespace-delimited word of {@code text} that holds a query
     * or an absolute URI. Meant for messages that embed a request target, such as the Vert.x request timeout one:
     * {@code ... while executing GET /path?api-key=abc for server host:443}.
     */
    public static String sanitizeUrisIn(String text) {
        if (text == null) {
            return null;
        }
        final StringBuilder safe = new StringBuilder(text.length());
        int wordStart = -1;
        for (int i = 0; i <= text.length(); i++) {
            final boolean boundary = i == text.length() || Character.isWhitespace(text.charAt(i));
            if (!boundary) {
                if (wordStart < 0) {
                    wordStart = i;
                }
                continue;
            }
            if (wordStart >= 0) {
                safe.append(sanitizeWord(text.substring(wordStart, i)));
                wordStart = -1;
            }
            if (i < text.length()) {
                safe.append(text.charAt(i));
            }
        }
        return safe.toString();
    }

    private static String sanitizeWord(String word) {
        return word.indexOf(QUERY_SEPARATOR) >= 0 || word.contains(SCHEME_SEPARATOR) ? sanitize(word) : word;
    }

    /**
     * @return the index right after {@code ://} (or after a leading {@code //}), or {@code -1} when the URI has no
     * authority (a bare path, for instance).
     */
    private static int authorityStart(String uri) {
        if (uri.startsWith(SCHEME_RELATIVE_PREFIX)) {
            return SCHEME_RELATIVE_PREFIX.length();
        }
        final int schemeSeparator = uri.indexOf(SCHEME_SEPARATOR);
        if (schemeSeparator <= 0) {
            return -1;
        }
        for (int i = 0; i < schemeSeparator; i++) {
            final char c = uri.charAt(i);
            if (c == PATH_SEPARATOR || c == QUERY_SEPARATOR || c == FRAGMENT_SEPARATOR) {
                return -1;
            }
        }
        return schemeSeparator + SCHEME_SEPARATOR.length();
    }

    /**
     * Whether an authority without {@code @} may be a userinfo cut short by an unencoded {@code /}, {@code ?} or
     * {@code #} in its password ({@code user:pa/ss@host}): it holds a {@code :} and an {@code @} follows it.
     * <ul>
     *     <li>An {@code @} before the query cannot be told apart from an {@code @} in the path after a port
     *     ({@code host:8080/users/me@example.com}, or {@code user:1234/5@host} with a password starting with digits), so
     *     both count.</li>
     *     <li>An {@code @} past the query counts only when the {@code :} is not followed by a port: after a real port it
     *     is a query value, masked as such.</li>
     * </ul>
     */
    private static boolean mayEndOnPassword(String uri, int authorityStart, int authorityEnd) {
        int hostPortStart = authorityStart;
        if (authorityStart < authorityEnd && uri.charAt(authorityStart) == IPV6_HOST_START) {
            final int ipv6HostEnd = uri.indexOf(IPV6_HOST_END, authorityStart);
            hostPortStart = ipv6HostEnd < 0 || ipv6HostEnd >= authorityEnd ? authorityEnd : ipv6HostEnd + 1;
        }
        final int colon = uri.indexOf(PORT_SEPARATOR, hostPortStart);
        if (colon < 0 || colon >= authorityEnd) {
            return false;
        }
        final int nextUserinfoSeparator = uri.indexOf(USERINFO_SEPARATOR, authorityEnd);
        if (nextUserinfoSeparator < 0) {
            return false;
        }
        return nextUserinfoSeparator < queryOrFragmentStart(uri, authorityEnd) || !isPort(uri, colon + 1, authorityEnd);
    }

    private static boolean isPort(String uri, int from, int to) {
        if (from == to) {
            return false;
        }
        for (int i = from; i < to; i++) {
            if (!Character.isDigit(uri.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static int queryOrFragmentStart(String uri, int from) {
        for (int i = from; i < uri.length(); i++) {
            final char c = uri.charAt(i);
            if (c == QUERY_SEPARATOR || c == FRAGMENT_SEPARATOR) {
                return i;
            }
        }
        return uri.length();
    }

    private static int authorityEnd(String uri, int authorityStart) {
        for (int i = authorityStart; i < uri.length(); i++) {
            final char c = uri.charAt(i);
            if (c == PATH_SEPARATOR || c == QUERY_SEPARATOR || c == FRAGMENT_SEPARATOR) {
                return i;
            }
        }
        return uri.length();
    }

    /**
     * <code>{#</code> opens a Gravitee EL template, not a fragment.
     */
    private static int fragmentStart(String uri, int from) {
        for (int i = from; i < uri.length(); i++) {
            if (uri.charAt(i) == FRAGMENT_SEPARATOR && (i == 0 || uri.charAt(i - 1) != EL_TEMPLATE_START)) {
                return i;
            }
        }
        return uri.length();
    }

    private static void appendMaskedQuery(StringBuilder safe, String uri, int queryStart, int queryEnd) {
        int parameterStart = queryStart;
        for (int i = queryStart; i <= queryEnd; i++) {
            final boolean last = i == queryEnd;
            final char c = last ? 0 : uri.charAt(i);
            if (last || c == PARAMETER_SEPARATOR || c == ALTERNATE_PARAMETER_SEPARATOR) {
                appendMaskedParameter(safe, uri, parameterStart, i);
                if (!last) {
                    safe.append(c);
                }
                parameterStart = i + 1;
            }
        }
    }

    /**
     * A parameter without {@code =} is masked whole: it may be a bare token.
     */
    private static void appendMaskedParameter(StringBuilder safe, String uri, int parameterStart, int parameterEnd) {
        if (parameterStart == parameterEnd) {
            return;
        }
        final int valueSeparator = uri.indexOf(VALUE_SEPARATOR, parameterStart);
        if (valueSeparator < 0 || valueSeparator >= parameterEnd) {
            safe.append(MASK);
            return;
        }
        safe.append(uri, parameterStart, valueSeparator + 1);
        if (valueSeparator + 1 < parameterEnd) {
            safe.append(MASK);
        }
    }
}
