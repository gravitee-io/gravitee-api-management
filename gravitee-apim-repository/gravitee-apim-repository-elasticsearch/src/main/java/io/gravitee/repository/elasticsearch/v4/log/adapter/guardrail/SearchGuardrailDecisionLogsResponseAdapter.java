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
package io.gravitee.repository.elasticsearch.v4.log.adapter.guardrail;

import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog;
import java.util.List;

/**
 * @author GraviteeSource Team
 */
public final class SearchGuardrailDecisionLogsResponseAdapter {

    private SearchGuardrailDecisionLogsResponseAdapter() {}

    /**
     * @param maxResultWindow the deepest row Elasticsearch serves: the total is capped to it, so the paginator never
     *     offers a page it would refuse, and a capped total is a lower bound. The total is exact
     *     ({@code track_total_hits}), and a busy proxy passes ten thousand decisions in the seven days the screen reads.
     */
    public static LogResponse<GuardrailDecisionLog> adapt(SearchResponse response, int maxResultWindow) {
        var hits = response.getSearchHits();
        if (hits == null || hits.getHits() == null) {
            return new LogResponse<>(0, List.of());
        }
        var counted = hits.getTotal() == null ? 0 : hits.getTotal().getValue();
        return new LogResponse<>(
            Math.min(counted, maxResultWindow),
            hits
                .getHits()
                .stream()
                .map(hit -> GuardrailDecisionLogSourceMapper.from(hit.getSource()))
                .toList(),
            null,
            counted > maxResultWindow
        );
    }
}
