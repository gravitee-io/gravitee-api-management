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
package io.gravitee.repository.elasticsearch.v4.log.adapter.decision;

import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Aggs.SORT;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.BOOL;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.FILTER;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.QUERY;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.SIZE;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.TRACK_TOTAL_HITS;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.GTE;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.LTE;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.RANGE;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.TERM;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Sort.DESC;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Tokens.TERMS;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.utils.WildcardValues;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Decisions of one kind, newest first: the kind is a value of the query, so every kind is searched the same way.
 *
 * @author GraviteeSource Team
 */
public final class SearchDecisionLogsQueryAdapter {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FROM = "from";
    private static final String ORDER = "order";
    private static final String ASC = "asc";
    private static final String UNMAPPED_TYPE = "unmapped_type";
    private static final String KEYWORD = "keyword";
    private static final String DATE = "date";
    private static final String NESTED = "nested";
    private static final String PATH = "path";
    private static final String IGNORE_UNMAPPED = "ignore_unmapped";
    private static final String PREFIX = "prefix";
    private static final String WILDCARD = "wildcard";
    private static final String VALUE = "value";
    private static final String CASE_INSENSITIVE = "case_insensitive";
    private static final String SHOULD = "should";
    private static final String MINIMUM_SHOULD_MATCH = "minimum_should_match";

    private SearchDecisionLogsQueryAdapter() {}

    /**
     * @param maxResultWindow the configured {@code max_result_window}: a page reaching past it is refused here rather than
     *     by Elasticsearch, so the caller gets an error naming the page instead of a failed search.
     * @throws IllegalArgumentException when the page reaches past the window.
     */
    public static String adapt(QueryContext queryContext, DecisionLogQuery query, int maxResultWindow) {
        long from = (long) (query.getPage() - 1) * query.getSize();
        if (from + query.getSize() > maxResultWindow) {
            throw new IllegalArgumentException(
                "Page %d of %d goes past the %d decisions a search serves. Narrow the search instead.".formatted(
                    query.getPage(),
                    query.getSize(),
                    maxResultWindow
                )
            );
        }
        ArrayNode filters = MAPPER.createArrayNode();
        addTerm(filters, DecisionLogFields.ORG_ID, queryContext.getOrgId());
        addTerm(filters, DecisionLogFields.ENV_ID, queryContext.getEnvId());
        addTerm(filters, DecisionLogFields.DECISION_POINT_TYPE, query.getDecisionPointType());
        addTerms(filters, DecisionLogFields.API_ID, query.getApiIds());
        addTermsIfAny(filters, DecisionLogFields.PHASE, query.getPhases());
        addTermsIfAny(filters, DecisionLogFields.DECISION_POINT_ID, query.getDecisionPointIds());
        addTermsIfAny(filters, DecisionLogFields.OUTCOME, query.getOutcomes());
        addTermsIfAny(filters, DecisionLogFields.VERDICT, query.getVerdicts());
        addTermsIfAny(filters, DecisionLogFields.REASONS, query.getReasons());
        addTermsIfAny(filters, DecisionLogFields.REQUEST_ID, query.getRequestIds());
        addTermsIfAny(filters, DecisionLogFields.CONVERSATION_ID, query.getConversationIds());
        addMatchedRuleIfAny(filters, query.getMatchedRuleIds(), query.getMatchedRuleEffects());
        addMatchedRuleNamesIfAny(filters, query.getMatchedRuleNames(), query.getMatchedRuleNamePrefixes());
        addTermsIfAny(filters, DecisionLogFields.DECISION_POINT_VERSION, query.getDecisionPointVersions());
        addTermsIfAny(filters, DecisionLogFields.CHECKPOINT, query.getCheckpoints());
        addTermsIfAny(filters, DecisionLogFields.CALLER, query.getCallers());
        addTermsIfAny(filters, DecisionLogFields.ACTION, query.getActions());
        addTermsIfAny(filters, DecisionLogFields.STATUS, query.getStatuses());
        addTermsIfAny(filters, DecisionLogFields.INDETERMINATE_CAUSE, query.getIndeterminateCauses());
        addTermsIfAny(filters, DecisionLogFields.ERROR_TYPE, query.getErrorTypes());
        addEntityRefsIfAny(filters, DecisionLogFields.SUBJECT_TYPE, DecisionLogFields.SUBJECT_ID, query.getSubjects());
        addEntityRefsIfAny(filters, DecisionLogFields.RESOURCE_TYPE, DecisionLogFields.RESOURCE_ID, query.getResources());
        addReasonContainingIfAny(filters, query.getReasonContains());
        addTextIfAny(filters, query.getText(), query.getTextApiIds());

        if (query.getFrom() != null || query.getTo() != null) {
            ObjectNode bounds = MAPPER.createObjectNode();
            if (query.getFrom() != null) {
                bounds.put(GTE, query.getFrom());
            }
            if (query.getTo() != null) {
                bounds.put(LTE, query.getTo());
            }
            filters.add(MAPPER.createObjectNode().set(RANGE, MAPPER.createObjectNode().set(DecisionLogFields.TIMESTAMP, bounds)));
        }

        ObjectNode root = MAPPER.createObjectNode();
        root.set(QUERY, MAPPER.createObjectNode().set(BOOL, MAPPER.createObjectNode().set(FILTER, filters)));
        root.put(FROM, from);
        root.put(SIZE, query.getSize());
        // The total is capped at the window anyway: counting past it would only cost.
        root.put(TRACK_TOTAL_HITS, maxResultWindow);
        // event-id breaks ties: decisions of one call can share a millisecond, and ordering within a tie is not stable
        // across shards, so paging without it repeats and skips rows.
        root.set(
            SORT,
            MAPPER.createArrayNode()
                .add(
                    MAPPER.createObjectNode().set(
                        DecisionLogFields.TIMESTAMP,
                        MAPPER.createObjectNode().put(ORDER, DESC).put(UNMAPPED_TYPE, DATE)
                    )
                )
                .add(
                    MAPPER.createObjectNode().set(
                        DecisionLogFields.EVENT_ID,
                        MAPPER.createObjectNode().put(ORDER, ASC).put(UNMAPPED_TYPE, KEYWORD)
                    )
                )
        );
        return root.toString();
    }

