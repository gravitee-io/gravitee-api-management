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
package io.gravitee.repository.elasticsearch.utils;

/**
 * Makes a caller's filter safe to write between the quotes of a JSON string in a request template.
 *
 * <p>The Console and the Portal send filters already escaped for JSON ({@code path:\"\\/a\"}), so the filter cannot be escaped as a
 * whole without changing what Elasticsearch receives. Only what would end the string early or make it invalid is escaped: a quote
 * preceded by an even number of backslashes, a control character, and a trailing backslash that would escape the closing quote.
 */
public final class JsonStringFragment {

    private JsonStringFragment() {}

    public static String escape(String filter) {
        if (filter == null) {
            return null;
        }
        final StringBuilder escaped = new StringBuilder(filter.length() + 8);
        int backslashes = 0;
        for (char c : filter.toCharArray()) {
            if (c < 0x20) {
                // A backslash just before is not a valid JSON escape: it stays a literal backslash.
                if (backslashes % 2 != 0) {
                    escaped.append('\\');
                }
                escaped.append(String.format("\\u%04x", (int) c));
                backslashes = 0;
                continue;
            }
            if (c == '"' && backslashes % 2 == 0) {
                escaped.append('\\');
            }
            escaped.append(c);
            backslashes = c == '\\' ? backslashes + 1 : 0;
        }
        if (backslashes % 2 != 0) {
            escaped.append('\\');
        }
        return escaped.length() == filter.length() ? filter : escaped.toString();
    }
}
