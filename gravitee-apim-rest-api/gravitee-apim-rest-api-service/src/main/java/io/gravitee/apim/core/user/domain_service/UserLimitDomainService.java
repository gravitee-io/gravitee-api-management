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
package io.gravitee.apim.core.user.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.apim.core.user.model.IdpSource;
import io.gravitee.apim.core.user.model.UserQuota;
import io.gravitee.apim.core.user.query_service.UserQueryService;
import io.gravitee.node.api.license.LicenseManager;
import lombok.RequiredArgsConstructor;

/**
 * Enforces the license's limit on the people of an organization: its active, pending and suspended users, Gravitee
 * service accounts and Cloud token users aside. A license without the limit sets none.
 */
@DomainService
@RequiredArgsConstructor
public class UserLimitDomainService {

    static final String USERS_MAX_ATTRIBUTE = "gamma-users-max";

    private final LicenseManager licenseManager;
    private final UserQueryService userQueryService;

    /** Whether a user of this source and kind takes a place under the limit. */
    public static boolean countsAsPerson(String source, boolean serviceAccount) {
        // Only Gravitee service accounts are refused interactive sign-in; elsewhere the flag would not stop a person.
        var signsInAsService = serviceAccount && IdpSource.GRAVITEE.value().equals(source);
        return !signsInAsService && !IdpSource.CLOUD_TOKEN.value().equals(source);
    }

    /** @throws UserLimitReachedException when the organization already holds as many people as its license allows */
    public void ensureCanCreate(String organizationId) {
        var quota = quota(organizationId);
        if (quota.reached()) {
            throw new UserLimitReachedException(quota.limit());
        }
    }

    public UserQuota quota(String organizationId) {
        var limit = limit(organizationId);
        // Counting only limited organizations keeps its cost to about the limit: the repository loads every matching user.
        return new UserQuota(limit == null ? 0 : userQueryService.countPeople(organizationId), limit);
    }

    private Integer limit(String organizationId) {
        var license = licenseManager.getOrganizationLicenseOrPlatform(organizationId);
        if (license == null) return null;
        var value = license.getEffectiveAttributes().get(USERS_MAX_ATTRIBUTE);
        if (value == null) return null;
        // The license model declares the attribute as an integer limit.
        return (int) Math.clamp(((Number) value).longValue(), 0, Integer.MAX_VALUE);
    }
}
