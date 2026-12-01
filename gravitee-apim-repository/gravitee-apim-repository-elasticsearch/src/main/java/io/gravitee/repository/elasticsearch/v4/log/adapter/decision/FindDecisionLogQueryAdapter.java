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
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.TERM;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Sort.DESC;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;

/**
 * One decision of a kind, by the id of its event, within the api it was taken on and the environment asking: of the given
 * phase, or the latest reported.
 *
 * @author GraviteeSource Team
 */
public final class FindDecisionLogQueryAdapter {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ORDER = "order";
    private static final String UNMAPPED_TYPE = "unmapped_type";
    private static final String DATE = "date";

    private FindDecisionLogQueryAdapter() {}

    public static String adapt(QueryContext queryContext, DecisionLogLookup lookup) {
        ArrayNode filters = MAPPER.createArrayNode();
        addTerm(filters, DecisionLogFields.ORG_ID, queryContext.getOrgId());
        addTerm(filters, DecisionLogFields.ENV_ID, queryContext.getEnvId());
        addTerm(filters, DecisionLogFields.DECISION_POINT_TYPE, lookup.decisionPointType());
        addTerm(filters, DecisionLogFields.API_ID, lookup.apiId());
        addTerm(filters, DecisionLogFields.EVENT_ID, lookup.eventId());
        if (lookup.phase() != null) {
            addTerm(filters, DecisionLogFields.PHASE, lookup.phase());
        }

        ObjectNode root = MAPPER.createObjectNode();
        root.set(QUERY, MAPPER.createObjectNode().set(BOOL, MAPPER.createObjectNode().set(FILTER, filters)));
        root.put(SIZE, 1);
        // An event is reported once per phase: without a phase, the latest reported is the one read.
        root.set(
            SORT,
            MAPPER.createArrayNode().add(
                MAPPER.createObjectNode().set(
                    DecisionLogFields.TIMESTAMP,
                    MAPPER.createObjectNode().put(ORDER, DESC).put(UNMAPPED_TYPE, DATE)
                )
            )
        );
        return root.toString();
    }

    private static void addTerm(ArrayNode filters, String field, String value) {
        filters.add(MAPPER.createObjectNode().set(TERM, MAPPER.createObjectNode().put(field, value)));
    }
}
