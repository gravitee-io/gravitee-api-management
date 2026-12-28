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
package io.gravitee.gateway.reactive.reactor.path;

/**
 * Finds the dot segments that only appear in a request path once its encoded delimiters are decoded.
 *
 * <p>Path normalization keeps an encoded slash or semicolon as data, because it is legitimate inside
 * an identifier or a file name, and therefore reads {@code a%2Fb} as one segment. This class answers
 * the complementary question: with every encoded slash read as a separator, and an encoded semicolon
 * as the start of path parameters, is one of the segments they delimit {@code .} or {@code ..}?
 *
 * <p>The path is decoded once, and only {@code /} is a separator. As in path normalization, path
 * parameters do not disqualify a dot segment, and the dots may be percent-encoded.
 *
 * @author GraviteeSource Team
 */
public final class EncodedDotSegments {

    private static final String ENCODED_SLASH = "%2F";
    private static final String ENCODED_DOT = "%2E";
    private static final String ENCODED_SEMICOLON = "%3B";
    private static final int MAX_DOTS = 2;

    private EncodedDotSegments() {}

    /**
     * Single pass, without allocation. A dot segment between plain slashes, with no parameters or with
     * parameters opened by a literal {@code ;}, is not reported: it is left to path normalization.
     *
     * @param path the raw request path, or {@code null} when the request has none
     * @return whether at least one dot segment starts or ends at an encoded slash, or has its parameters
     *     opened by an encoded semicolon
     */
    public static boolean isPresentIn(final String path) {
        if (path == null || path.indexOf('%') == -1) {
            return false;
        }

        final int length = path.length();
        boolean startsAtEncodedSlash = false;
        int start = 0;

        while (start < length) {
            int end = start;
            while (end < length && path.charAt(end) != '/' && !isEncodedSlash(path, end)) {
                end++;
            }
            final boolean endsAtEncodedSlash = isEncodedSlash(path, end);
            if (isEncodedDotSegment(path, start, end, startsAtEncodedSlash || endsAtEncodedSlash)) {
                return true;
            }
            startsAtEncodedSlash = endsAtEncodedSlash;
            start = end + (endsAtEncodedSlash ? ENCODED_SLASH.length() : 1);
        }
        return false;
    }

    private static boolean isEncodedDotSegment(final String path, final int start, final int end, final boolean atEncodedSlash) {
        int position = start;
        int dots = 0;
        while (position < end && dots < MAX_DOTS) {
            if (path.charAt(position) == '.') {
                position++;
            } else if (path.regionMatches(true, position, ENCODED_DOT, 0, ENCODED_DOT.length())) {
                position += ENCODED_DOT.length();
            } else {
                break;
            }
            dots++;
        }
        if (dots == 0) {
            return false;
        }
        return isEncodedSemicolon(path, position) || (atEncodedSlash && (position == end || path.charAt(position) == ';'));
    }

    private static boolean isEncodedSemicolon(final String path, final int position) {
        return path.regionMatches(true, position, ENCODED_SEMICOLON, 0, ENCODED_SEMICOLON.length());
    }

    private static boolean isEncodedSlash(final String path, final int position) {
        return path.regionMatches(true, position, ENCODED_SLASH, 0, ENCODED_SLASH.length());
    }
}