    /** The id and the effect must hold on the same rule, which only one nested clause ensures. */
    private static void addMatchedRuleIfAny(ArrayNode filters, Set<String> ids, Set<String> effects) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ArrayNode onTheRule = MAPPER.createArrayNode();
        addTerms(onTheRule, DecisionLogFields.MATCHED_RULES + "." + DecisionLogFields.MATCHED_RULE_ID, ids);
        addTermsIfAny(onTheRule, DecisionLogFields.MATCHED_RULES + "." + DecisionLogFields.MATCHED_RULE_EFFECT, effects);
        filters.add(nested(MAPPER.createObjectNode().set(BOOL, MAPPER.createObjectNode().set(FILTER, onTheRule))));
    }

    /** A rule named exactly, or by the start of its name. Matched rules are nested documents, reached through the wrapper. */
    private static void addMatchedRuleNamesIfAny(ArrayNode filters, Set<String> names, Set<String> prefixes) {
        boolean anyName = names != null && !names.isEmpty();
        boolean anyPrefix = prefixes != null && !prefixes.isEmpty();
        if (!anyName && !anyPrefix) {
            return;
        }
        var field = DecisionLogFields.MATCHED_RULES + "." + DecisionLogFields.MATCHED_RULE_NAME;
        ArrayNode should = MAPPER.createArrayNode();
        if (anyName) {
            addTerms(should, field, names);
        }
        if (anyPrefix) {
            prefixes.forEach(prefix -> should.add(MAPPER.createObjectNode().set(PREFIX, MAPPER.createObjectNode().put(field, prefix))));
        }
        filters.add(nested(anyOf(should)));
    }

    /** Any of the references: ids of any type are one terms clause, the others each hold on the same decision. */
    private static void addEntityRefsIfAny(ArrayNode filters, String typeField, String idField, Set<DecisionLogQuery.EntityRef> refs) {
        if (refs == null || refs.isEmpty()) {
            return;
        }
        var bareIds = new ArrayList<String>();
        ArrayNode should = MAPPER.createArrayNode();
        for (var ref : refs) {
            if (isBlank(ref.type())) {
                bareIds.add(ref.id());
            } else if (isBlank(ref.id())) {
                addTerm(should, typeField, ref.type());
            } else {
                ArrayNode both = MAPPER.createArrayNode();
                addTerm(both, typeField, ref.type());
                addTerm(both, idField, ref.id());
                should.add(MAPPER.createObjectNode().set(BOOL, MAPPER.createObjectNode().set(FILTER, both)));
            }
        }
        if (!bareIds.isEmpty()) {
            addTerms(should, idField, new LinkedHashSet<>(bareIds));
        }
        filters.add(should.size() == 1 ? should.get(0) : anyOf(should));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Reasons are sentences, filtered on a fragment. The fragment is escaped: an unescaped {@code *} or {@code ?} would turn
     * the filter into no filter at all.
     */
    private static void addReasonContainingIfAny(ArrayNode filters, String needle) {
        if (needle == null || needle.isBlank()) {
            return;
        }
        filters.add(wildcard(DecisionLogFields.REASONS, WildcardValues.containing(needle.trim())));
    }

    /**
     * Any of the request, a reason, a rule name or an api matching is enough. The request id is matched on its start: it is
     * one value per call, and a fragment anywhere in it would walk every term of the index.
     */
    private static void addTextIfAny(ArrayNode filters, String text, Set<String> textApiIds) {
        if (text == null || text.isBlank()) {
            return;
        }
        var trimmed = text.trim();
        var fragment = WildcardValues.containing(trimmed);
        ArrayNode should = MAPPER.createArrayNode();
        ObjectNode prefix = MAPPER.createObjectNode();
        prefix.put(VALUE, trimmed);
        prefix.put(CASE_INSENSITIVE, true);
        should.add(MAPPER.createObjectNode().set(PREFIX, MAPPER.createObjectNode().set(DecisionLogFields.REQUEST_ID, prefix)));
        should.add(wildcard(DecisionLogFields.REASONS, fragment));
        should.add(nested(wildcard(DecisionLogFields.MATCHED_RULES + "." + DecisionLogFields.MATCHED_RULE_NAME, fragment)));
        if (textApiIds != null && !textApiIds.isEmpty()) {
            addTerms(should, DecisionLogFields.API_ID, textApiIds);
        }
        filters.add(anyOf(should));
    }

    private static ObjectNode wildcard(String field, String pattern) {
        ObjectNode wildcard = MAPPER.createObjectNode();
        wildcard.put(VALUE, pattern);
        wildcard.put(CASE_INSENSITIVE, true);
        return MAPPER.createObjectNode().set(WILDCARD, MAPPER.createObjectNode().set(field, wildcard));
    }

    private static ObjectNode anyOf(ArrayNode should) {
        ObjectNode bool = MAPPER.createObjectNode();
        bool.set(SHOULD, should);
        bool.put(MINIMUM_SHOULD_MATCH, 1);
        return MAPPER.createObjectNode().set(BOOL, bool);
    }

    /** {@code ignore_unmapped} keeps an index without the nested mapping from failing the whole query. */
    private static ObjectNode nested(ObjectNode query) {
        ObjectNode nested = MAPPER.createObjectNode();
        nested.put(PATH, DecisionLogFields.MATCHED_RULES);
        nested.put(IGNORE_UNMAPPED, true);
        nested.set(QUERY, query);
        return MAPPER.createObjectNode().set(NESTED, nested);
    }

    /** Omitted entirely when nothing is selected: an empty terms clause matches no document. */
    private static void addTermsIfAny(ArrayNode filters, String field, Set<String> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        addTerms(filters, field, values);
    }

    private static void addTerm(ArrayNode filters, String field, String value) {
        filters.add(MAPPER.createObjectNode().set(TERM, MAPPER.createObjectNode().put(field, value)));
    }

    private static void addTerms(ArrayNode filters, String field, Set<String> values) {
        ArrayNode node = MAPPER.createArrayNode();
        values.forEach(node::add);
        filters.add(MAPPER.createObjectNode().set(TERMS, MAPPER.createObjectNode().set(field, node)));
    }
}
