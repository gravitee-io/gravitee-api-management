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

public final class ElasticsearchDsl {

    private ElasticsearchDsl() {}

    // Top-level keys and shared structural fields
    public static final class Keys {

        public static final String QUERY = "query";
        public static final String BOOL = "bool";
        public static final String FILTER = "filter";
        public static final String AGGS = "aggs";
        public static final String FROM = "from";
        public static final String SIZE = "size";
        public static final String TRACK_TOTAL_HITS = "track_total_hits";
        public static final String TIMESTAMP = "@timestamp";
        public static final String KEY = "key";
        public static final String DOC_COUNT = "doc_count";
        public static final String SOURCE = "_source";

        private Keys() {}
    }

    // Shared tokens used in both query and aggs sections
    public static final class Tokens {

        public static final String FIELD = "field";
        public static final String TERMS = "terms";

        private Tokens() {}
    }

    // Query operators (only unique to query)
    public static final class Query {

        public static final String TERM = "term";
        public static final String PREFIX = "prefix";
        public static final String VALUE = "value";
        public static final String CASE_INSENSITIVE = "case_insensitive";
        public static final String RANGE = "range";
        public static final String GTE = "gte";
        public static final String LTE = "lte";
        public static final String LT = "lt";
        public static final String EXISTS = "exists";
        public static final String MUST_NOT = "must_not";
        public static final String SHOULD = "should";
        public static final String MINIMUM_SHOULD_MATCH = "minimum_should_match";

        private Query() {}
    }

    // Aggregation keywords (only unique to aggs)
    public static final class Aggs {

        public static final String SORT = "sort";
        public static final String DATE_HISTOGRAM = "date_histogram";
        public static final String FIXED_INTERVAL = "fixed_interval";
        public static final String MIN_DOC_COUNT = "min_doc_count";
        public static final String EXTENDED_BOUNDS = "extended_bounds";
        public static final String MIN = "min";
        public static final String MAX = "max";
        public static final String SUM = "sum";
        public static final String AVG = "avg";
        public static final String VALUE_COUNT = "value_count";
        public static final String PERCENTILES = "percentiles";
        public static final String PERCENTS = "percents";
        public static final String TOP_HITS = "top_hits";
        public static final String ORDER = "order";
        public static final String SCRIPT = "script";
        public static final String SCRIPT_SOURCE = "source";
        public static final String CARDINALITY = "cardinality";
        public static final String PRECISION_THRESHOLD = "precision_threshold";

        private Aggs() {}
    }

    // Sort keywords
    public static final class Sort {

        public static final String DESC = "desc";
        public static final String UNMAPPED_TYPE = "unmapped_type";

        private Sort() {}
    }

    // Explicit bucket limits, where the Elasticsearch default would silently truncate
    public static final class Limits {

        /**
         * Bucket size for aggregations breaking down a metric per entrypoint — {@code entrypoint-id}
         * on the metrics index, {@code connector-id} on the message metrics one. Entrypoint ids come
         * from a bounded set of plugins, so this is well above any realistic value, but it has to
         * be explicit: the Elasticsearch default is 10 buckets. Every per-entrypoint aggregation
         * feeding the API Traffic page has to use the same size, otherwise the page shows blocks
         * truncated at different points.
         */
        public static final int ENTRYPOINT_BUCKETS = 100;

        /**
         * The highest {@code precision_threshold} that has an effect on a {@code cardinality} aggregation, since
         * Elasticsearch caps higher values to it: the distinct count is near-exact below it, where the default (3000)
         * drifts sooner.
         */
        public static final int MAX_CARDINALITY_PRECISION = 40000;

        private Limits() {}
    }

    // Stable application names (prefixes/suffixes)
    public static final class Names {

        public static final String LATEST_PREFIX = "latest_";
        public static final String PER_INTERVAL = "per_interval";
        public static final String MILLISECONDS = "ms";
        public static final String TOTAL_PREFIX = "total_";
        public static final String FILTERED_PREFIX = "filtered_";

        private Names() {}
    }
}
