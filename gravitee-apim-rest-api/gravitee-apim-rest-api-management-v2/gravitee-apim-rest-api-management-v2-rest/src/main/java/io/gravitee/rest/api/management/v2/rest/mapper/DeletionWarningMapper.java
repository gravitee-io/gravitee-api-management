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
package io.gravitee.rest.api.management.v2.rest.mapper;

import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.rest.api.management.v2.rest.model.DeletionWarningResponse;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessRequest;
import jakarta.ws.rs.core.Response;
import java.util.List;

/** The deletion warning of a close, release, plan or API delete, or application archive, as the Management API answers it. */
public final class DeletionWarningMapper {

    private DeletionWarningMapper() {}

    /** Null when there is nothing to warn about, so that the answer carries no warning. */
    public static io.gravitee.rest.api.management.v2.rest.model.DeletionWarning map(DeletionWarning warning) {
        if (warning == null || !warning.present()) {
            return null;
        }
        return new io.gravitee.rest.api.management.v2.rest.model.DeletionWarning()
            .messageVpns(warning.messageVpns())
            .computed(warning.computed())
            .message(warning.message());
    }

    public static List<FederatedAccessRequest> mapAccessRequests(
        List<io.gravitee.apim.core.subscription.model.FederatedAccessRequest> accessRequests
    ) {
        return accessRequests
            .stream()
            .map(accessRequest ->
                new FederatedAccessRequest()
                    .subscriptionId(accessRequest.subscriptionId())
                    .registrationId(accessRequest.registrationId())
                    .accessRequestId(accessRequest.accessRequestId())
                    .identityConfirmed(accessRequest.identityConfirmed())
            )
            .toList();
    }

    /** 200 with the warning and the accesses to remove when there are some, 204 otherwise. */
    public static Response answer(DeletionWarning warning) {
        if (warning == null || (!warning.present() && warning.accessRequestsToRemove().isEmpty())) {
            return Response.noContent().build();
        }
        return Response.ok(
            new DeletionWarningResponse()
                .deletionWarning(map(warning))
                .accessRequestsToRemove(mapAccessRequests(warning.accessRequestsToRemove()))
        ).build();
    }
}
