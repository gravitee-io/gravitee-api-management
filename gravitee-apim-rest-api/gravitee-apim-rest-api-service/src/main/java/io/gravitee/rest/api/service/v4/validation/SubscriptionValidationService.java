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
package io.gravitee.rest.api.service.v4.validation;

import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import java.util.Map;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface SubscriptionValidationService {
    void validateAndSanitize(final GenericPlanEntity genericPlanEntity, final NewSubscriptionEntity subscription);

    void validateAndSanitize(final GenericPlanEntity genericPlanEntity, final UpdateSubscriptionEntity subscription, String applicationId);

    void validateAndSanitize(
        final GenericPlanEntity genericPlanEntity,
        final UpdateSubscriptionConfigurationEntity subscriptionConfiguration
    );

    /**
     * Computes the metadata of a federated subscription after an update: the requested keys replace the other keys, and
     * the keys reserved for the federated API provider keep their stored value. Adding or changing a reserved key is
     * rejected.
     */
    Map<String, String> mergeFederatedMetadata(
        final GenericPlanEntity genericPlanEntity,
        final Map<String, String> requestedMetadata,
        final Map<String, String> storedMetadata
    );
}
