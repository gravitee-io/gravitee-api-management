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
package io.gravitee.rest.api.service.impl;

import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import org.springframework.stereotype.Component;

/**
 * Decides whether an organization may use its own email sender ({@code email.from} and {@code email.branded_senders}).
 * <p>
 * On a multi-tenant installation every organization shares the platform sender, so only an organization whose license
 * has the branded sender feature may replace it. A standalone installation is not restricted.
 */
@Component
public class BrandedSenderPolicy {

    private final InstallationTypeDomainService installationTypeDomainService;
    private final LicenseDomainService licenseDomainService;

    public BrandedSenderPolicy(InstallationTypeDomainService installationTypeDomainService, LicenseDomainService licenseDomainService) {
        this.installationTypeDomainService = installationTypeDomainService;
        this.licenseDomainService = licenseDomainService;
    }

    /** The license is read on every call, so an organization that gains the feature is unlocked without a restart. */
    public boolean isLocked(String organizationId) {
        return installationTypeDomainService.isMultiTenant() && !licenseDomainService.isBrandedSenderAllowed(organizationId);
    }
}
