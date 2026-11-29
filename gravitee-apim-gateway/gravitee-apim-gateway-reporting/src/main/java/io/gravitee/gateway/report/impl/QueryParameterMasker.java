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
package io.gravitee.gateway.report.impl;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Masks the value of one query parameter in a URI, every occurrence of it, and leaves the rest of the URI as it was.
 *
 * <p>Parameters are split the way {@code io.gravitee.common.util.URIUtils#parameters(String)} splits them for the
 * gateway: a value the gateway reads as this parameter is masked, whatever the quirks of that parsing. Names are also
 * matched ignoring case and after percent-decoding, so that a value sent under a misspelled name is masked too.</p>
 */
public class QueryParameterMasker {

    static final String MASK = "***";

    private static final char QUERY_SEPARATOR = '?';
    private static final char PARAMETER_SEPARATOR = '&';
    private static final char ALTERNATE_PARAMETER_SEPARATOR = ';';
    private static final char VALUE_SEPARATOR = '=';
    private static final char FRAGMENT_SEPARATOR = '#';
    private static final char PERCENT_ENCODING_PREFIX = '%';

    private final String parameterName;

    /**
     * @param parameterName the parameter to mask; {@code null} or blank masks nothing.
     */
    public QueryParameterMasker(String parameterName) {
        this.parameterName = parameterName == null || parameterName.isBlank() ? null : parameterName;
    }

    public String mask(String uri) {
        if (parameterName == null || uri == null) {
            return uri;
        }
        int querySeparatorIndex = uri.indexOf(QUERY_SEPARATOR);
        if (querySeparatorIndex < 0) {
            return uri;
        }

        StringBuilder masked = null;
        int copiedUpTo = 0;
        int nameStart = querySeparatorIndex + 1;
        int valueStart = -1;
        int end = uri.length();
        int i;
        loop: for (i = nameStart; i < end; i++) {
            switch (uri.charAt(i)) {
                case VALUE_SEPARATOR -> {
                    if (nameStart == i) {
                        nameStart = i + 1;
                    } else if (valueStart < nameStart) {
                        valueStart = i + 1;
                    }
                }
                case PARAMETER_SEPARATOR, ALTERNATE_PARAMETER_SEPARATOR -> {
                    if (holdsValueToMask(uri, nameStart, valueStart, i)) {
                        masked = appendMasked(masked, uri, copiedUpTo, valueStart);
                        copiedUpTo = i;
                    }
                    nameStart = i + 1;
                }
                case FRAGMENT_SEPARATOR -> {
                    break loop;
                }
            }
        }
        if (holdsValueToMask(uri, nameStart, valueStart, i)) {
            masked = appendMasked(masked, uri, copiedUpTo, valueStart);
            copiedUpTo = i;
        }

        return masked == null ? uri : masked.append(uri, copiedUpTo, end).toString();
    }

    private boolean holdsValueToMask(String uri, int nameStart, int valueStart, int parameterEnd) {
        boolean hasValue = valueStart > nameStart && valueStart < parameterEnd;
        return hasValue && isParameterName(uri.substring(nameStart, valueStart - 1));
    }

    private boolean isParameterName(String name) {
        if (name.equalsIgnoreCase(parameterName)) {
            return true;
        }
        if (name.indexOf(PERCENT_ENCODING_PREFIX) < 0) {
            return false;
        }
        try {
            return URLDecoder.decode(name, StandardCharsets.UTF_8).equalsIgnoreCase(parameterName);
        } catch (IllegalArgumentException malformedEncoding) {
            // a name the gateway cannot decode is not one it reads as the parameter either
            return false;
        }
    }

    private static StringBuilder appendMasked(StringBuilder masked, String uri, int copiedUpTo, int valueStart) {
        StringBuilder builder = masked == null ? new StringBuilder(uri.length()) : masked;
        return builder.append(uri, copiedUpTo, valueStart).append(MASK);
    }
}
