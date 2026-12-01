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
package io.gravitee.definition.model;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class PathMapping {

    /**
     * When several mappings match the same request, pick:
     * <ol>
     *   <li>fewest {@code :param} placeholders</li>
     *   <li>fewest wildcards ({@code *} that are not part of a placeholder name), so {@code /a/b} beats {@code /a/.*}</li>
     *   <li>longest literal prefix, ending at the first placeholder or wildcard</li>
     *   <li>longest template (so {@code /ok/} is canonical over {@code /ok})</li>
     *   <li>lexicographic order, so the result does not depend on map iteration</li>
     * </ol>
     */
    public static final Comparator<String> SPECIFICITY = Comparator.comparingInt(PathMapping::paramCount)
        .thenComparingInt(PathMapping::wildcardCount)
        .thenComparing(Comparator.comparingInt(PathMapping::literalPrefixLength).reversed())
        .thenComparing(Comparator.comparingInt(String::length).reversed())
        .thenComparing(Comparator.naturalOrder());

    private static final char PARAM_MARK = '\u0000';

    private PathMapping() {}

    /**
     * Any {@code :} starts a placeholder, as on existing mappings such as {@code /v1/item-:id}.
     * The name stops before the next {@code /} or {@code .}, so {@code /files/:name.json} keeps the {@code .json}
     * suffix. {@code .*} stays a wildcard.
     */
    public static Pattern buildPattern(String mappingExpression) {
        if (mappingExpression == null || mappingExpression.isBlank()) return Pattern.compile(".*");

        var marked = new StringBuilder(mappingExpression.length());
        for (int i = 0; i < mappingExpression.length(); i++) {
            if (isParamAt(mappingExpression, i)) {
                marked.append(PARAM_MARK);
                i = paramNameEnd(mappingExpression, i);
            } else {
                marked.append(mappingExpression.charAt(i));
            }
        }

        var regex =
            marked
                .toString()
                .replaceAll("([+?^$\\[\\]{}|])", "\\\\$1")
                .replace("(", "\\(")
                .replace(")", "\\)")
                .replaceAll("\\.(?!\\*)", "\\\\.")
                .replace(String.valueOf(PARAM_MARK), "[^/]+") +
            "/*";

        return Pattern.compile(regex);
    }

    public static Map<String, Pattern> patternsOf(Collection<String> mappings) {
        if (mappings == null) {
            return null;
        }
        Map<String, Pattern> patterns = new LinkedHashMap<>();
        for (String mapping : mappings) {
            patterns.put(mapping, buildPattern(mapping));
        }
        return patterns;
    }

    /**
     * Resolves the mapping for {@code pathInfo}. A {@code :param} matches one non-empty path segment.
     * The request path is compared with a trailing slash, matching both {@code /charges} and {@code /charges/}.
     */
    public static Optional<String> resolve(Map<String, Pattern> pathMappings, String pathInfo) {
        if (pathMappings == null || pathMappings.isEmpty() || pathInfo == null) {
            return Optional.empty();
        }
        String finalPath = pathInfo.endsWith("/") ? pathInfo : pathInfo + "/";
        return pathMappings
            .entrySet()
            .stream()
            .filter(regexMappedPath -> regexMappedPath.getKey() != null && regexMappedPath.getValue() != null)
            .filter(regexMappedPath -> regexMappedPath.getValue().matcher(finalPath).matches())
            .map(Map.Entry::getKey)
            .min(SPECIFICITY);
    }

    private static int paramCount(String mapping) {
        int count = 0;
        for (int i = 0; i < mapping.length(); i++) {
            if (isParamAt(mapping, i)) {
                count++;
                i = paramNameEnd(mapping, i);
            }
        }
        return count;
    }

    /** Stars that survive into the regex. Stars inside a placeholder name, such as {@code :*test}, do not. */
    private static int wildcardCount(String mapping) {
        int count = 0;
        for (int i = 0; i < mapping.length(); i++) {
            if (isParamAt(mapping, i)) {
                i = paramNameEnd(mapping, i);
                continue;
            }
            if (mapping.charAt(i) == '*') {
                count++;
            }
        }
        return count;
    }

    private static int literalPrefixLength(String mapping) {
        for (int i = 0; i < mapping.length(); i++) {
            if (isParamAt(mapping, i)) {
                return i;
            }
            if (mapping.charAt(i) == '*') {
                return i > 0 && mapping.charAt(i - 1) == '.' ? i - 1 : i;
            }
        }
        return mapping.length();
    }

    private static boolean isParamAt(String mapping, int index) {
        return mapping.charAt(index) == ':' && paramNameEnd(mapping, index) > index;
    }

    /** Index of the last character of the placeholder name, or {@code colon} when the name is empty. */
    private static int paramNameEnd(String mapping, int colon) {
        int end = colon + 1;
        while (end < mapping.length()) {
            char current = mapping.charAt(end);
            if (current == '/' || current == '.') {
                break;
            }
            end++;
        }
        return end - 1;
    }
}
