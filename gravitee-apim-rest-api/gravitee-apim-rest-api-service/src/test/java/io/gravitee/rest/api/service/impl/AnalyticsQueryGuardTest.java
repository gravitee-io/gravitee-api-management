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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The legacy analytics {@code query} reaches Elasticsearch as a {@code query_string}. It is written as the Console and the Portal send
 * it: already escaped for JSON ({@code \"} for a quote, {@code \\/} for an escaped slash).
 */
class AnalyticsQueryGuardTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
        strings = {
            "status:[500 TO 599]",
            "(api:\\\"api-1\\\" OR api:\\\"api-2\\\") AND (status:\\\"200\\\")",
            "(path:\\\"\\\\/products\\\\/42\\\")",
            "(uri:\\\"\\\\/v1\\\\/users*\\\")",
            "application:app-1 AND NOT status:404",
            "response-time:[100 TO *] AND host:api.example.com",
            "_exists_:custom.tenant-id",
        }
    )
    void should_accept_the_queries_the_console_sends(String query) {
        assertThatCode(() -> AnalyticsQueryGuard.requireSearchableQuery(query)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "security-token:abc",
            "security-token:abc*",
            "status:200 AND security-token:[a TO b]",
            "security\\\\-token:abc",
            "securit\\u0079-token:abc",
            "_exists_:security-token",
            "_field_names:security-token",
            "(status:200 OR security-token:/ab.*/)",
        }
    )
    void should_refuse_a_query_on_the_security_token(String query) {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireSearchableQuery(query)).isInstanceOf(InvalidDataException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "securi*:abc", "*:abc", "secur?ty-token:abc", "_exists_:securi*", "_field_names:securi*" })
    void should_refuse_a_wildcard_field_name(String query) {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireSearchableQuery(query)).isInstanceOf(InvalidDataException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "abc", "abc*", "\\\"a phrase\\\"", "status:200 AND abc" })
    void should_refuse_a_term_without_a_field_as_it_searches_every_field(String query) {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireSearchableQuery(query))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Analytics query refused: every term must name its field");
    }

    @ParameterizedTest
    @ValueSource(strings = { "status:[200 TO", "status:\\uZZZZ", "status:\\u00", "status:\\x41", "status:(200" })
    void should_refuse_a_query_it_cannot_read_without_echoing_the_parser_diagnostic(String query) {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireSearchableQuery(query))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Analytics query refused: the query is not valid");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "application", "response-time", "custom.tenant-id" })
    void should_accept_a_field_to_aggregate_or_sort_on(String field) {
        assertThatCode(() -> AnalyticsQueryGuard.requireQueryableField(field)).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_to_aggregate_or_sort_on_the_security_token() {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireQueryableField("security-token"))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Field security-token cannot be used");
    }

    @Test
    void should_give_the_reason_of_a_refusal() {
        assertThatThrownBy(() -> AnalyticsQueryGuard.requireSearchableQuery("status:200 AND security-token:abc"))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Analytics query refused: field security-token cannot be searched");
    }
}
