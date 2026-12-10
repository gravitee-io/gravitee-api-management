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

import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.exceptions.OrganizationNotFoundException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Decides the {@code X-SES-TENANT} header of an outgoing email from the installation's {@code email.ses.*} settings.
 *
 * <ul>
 *   <li>{@code email.ses.tenant} unset, or {@code email.host} overridden by an organization or environment instead of set in
 *   {@code gravitee.yml}: no header. A non-SES mail server would pass the header on to recipients.</li>
 *   <li>From equal, by address, to the platform default {@code email.from}: {@code email.ses.default_tenant}, or no header
 *   when that is unset.</li>
 *   <li>Any other From: {@code email.ses.tenant}, with {@value #COCKPIT_ID_PLACEHOLDER} replaced by the sending
 *   organization's Cockpit ID. When that ID cannot be found, an error is logged and the email goes out without the header.</li>
 * </ul>
 *
 * <p>These are installation settings, read from {@code gravitee.yml} only, so an organization cannot change its own tenant.</p>
 *
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class SesTenantResolver {

    static final String HEADER = "X-SES-TENANT";
    private static final String COCKPIT_ID_PLACEHOLDER = "{cockpitId}";

    private final OrganizationService organizationService;
    private final ParameterService parameterService;
    private final String organizationTenant;
    private final String defaultTenant;
    private final String platformDefaultAddress;

    public SesTenantResolver(
        @Lazy OrganizationService organizationService,
        ParameterService parameterService,
        @Value("${email.ses.tenant:}") String organizationTenant,
        @Value("${email.ses.default_tenant:}") String defaultTenant,
        @Value("${email.from:}") String platformDefaultFrom
    ) {
        this.organizationService = organizationService;
        this.parameterService = parameterService;
        this.organizationTenant = organizationTenant;
        this.defaultTenant = defaultTenant;
        this.platformDefaultAddress = addressOf(platformDefaultFrom).orElse(null);
        warnOnInconsistentSettings();
    }

    private void warnOnInconsistentSettings() {
        if (!organizationTenant.isBlank() && platformDefaultAddress == null) {
            log.warn(
                "email.ses.tenant is set but email.from is missing or invalid in gravitee.yml: every email gets the organization tenant and email.ses.default_tenant is never used."
            );
        }
        if (organizationTenant.isBlank() && !defaultTenant.isBlank()) {
            log.warn("email.ses.default_tenant is set without email.ses.tenant: no email gets the {} header.", HEADER);
        }
    }

    public Optional<String> resolve(String organizationId, String from) {
        if (organizationTenant.isBlank() || !parameterService.isSystemConfigured(Key.EMAIL_HOST)) {
            return Optional.empty();
        }
        if (isPlatformDefault(from)) {
            return nonBlank(defaultTenant);
        }
        return resolveOrganizationTenant(organizationId);
    }

    private boolean isPlatformDefault(String from) {
        return platformDefaultAddress != null && addressOf(from).filter(platformDefaultAddress::equalsIgnoreCase).isPresent();
    }

    private static Optional<String> addressOf(String mailbox) {
        try {
            return Optional.ofNullable(new InternetAddress(mailbox).getAddress());
        } catch (AddressException e) {
            return Optional.empty();
        }
    }

    private Optional<String> resolveOrganizationTenant(String organizationId) {
        if (!organizationTenant.contains(COCKPIT_ID_PLACEHOLDER)) {
            return Optional.of(organizationTenant);
        }
        return cockpitIdOf(organizationId).map(id -> organizationTenant.replace(COCKPIT_ID_PLACEHOLDER, id));
    }

    private Optional<String> cockpitIdOf(String organizationId) {
        if (organizationId == null) {
            logUnresolvableCockpitId(null, null);
            return Optional.empty();
        }
        try {
            final Optional<String> cockpitId = Optional.ofNullable(organizationService.findById(organizationId).getCockpitId()).flatMap(
                SesTenantResolver::nonBlank
            );
            if (cockpitId.isEmpty()) {
                logUnresolvableCockpitId(organizationId, null);
            }
            return cockpitId;
        } catch (OrganizationNotFoundException e) {
            logUnresolvableCockpitId(organizationId, e);
            return Optional.empty();
        }
    }

    private static void logUnresolvableCockpitId(String organizationId, Exception cause) {
        log.error(
            "Cannot resolve the SES tenant of organization [{}]: the organization is unknown or has no Cockpit ID. The email is sent without the {} header.",
            organizationId,
            HEADER,
            cause
        );
    }

    private static Optional<String> nonBlank(String value) {
        return Optional.of(value).filter(v -> !v.isBlank());
    }
}
