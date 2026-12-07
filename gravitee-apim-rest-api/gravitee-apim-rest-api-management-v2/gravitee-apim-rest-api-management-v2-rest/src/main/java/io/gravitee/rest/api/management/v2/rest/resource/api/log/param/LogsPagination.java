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
package io.gravitee.rest.api.management.v2.rest.resource.api.log.param;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import java.util.Map;

/**
 * Page-size limit of the API log list routes. {@link PaginationParam} is shared by every paginated v2 route, so the limit
 * cannot sit on it; each log list route calls {@link #requireWithinMaxPerPage(PaginationParam)} before reading anything.
 */
public final class LogsPagination {

    private static final int MAX_PER_PAGE = 100;

    private LogsPagination() {}

    public static void requireWithinMaxPerPage(PaginationParam paginationParam) {
        if (paginationParam.getPerPage() > MAX_PER_PAGE) {
            throw new ValidationDomainException(
                "Pagination perPage param must be <= " + MAX_PER_PAGE,
                Map.of("perPage", String.valueOf(paginationParam.getPerPage()), "maxPerPage", String.valueOf(MAX_PER_PAGE)),
                "pagination.perPage.tooLarge"
            );
        }
    }
}
