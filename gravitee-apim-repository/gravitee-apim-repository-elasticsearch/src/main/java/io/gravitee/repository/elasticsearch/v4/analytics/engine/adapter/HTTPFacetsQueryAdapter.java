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
package io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter;

import static io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.MessageFacetExtractor.REQUEST_ID_AGG_NAME;

import io.gravitee.repository.analytics.engine.api.metric.AdditionalMetric;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.metric.MetricName;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetName;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery.Sort;
import io.gravitee.repository.analytics.engine.api.query.NumberRange;
import io.gravitee.repository.analytics.engine.api.query.Query;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Aggs;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Tokens;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.api.FieldResolver;
import io.gravitee.repository.elasticsearch.v4.shared.ConnectionPhaseClause;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Set;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class HTTPFacetsQueryAdapter {

    static final String COMPOSITE_AGG_NAME = "facets";
    static final String MAX_TIMESTAMP_AGG_NAME = "max_timestamp";
    private static final int DEFAULT_TERMS_SIZE = 10;
    private static final Set<Set<Measure>> COMPOSITE_MEASURES = Set.of(
        Set.of(Measure.COUNT),
        Set.of(Measure.COUNT, Measure.MAX),
        Set.of(Measure.MAX)
    );

    private final FieldResolver fieldResolver = new HTTPFieldResolver();

    private final FilterAdapter filterAdapter = new FilterAdapter(fieldResolver);

    private final BoolQueryAdapter boolAdapter = new BoolQueryAdapter(filterAdapter);

    private final HTTPMeasuresQueryAdapter measuresAdapter = new HTTPMeasuresQueryAdapter();

    public String adapt(FacetsQuery query) {
        return json(query, boolAdapter.adaptForHTTP(query), true).toString();
    }

    public boolean supportsCompositeFacets(FacetsQuery query) {
        return supportsCompositeForMetric(query, Metric.HTTP_REQUESTS);
    }

    public boolean supportsCompositeEdgeFacets(FacetsQuery query) {
        return supportsCompositeForMetric(query, Metric.EDGE_DETECTION_COUNT);
    }

    private boolean supportsCompositeForMetric(FacetsQuery query, Metric expectedMetric) {
        if (
            query.facets() == null ||
            query.facets().size() < 2 ||
            query.facets().contains(Facet.HTTP_STATUS_CODE_GROUP) ||
            (query.ranges() != null && !query.ranges().isEmpty()) ||
            (query.limit() != null && query.limit() <= DEFAULT_TERMS_SIZE) ||
            query.metrics() == null ||
            query.metrics().size() != 1
        ) {
            return false;
        }
        var metric = query.metrics().getFirst();
        if (metric.metric() != expectedMetric || !COMPOSITE_MEASURES.contains(metric.measures())) {
            return false;
        }
        if (metric.sorts() == null || metric.sorts().isEmpty()) {
            return true;
        }
        return metric.measures().contains(Measure.COUNT) && metric.sorts().equals(List.of(new Sort(Measure.COUNT, Sort.Order.DESC)));
    }

    public String adaptComposite(FacetsQuery query, JsonObject afterKey, int pageSize) {
        return adaptComposite(query, boolAdapter.adaptForHTTP(query), afterKey, pageSize, false);
    }

    public String adaptCompositeEdge(FacetsQuery query, JsonObject afterKey, int pageSize) {
        return adaptComposite(query, boolAdapter.adaptForEdge(query), afterKey, pageSize, true);
    }

    private String adaptComposite(FacetsQuery query, JsonObject boolQuery, JsonObject afterKey, int pageSize, boolean applyCarryingFilter) {
        var sources = new JsonArray();
        for (var facet : query.facets()) {
            var terms = JsonObject.of(Tokens.FIELD, fieldResolver.fromFacet(facet));
            if (facet == Facet.USER) {
                terms.put("missing_bucket", true);
            }
            sources.add(JsonObject.of(sourceName(sources.size()), JsonObject.of(Tokens.TERMS, terms)));
        }

        // doc_count replaces the count aggregation, so its filters must apply to the search itself.
        var filters = boolQuery.getJsonObject(Keys.BOOL).getJsonArray(Keys.FILTER);
        filters.add(ConnectionPhaseClause.notEnd());
        var metric = query.metrics().getFirst();
        if (applyCarryingFilter) {
            measuresAdapter.carrying(metric.metric()).ifPresent(filters::add);
        }
        var metricFilters = metric.filters();
        if (metricFilters != null && !metricFilters.isEmpty()) {
            filters.add(filterAdapter.adaptMetricFilters(metricFilters));
        }

        var compositeAgg = composite(sources, afterKey, pageSize);
        if (metric.measures().contains(Measure.MAX)) {
            compositeAgg.put(
                Keys.AGGS,
                JsonObject.of(MAX_TIMESTAMP_AGG_NAME, JsonObject.of(Aggs.MAX, JsonObject.of(Tokens.FIELD, maxField(metric.metric()))))
            );
        }

        return json().put(Keys.SIZE, 0).put(Keys.QUERY, boolQuery).put(Keys.AGGS, JsonObject.of(COMPOSITE_AGG_NAME, compositeAgg)).encode();
    }

    private String maxField(MetricName metric) {
        return metric == Metric.EDGE_DETECTION_COUNT ? Keys.TIMESTAMP : fieldResolver.fromMetric(metric);
    }

    static String sourceName(int index) {
        return "f_" + index;
    }

    public String adaptEdge(FacetsQuery query) {
        return json(query, boolAdapter.adaptForEdge(query), false).toString();
    }

    private JsonObject json(FacetsQuery query, JsonObject boolQuery, boolean applyHttpMetricScope) {
        return new JsonObject()
            .put("size", 0)
            .put("query", boolQuery)
            .put("aggs", adaptFacets(applyHttpMetricScope ? query : null, query.metrics(), query.facets(), query.limit(), query.ranges()));
    }

    public JsonObject adaptFacets(List<MetricMeasuresQuery> metrics, List<FacetName> queryFacets, Integer limit, List<NumberRange> ranges) {
        return adaptFacets(null, metrics, queryFacets, limit, ranges);
    }

    public JsonObject adaptFacets(
        Query query,
        List<MetricMeasuresQuery> metrics,
        List<FacetName> queryFacets,
        Integer limit,
        List<NumberRange> ranges
    ) {
        var aggs = new JsonObject();
        for (var metric : metrics) {
            aggs.mergeIn(adaptFacets(query, metric, queryFacets, limit, ranges));
        }
        return aggs;
    }

    /**
     * The facets of a metric hold only the documents carrying its value, unwrapped by
     * {@link AuthzScopedFacetAggregation#unwrap}, when a bucket without one would read no value and rank first: always
     * for an additional metric, for a built-in when its buckets are ranked by an average, a bound or a percentile.
     * Elasticsearch orders that missing value as +Infinity for a minimum, -Infinity for a maximum and NaN, above any
     * number, for an average, so it would fill the limit. Ranked by a count or a sum, a built-in keeps the buckets of
     * every request, unless the metric has a scope: its facets then hold and rank only the requests it counts. A facets
     * search builds one aggregation tree per metric, so the scope reaches no other metric's buckets.
     */
    public JsonObject adaptFacets(MetricMeasuresQuery metric, List<FacetName> queryFacets, Integer limit, List<NumberRange> ranges) {
        return adaptFacets(null, metric, queryFacets, limit, ranges);
    }

    public JsonObject adaptFacets(
        Query query,
        MetricMeasuresQuery metric,
        List<FacetName> queryFacets,
        Integer limit,
        List<NumberRange> ranges
    ) {
        var facets = facetTree(metric, queryFacets, limit, ranges);
        if (facets.isEmpty()) {
            return facets;
        }
        var scopeFilters = new JsonArray();
        if (restrictedToTheDocumentsItReads(metric)) {
            measuresAdapter.carrying(metric.metric()).ifPresent(scopeFilters::add);
        }
        filterAdapter.metricHttpEntrypointScope(query, metric).ifPresent(scopeFilters::add);
        if (scopeFilters.isEmpty()) {
            return facets;
        }
        var scopeFilter = scopeFilters.size() == 1
            ? scopeFilters.getJsonObject(0)
            : json().put(Keys.BOOL, json().put(Keys.FILTER, scopeFilters));
        return json().put(
            AuthzMeasuresQueryAdapter.scopeAggName(metric.metric()),
            json().put(Keys.FILTER, scopeFilter).put(Keys.AGGS, facets)
        );
    }

    private boolean restrictedToTheDocumentsItReads(MetricMeasuresQuery metric) {
        return (
            metric.metric() instanceof AdditionalMetric ||
            AggregationAdapter.rankedByAMeasureReadingNoValueWhenEmpty(metric) ||
            measuresAdapter.scope(metric.metric()).isPresent()
        );
    }

    private JsonObject facetTree(MetricMeasuresQuery metric, List<FacetName> queryFacets, Integer limit, List<NumberRange> ranges) {
        var aggs = new JsonObject();

        if (queryFacets.isEmpty()) {
            return aggs;
        }

        var facet = queryFacets.getFirst();
        var isLast = queryFacets.size() == 1;
        var aggName = AggregationAdapter.adaptName(metric.metric(), facet);

        aggs.put(aggName, adaptFacet(metric, facet, limit, ranges, isLast));

        if (isLast) {
            aggs.getJsonObject(aggName).put("aggs", measuresAdapter.adaptMetrics(List.of(metric)));
        } else {
            var remainingFacets = queryFacets.subList(1, queryFacets.size());
            aggs.getJsonObject(aggName).put("aggs", facetTree(metric, remainingFacets, limit, ranges));
        }

        return aggs;
    }

    public String adaptRequestIDsQuery(Query query, JsonObject afterKey) {
        var queryObj = new JsonObject().put("size", 0).put("query", boolAdapter.adaptForMessage(query));

        var aggs = new JsonObject();
        aggs.put(REQUEST_ID_AGG_NAME, buildCompositeRequestIDAggregation(afterKey));
        queryObj.put("aggs", aggs);

        return queryObj.toString();
    }

    JsonObject buildCompositeRequestIDAggregation(JsonObject afterKey) {
        var source = JsonObject.of("request-id", JsonObject.of(Tokens.TERMS, JsonObject.of(Tokens.FIELD, "request-id")));
        return composite(JsonArray.of(source), afterKey, 10_000);
    }

    private static JsonObject composite(JsonArray sources, JsonObject afterKey, int pageSize) {
        var composite = JsonObject.of(Keys.SIZE, pageSize, Aggs.SOURCES, sources);
        if (afterKey != null && !afterKey.isEmpty()) {
            composite.put(Aggs.AFTER, afterKey);
        }
        return JsonObject.of(Aggs.COMPOSITE, composite);
    }

    private JsonObject adaptFacet(MetricMeasuresQuery metric, FacetName facet, Integer limit, List<NumberRange> ranges, boolean last) {
        var rangeAggregation = resolveRangeAggregation(facet, ranges, last);
        if (rangeAggregation != null) {
            return rangeAggregation;
        }
        if (last) {
            return toTermsLeaf(facet, metric, limit);
        }
        return json().put("terms", toTerms(facet));
    }

    /**
     * Range aggregations depend on the facet semantics, not on whether the facet is the last
     * {@code by} dimension. {@code HTTP_STATUS_CODE_GROUP} must always bucket on status-code ranges
     * so a follow-up {@code HTTP_STATUS} facet can drill down within each group.
     */
    private JsonObject resolveRangeAggregation(FacetName facet, List<NumberRange> ranges, boolean last) {
        if (facet == Facet.HTTP_STATUS_CODE_GROUP) {
            return toRangeLeaf(Facet.HTTP_STATUS, NumberRange.forStatusCodeGroup());
        }
        if (last && ranges != null && !ranges.isEmpty()) {
            return toRangeLeaf(facet, ranges);
        }
        return null;
    }

    private JsonObject toRangeLeaf(FacetName facet, List<NumberRange> ranges) {
        var range = json().put("field", fieldResolver.fromFacet(facet));
        var queryRanges = range.put("ranges", new JsonArray()).getJsonArray("ranges");
        for (var rangeQuery : ranges) {
            queryRanges.add(toQueryRange(facet, rangeQuery));
        }
        return json().put("range", range);
    }

    private JsonObject toQueryRange(FacetName facet, NumberRange range) {
        var key = range.from() + "-" + range.to();
        // ES range aggregation `to` is exclusive; move it past the upper bound so the bound is included
        return json().put("key", key).put("from", range.from()).put("to", exclusiveUpperBound(facet, range.to()));
    }

    private static Number exclusiveUpperBound(FacetName facet, Number to) {
        if (facet instanceof AdditionalMetricField field && field.valueType() == AdditionalMetricField.ValueType.DOUBLE) {
            return Math.nextUp(to.doubleValue());
        }
        return to.longValue() + 1;
    }

    private JsonObject toTermsLeaf(FacetName facet, MetricMeasuresQuery metric, Integer limit) {
        var terms = toTerms(facet);
        if (limit != null) {
            terms.put("size", limit);
        }

        if (metric.sorts() != null && !metric.sorts().isEmpty()) {
            var order = json();
            terms.put("order", order);
            for (var sort : metric.sorts()) {
                order.put(HTTPMeasuresQueryAdapter.orderPath(metric.metric(), sort.measure()), sort.order().name().toLowerCase());
            }
        }

        return json().put("terms", terms);
    }

    private JsonObject toTerms(FacetName facet) {
        var terms = json().put("field", fieldResolver.fromFacet(facet));
        if (facet == Facet.USER) {
            terms.put("missing", EndUser.NONE);
        }
        return terms;
    }

    private JsonObject json() {
        return new JsonObject();
    }
}
