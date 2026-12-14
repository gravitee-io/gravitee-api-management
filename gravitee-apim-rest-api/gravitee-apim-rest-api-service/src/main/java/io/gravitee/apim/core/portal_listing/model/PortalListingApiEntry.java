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
package io.gravitee.apim.core.portal_listing.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;

/**
 * @param apiHridContainsUUID whether {@code apiHrid} holds the id of an API created before the Automation API, which has
 *     no HRID to derive its id from
 */
public record PortalListingApiEntry(
    @Nonnull String apiHrid,
    @Nonnull String location,
    @Nullable Integer order,
    @Nullable PortalVisibility visibility,
    // Stored entries written before the flag existed read as false, and entries without it are stored as before
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean apiHridContainsUUID
) {
    public PortalListingApiEntry(@Nonnull String apiHrid, @Nonnull String location, @Nullable Integer order) {
        this(apiHrid, location, order, null);
    }

    public PortalListingApiEntry(
        @Nonnull String apiHrid,
        @Nonnull String location,
        @Nullable Integer order,
        @Nullable PortalVisibility visibility
    ) {
        this(apiHrid, location, order, visibility, false);
    }

    public String apiId(AuditInfo auditInfo) {
        return apiHridContainsUUID ? apiHrid : HRIDToUUID.api().context(auditInfo).hrid(apiHrid).id();
    }
}
