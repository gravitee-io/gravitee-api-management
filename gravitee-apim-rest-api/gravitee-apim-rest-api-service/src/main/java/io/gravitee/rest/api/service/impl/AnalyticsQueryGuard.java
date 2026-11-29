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
package io.gravitee.rest.api.service.impl;

import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.util.Set;
import lombok.CustomLog;
import org.apache.lucene.analysis.core.KeywordAnalyzer;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.Query;

/**
 * Refuses a legacy analytics {@code query} or field that would let the caller search or aggregate a sensitive field of the request
 * index.
 *
 * <p>The query reaches Elasticsearch as a {@code query_string}, whose parser derives from the Lucene classic one used here. It is first
 * decoded as Elasticsearch decodes it: the Console and the Portal send it already escaped for JSON.
 */
@CustomLog
final class AnalyticsQueryGuard {

    // The gateway stores the API key of a request in clear in this field.
    private static final Set<String> SENSITIVE_FIELDS = Set.of("security-token");

    // The value of these fields is itself a field name.
    private static final Set<String> FIELD_NAME_FIELDS = Set.of("_exists_", "_field_names");
    // The request index sets no default field, so Elasticsearch searches a term without a field in every field.
    private static final String NO_FIELD = "\u0000";

    private AnalyticsQueryGuard() {}

    static void requireQueryableField(String field) {
        if (field != null && SENSITIVE_FIELDS.contains(field)) {
            throw new InvalidDataException("Field " + field + " cannot be used");
        }
    }

    static void requireSearchableQuery(String query) {
        if (query == null || query.isBlank()) {
            return;
        }
        try {
            new FieldCheckingParser().parse(decodeJsonEscapes(query));
        } catch (RefusedQueryException e) {
            throw new InvalidDataException("Analytics query refused: " + e.getMessage());
        } catch (ParseException | IllegalArgumentException e) {
            // The parser diagnostic describes its grammar: it is kept out of the response.
            log.debug("Analytics query cannot be parsed", e);
            throw new InvalidDataException("Analytics query refused: the query is not valid");
        }
    }

    private static String decodeJsonEscapes(String query) {
        final StringBuilder decoded = new StringBuilder(query.length());
        int i = 0;
        while (i < query.length()) {
            char c = query.charAt(i);
            if (c != '\\' || i + 1 == query.length()) {
                decoded.append(c);
                i++;
                continue;
            }
            char escaped = query.charAt(i + 1);
            switch (escaped) {
                case '"', '\\', '/' -> decoded.append(escaped);
                case 'b' -> decoded.append('\b');
                case 'f' -> decoded.append('\f');
                case 'n' -> decoded.append('\n');
                case 'r' -> decoded.append('\r');
                case 't' -> decoded.append('\t');
                case 'u' -> {
                    if (i + 6 > query.length()) {
                        throw new IllegalArgumentException("incomplete unicode escape");
                    }
                    decoded.append((char) Integer.parseInt(query.substring(i + 2, i + 6), 16));
                    i += 4;
                }
                default -> throw new IllegalArgumentException("invalid escape \\" + escaped);
            }
            i += 2;
        }
        return decoded.toString();
    }

    private static final class FieldCheckingParser extends QueryParser {

        FieldCheckingParser() {
            super(NO_FIELD, new KeywordAnalyzer());
            setAllowLeadingWildcard(true);
        }

        @Override
        protected Query getFieldQuery(String field, String queryText, boolean quoted) throws ParseException {
            requireAllowed(field, queryText, false);
            return super.getFieldQuery(field, queryText, quoted);
        }

        @Override
        protected Query getFieldQuery(String field, String queryText, int slop) throws ParseException {
            requireAllowed(field, queryText, false);
            return super.getFieldQuery(field, queryText, slop);
        }

        @Override
        protected Query getRangeQuery(String field, String part1, String part2, boolean startInclusive, boolean endInclusive)
            throws ParseException {
            requireAllowed(field, null, true);
            return super.getRangeQuery(field, part1, part2, startInclusive, endInclusive);
        }

        @Override
        protected Query getPrefixQuery(String field, String termStr) throws ParseException {
            requireAllowed(field, termStr, true);
            return super.getPrefixQuery(field, termStr);
        }

        @Override
        protected Query getWildcardQuery(String field, String termStr) throws ParseException {
            requireAllowed(field, termStr, true);
            return super.getWildcardQuery(field, termStr);
        }

        @Override
        protected Query getRegexpQuery(String field, String termStr) throws ParseException {
            requireAllowed(field, termStr, true);
            return super.getRegexpQuery(field, termStr);
        }

        @Override
        protected Query getFuzzyQuery(String field, String termStr, float minSimilarity) throws ParseException {
            requireAllowed(field, termStr, true);
            return super.getFuzzyQuery(field, termStr, minSimilarity);
        }

        // A pattern in the value of a field name field is a wildcard field name.
        private static void requireAllowed(String field, String value, boolean valueIsPattern) {
            if (NO_FIELD.equals(field)) {
                throw new RefusedQueryException("every term must name its field");
            }
            requireNotSensitive(field);
            if (FIELD_NAME_FIELDS.contains(field)) {
                if (valueIsPattern) {
                    throw new RefusedQueryException("field names cannot hold wildcards");
                }
                requireNotSensitive(value);
            }
        }

        private static void requireNotSensitive(String field) {
            if (field.indexOf('*') >= 0 || field.indexOf('?') >= 0) {
                throw new RefusedQueryException("field names cannot hold wildcards");
            }
            if (SENSITIVE_FIELDS.contains(field)) {
                throw new RefusedQueryException("field " + field + " cannot be searched");
            }
        }
    }

    // Unchecked, so that the parser lets it through instead of wrapping it with its own diagnostic.
    private static final class RefusedQueryException extends RuntimeException {

        RefusedQueryException(String reason) {
            super(reason);
        }
    }
}
