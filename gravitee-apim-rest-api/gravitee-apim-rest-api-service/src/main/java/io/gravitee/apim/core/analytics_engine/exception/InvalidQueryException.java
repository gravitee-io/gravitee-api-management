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
package io.gravitee.apim.core.analytics_engine.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class InvalidQueryException extends ValidationDomainException {

    public InvalidQueryException(String message) {
        super(message);
    }

    public InvalidQueryException(String message, String technicalCode) {
        super(message, technicalCode);
    }

    public static InvalidQueryException forMaximumFacetsExceeded(int allowed, int actual) {
        return new InvalidQueryException("Cannot query for more than " + allowed + " facets, got " + actual);
    }

    public static InvalidQueryException forEmptyFacets() {
        return new InvalidQueryException("Query must provide at least one facet in the by clause");
    }

    public static InvalidQueryException forZeroOrNegativeInterval(Long interval) {
        return new InvalidQueryException("Negative or zero intervals cannot be used in a time series query");
    }

    public static InvalidQueryException forInvalidSort(String measure) {
        return new InvalidQueryException("Trying to sort by " + measure + " but it has not been queried");
    }

    public static InvalidQueryException forIncompatibleFacet(String facet, String metric) {
        return new InvalidQueryException("Facet " + facet + " is not supported for metric " + metric);
    }

    public static InvalidQueryException forForbiddenRanges(String facet) {
        return new InvalidQueryException("Facet " + facet + " does not support ranging");
    }

    public static InvalidQueryException forOpenRange(String facet) {
        return new InvalidQueryException("Facet " + facet + " is grouped by ranges that each need a lower and an upper bound");
    }

    public static InvalidQueryException forUngroupableFacet(String facet) {
        return new InvalidQueryException("Facet " + facet + " cannot group results: its values are shown in log details only");
    }

    public static InvalidQueryException forRangesOnlyFacet(String facet) {
        return new InvalidQueryException("Facet " + facet + " groups by ranges only: give its ranges and make it the last facet");
    }

    public static InvalidQueryException forInvalidTimeRangeBounds() {
        return new InvalidQueryException("Time range upper bound must be greater than lower bound");
    }

    public static InvalidQueryException forInvalidMeasure(String metric, String measure) {
        return new InvalidQueryException("Measure " + measure + " is not supported for metric " + metric);
    }

    public static InvalidQueryException forNotAMetric(String metric, String valueType) {
        return new InvalidQueryException(
            "'" + metric + "' is not a metric: it holds " + valueType + " values, not numbers",
            "analytics.metric.not_a_metric"
        );
    }

    public static InvalidQueryException forNullFilterValue(String filterName) {
        return new InvalidQueryException("Filter '" + filterName + "' requires a non-null value");
    }

    public static InvalidQueryException forUnexpectedFilterValue(String filterName, String operator) {
        return new InvalidQueryException(
            "Operator '" + operator + "' on filter '" + filterName + "' takes no value",
            "analytics.filter.invalid_arity"
        );
    }

    public static InvalidQueryException forUnsupportedAnalyticsFilter(String filterName) {
        return new InvalidQueryException(
            "Filter '" + filterName + "' is not supported for analytics queries",
            "analytics.filter.unsupported"
        );
    }

    public static InvalidQueryException forUnsupportedAnalyticsOperator(String operator, String filterName) {
        return new InvalidQueryException(
            "Operator '" + operator + "' is not supported for analytics queries on filter '" + filterName + "'",
            "analytics.filter.unsupported"
        );
    }

    /**
     * Gamma's refusal reuses this one, so the Console and Gamma read one message and technical code.
     *
     * @param filterName the end-user field the request named: {@code USER} or {@code NATIVE_PRINCIPAL}
     */
    public static InvalidQueryException forEndUserNotDisplayed(String filterName) {
        return new InvalidQueryException(
            "Filter '" + filterName + "' needs the organization setting 'logging.user.displayed'",
            "observability.filter.end_user_not_displayed"
        );
    }

    /**
     * A dashboard saved with a widget naming the end user: the same technical code as {@link #forEndUserNotDisplayed},
     * with what to do about it. A dashboard read while the end user is hidden carries its end-user conditions without
     * their value, so saving it back unchanged lands here too.
     */
    public static InvalidQueryException forDashboardNamingHiddenEndUser(String filterName) {
        return new InvalidQueryException(
            "Dashboard widgets name the end user (" +
                filterName +
                ") while the organization setting 'logging.user.displayed' is off: remove them or enable the setting",
            "observability.filter.end_user_not_displayed"
        );
    }

    public static InvalidQueryException forUnknownAPIType(String apiType) {
        return new InvalidQueryException("Unknown API type '" + apiType + "'", "analytics.filter.invalidValue");
    }
}
