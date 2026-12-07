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
package io.gravitee.repository.log.v4.model;

import io.gravitee.repository.analytics.query.response.Response;
import java.util.List;

/**
 * A store can stop short of the rows or of the count a search asks for. It says so in one of two ways:
 * {@code maxReachableTotal} keeps {@code total} exact and says how far a paginator may go, while
 * {@code totalIsLowerBound} says the count itself stopped at a limit.
 *
 * @param total how many documents matched, or, when {@code totalIsLowerBound}, how many the store counted before it
 *     stopped.
 * @param maxReachableTotal how many of them a caller can actually page to, or {@code null} when the store
 *     imposes no such limit. Elasticsearch refuses a from/size page past {@code index.max_result_window}, so
 *     on a busy API the two numbers differ and a paginator driven by {@code total} alone offers pages that
 *     come back as an error. Kept separate rather than clamping {@code total}, because the count is useful
 *     even where the rows are out of reach.
 * @param totalIsLowerBound whether more documents may match than {@code total}: the store counted only up to one of
 *     its limits, and every row it counts can be paged to.
 */
public record LogResponse<T>(long total, List<T> data, Long maxReachableTotal, boolean totalIsLowerBound) implements Response {
    public LogResponse(long total, List<T> data) {
        this(total, data, null, false);
    }

    public LogResponse(long total, List<T> data, Long maxReachableTotal) {
        this(total, data, maxReachableTotal, false);
    }

    /** @return a response counting {@code total} documents, more of which may match */
    public static <T> LogResponse<T> lowerBound(long total, List<T> data) {
        return new LogResponse<>(total, data, null, true);
    }
}
