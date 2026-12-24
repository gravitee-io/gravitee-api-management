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
package io.gravitee.rest.api.service.v4;

import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.Sortable;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Optional;
import java.util.Set;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface ApiService {
    String EXPAND_METADATA = "metadata";

    ApiEntity createWithImport(final ExecutionContext executionContext, final ApiEntity api, final String userId);

    ApiEntity update(final ExecutionContext executionContext, final String apiId, final UpdateApiEntity api, final String userId);

    ApiEntity update(
        final ExecutionContext executionContext,
        final String apiId,
        final UpdateApiEntity api,
        final boolean checkPlans,
        final String userId
    );

    void validate(final ExecutionContext executionContext, final String apiId, final UpdateApiEntity api, final String userId);

    default void delete(final ExecutionContext executionContext, final String apiId, boolean closePlans) {
        delete(executionContext, apiId, closePlans, false);
    }

    /**
     * @param acknowledged the caller acknowledges that the access of some federated subscriptions may remain in the provider
     * @return the deletion warning of the closed federated subscriptions, and the accesses to remove in the provider
     */
    DeletionWarning delete(final ExecutionContext executionContext, final String apiId, boolean closePlans, boolean acknowledged);

    Page<GenericApiEntity> findAll(
        final ExecutionContext executionContext,
        final String userId,
        final boolean isAdmin,
        final Set<String> expands,
        final Sortable sortable,
        final Pageable pageable
    );

    Page<GenericApiEntity> findAll(
        final ExecutionContext executionContext,
        final String userId,
        final boolean isAdmin,
        final Pageable pageable
    );

    Optional<ApiEntity> findByEnvironmentIdAndCrossId(String environment, String crossId);
}
