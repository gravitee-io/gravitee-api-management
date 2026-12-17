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
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides the {@code X-SES-TENANT} header of an outgoing email from the installation's {@code email.ses.*} settings.
 *
 * <ul>
 *   <li>{@code email.ses.tenant} unset, or {@code email.host} overridden by an organization or environment instead of set in
 *   {@code gravitee.yml}: no header. A non-SES mail server would pass the header on to recipients.</li>
 *   <li>From equal, by address, to the platform default ({@code email.from}, or {@code email.default_from} when
 *   {@code email.from} is unset): {@code email.ses.default_tenant}, or no header when that is unset.</li>
 *   <li>Any other From: {@code email.ses.tenant}, with {@value #ORGANIZATION_ID_PLACEHOLDER} replaced by the sending
 *   organization's ID. When there is no organization to take it from, an error is logged and the email is not sent: SES
 *   would accept a custom From without the header at account level, with no tenant check.</li>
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
    private static final String ORGANIZATION_ID_PLACEHOLDER = "{organizationId}";

    private final ParameterService parameterService;
    private final String organizationTenant;
    private final String defaultTenant;
    private final String platformDefaultAddress;

    public SesTenantResolver(
        ParameterService parameterService,
        @Value("${email.ses.tenant:}") String organizationTenant,
        @Value("${email.ses.default_tenant:}") String defaultTenant,
        @Value("${email.from:${email.default_from:}}") String platformDefaultFrom,
        @Value("${email.host:}") String systemEmailHost,
        @Value("${email.ses.tenant.organizationId:#{null}}") String unquotedOrganizationIdPlaceholder
    ) {
        this.parameterService = parameterService;
        this.organizationTenant = organizationTenant;
        this.defaultTenant = defaultTenant;
        this.platformDefaultAddress = addressOf(platformDefaultFrom).orElse(null);
        warnOnInconsistentSettings(systemEmailHost, unquotedOrganizationIdPlaceholder);
    }

    private void warnOnInconsistentSettings(String systemEmailHost, String unquotedOrganizationIdPlaceholder) {
        if (!organizationTenant.isBlank() && platformDefaultAddress == null) {
            log.warn(
                "email.ses.tenant is set but neither email.from nor email.default_from is a valid address in gravitee.yml: every From is treated as a custom one, so every email gets the organization tenant (or is not sent when there is no organization) and email.ses.default_tenant is never used."
            );
        }
        if (!organizationTenant.isBlank() && systemEmailHost.isBlank()) {
            log.warn("email.ses.tenant is set but email.host is not set in gravitee.yml: no email gets the {} header.", HEADER);
        }
        if (organizationTenant.isBlank() && unquotedOrganizationIdPlaceholder != null) {
            log.warn(
                "email.ses.tenant is read as a map, so it is unset and no email gets the {} header: quote the value in gravitee.yml, as in tenant: \"{}\".",
                HEADER,
                ORGANIZATION_ID_PLACEHOLDER
            );
        }
        if (organizationTenant.isBlank() && !defaultTenant.isBlank()) {
            log.warn("email.ses.default_tenant is set without email.ses.tenant: no email gets the {} header.", HEADER);
        }
        if (defaultTenant.contains(ORGANIZATION_ID_PLACEHOLDER)) {
            log.warn(
                "email.ses.default_tenant contains {}, which is only resolved in email.ses.tenant: platform default emails are sent with it as literal text.",
                ORGANIZATION_ID_PLACEHOLDER
            );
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
        // equalsIgnoreCase folds non-ASCII look-alikes (dotless i, Kelvin sign, long s) onto ASCII letters.
        return (
            platformDefaultAddress != null &&
            addressOf(from).filter(SesTenantResolver::isAscii).filter(platformDefaultAddress::equalsIgnoreCase).isPresent()
        );
    }

    private static boolean isAscii(String value) {
        return value.chars().allMatch(c -> c < 128);
    }

    private static Optional<String> addressOf(String mailbox) {
        try {
            return Optional.ofNullable(new InternetAddress(mailbox).getAddress());
        } catch (AddressException e) {
            return Optional.empty();
        }
    }

    private Optional<String> resolveOrganizationTenant(String organizationId) {
        if (!organizationTenant.contains(ORGANIZATION_ID_PLACEHOLDER)) {
            return Optional.of(organizationTenant);
        }
        if (organizationId == null || organizationId.isBlank()) {
            log.error(
                "Cannot resolve the SES tenant of organization [{}]: the email is not sent, because a custom From must carry the {} header.",
                organizationId,
                HEADER
            );
            throw new TechnicalManagementException("Cannot resolve the SES tenant of organization [" + organizationId + "]");
        }
        return Optional.of(organizationTenant.replace(ORGANIZATION_ID_PLACEHOLDER, organizationId));
    }

    private static Optional<String> nonBlank(String value) {
        return Optional.of(value).filter(v -> !v.isBlank());
    }
}
