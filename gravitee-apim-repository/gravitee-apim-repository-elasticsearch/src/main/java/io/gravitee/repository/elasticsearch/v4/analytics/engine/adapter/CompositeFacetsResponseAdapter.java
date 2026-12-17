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

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.MetricName;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.result.FacetBucketResult;
import io.gravitee.repository.analytics.engine.api.result.FacetsResult;
import io.gravitee.repository.analytics.engine.api.result.MetricFacetsResult;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.vertx.core.json.JsonObject;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Accumulates a single search. A parent bucket can span pages, so ranking must wait for the last page. */
public final class CompositeFacetsResponseAdapter extends AbstractResponseAdapter {

    private final FacetsQuery query;
    private final MetricName metric;
    private final boolean includeCount;
    private final boolean includeMax;
    private final Map<String, Bucket> roots = new HashMap<>();

    public CompositeFacetsResponseAdapter(FacetsQuery query) {
        this.query = query;
        var metricQuery = query.metrics().getFirst();
        this.metric = metricQuery.metric();
        this.includeCount = metricQuery.measures().contains(Measure.COUNT);
        this.includeMax = metricQuery.measures().contains(Measure.MAX);
    }

    public JsonObject addPage(SearchResponse response) {
        if (response == null) {
            throw new IllegalStateException("Elasticsearch returned a null response while paginating composite facets");
        }
        if (Boolean.TRUE.equals(response.getTimedOut())) {
            throw new IllegalStateException("Elasticsearch composite facets query timed out");
        }
        var aggregations = response.getAggregations();
        if (aggregations == null || aggregations.isEmpty()) {
            return null;
        }

        var page = aggregations.get(HTTPFacetsQueryAdapter.COMPOSITE_AGG_NAME);
        if (page == null || page.getBuckets() == null) {
            throw new IllegalArgumentException("Missing buckets in HTTP composite facet response");
        }
        for (var tuple : page.getBuckets()) {
            addTuple(tuple);
        }
        var afterKey = page.getAfterKey();
        return afterKey == null || afterKey.isNull() ? null : new JsonObject(afterKey.toString());
    }

    private void addTuple(JsonNode tuple) {
        var key = tuple.required(Keys.KEY);
        var count = documentCount(tuple);
        var maxTimestamp = includeMax ? maxTimestamp(tuple) : null;
        var level = roots;
        for (int i = 0; i < query.facets().size(); i++) {
            var facet = query.facets().get(i);
            var value = key.required(HTTPFacetsQueryAdapter.sourceName(i));
            final String name;
            if (value.isNull() && facet == Facet.USER) {
                name = EndUser.NONE;
            } else if (!value.isValueNode() || value.isNull()) {
                throw new IllegalArgumentException("Invalid HTTP composite facet key at position " + i);
            } else {
                name = AggregationAdapter.facetKey(facet, value);
            }
            var bucket = level.computeIfAbsent(name, Bucket::new);
            bucket.count += count;
            if (maxTimestamp != null) {
                bucket.recordMaxTimestamp(maxTimestamp);
            }
            level = bucket.children;
        }
    }

    private static long documentCount(JsonNode tuple) {
        var count = tuple.required(Keys.DOC_COUNT);
        if (!count.isIntegralNumber() || !count.canConvertToLong() || count.longValue() < 0) {
            throw new IllegalArgumentException("Invalid document count in HTTP composite facet bucket");
        }
        return count.longValue();
    }

    private static Long maxTimestamp(JsonNode tuple) {
        var maxAgg = tuple.get(HTTPFacetsQueryAdapter.MAX_TIMESTAMP_AGG_NAME);
        if (maxAgg == null || !maxAgg.isObject()) {
            throw new IllegalArgumentException("Missing max_timestamp aggregation in HTTP composite facet bucket");
        }
        var value = maxAgg.get(AggregationAdapter.ES_VALUE_PROP);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber() || Double.isNaN(value.doubleValue())) {
            throw new IllegalArgumentException("Invalid max_timestamp value in HTTP composite facet bucket");
        }
        return value.longValue();
    }

    public FacetsResult result() {
        int limit = query.limit() != null && query.limit() > 0 ? query.limit() : roots.size();
        return new FacetsResult(List.of(new MetricFacetsResult(metric, Bucket.ranked(roots, limit, includeCount, includeMax))));
    }

    private static final class Bucket {

        private static final Comparator<Bucket> ORDER = Comparator.comparingLong((Bucket bucket) -> bucket.count)
            .reversed()
            .thenComparing(bucket -> bucket.key);

        private final String key;
        private final Map<String, Bucket> children = new HashMap<>(1);
        private long count;
        private long maxTimestamp = Long.MIN_VALUE;
        private boolean hasMax;

        private Bucket(String key) {
            this.key = key;
        }

        private void recordMaxTimestamp(long timestamp) {
            if (!hasMax || timestamp > maxTimestamp) {
                maxTimestamp = timestamp;
                hasMax = true;
            }
        }

        private static List<FacetBucketResult> ranked(Map<String, Bucket> buckets, int limit, boolean includeCount, boolean includeMax) {
            return buckets
                .values()
                .stream()
                .sorted(ORDER)
                .limit(limit)
                .map(bucket -> bucket.result(includeCount, includeMax))
                .toList();
        }

        private FacetBucketResult result(boolean includeCount, boolean includeMax) {
            if (!children.isEmpty()) {
                return FacetBucketResult.ofBuckets(key, ranked(children, children.size(), includeCount, includeMax));
            }
            if (includeCount && !includeMax) {
                return FacetBucketResult.ofMeasures(key, Map.of(Measure.COUNT, (double) count));
            }
            if (includeCount && hasMax) {
                return FacetBucketResult.ofMeasures(key, Map.of(Measure.COUNT, (double) count, Measure.MAX, (double) maxTimestamp));
            }
            if (!includeCount && includeMax && hasMax) {
                return FacetBucketResult.ofMeasures(key, Map.of(Measure.MAX, (double) maxTimestamp));
            }
            var measures = new HashMap<Measure, Number>();
            if (includeCount) {
                measures.put(Measure.COUNT, (double) count);
            }
            if (includeMax) {
                measures.put(Measure.MAX, null);
            }
            return FacetBucketResult.ofMeasures(key, measures);
        }
    }
}
