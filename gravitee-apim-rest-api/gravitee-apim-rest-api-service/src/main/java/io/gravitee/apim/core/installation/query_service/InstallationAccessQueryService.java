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
package io.gravitee.apim.core.installation.query_service;

import io.gravitee.apim.core.installation.model.RestrictedDomain;
import io.gravitee.apim.core.portal.model.PortalHostTemplate;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface InstallationAccessQueryService {
    public static final String DEFAULT_CONSOLE_URL = "http://localhost:4000";
    public static final String DEFAULT_PORTAL_URL = "http://localhost:4100";
    public static final String DEFAULT_GAMMA_URL = "http://localhost:4200";
    String getConsoleApiPath();

    String getPortalApiPath();

    List<String> getConsoleUrls();

    List<String> getConsoleUrls(final String organizationId);

    String getConsoleUrl(final String organizationId);

    String getConsoleAPIUrl(final String organizationId);

    List<String> getPortalUrls();

    List<String> getPortalUrls(final String environmentId);

    String getPortalUrl(final String environmentId);

    /**
     * Unlike {@link #getPortalUrl(String)}, whose stored value is memoized for the request whatever the environment, this
     * one can be called for several environments in the same request.
     */
    String getPortalUrlOfAnyEnvironment(final String environmentId);

    String getPortalAPIUrl(final String environmentId);

    /** @return the base URL of every portal access point, which a portal app can call the Portal API from */
    List<String> getPortalInstanceUrls();

    /** @return the base URL of every portal access point of this environment */
    List<String> getPortalInstanceUrls(final String environmentId);

    /** @return the host template of generated portal URLs; empty when none is configured or on a multi-tenant installation */
    Optional<PortalHostTemplate> getPortalHostTemplate();

    List<RestrictedDomain> getGatewayRestrictedDomains(final String environmentId);

    String getGammaApiPath();

    List<String> getGammaUrls();

    List<String> getGammaUrls(final String organizationId);

    String getGammaUrl(final String organizationId);

    /**
     * The organization's Gamma URL as it was actually configured, empty when nothing configures one.
     *
     * <p>Unlike {@link #getGammaUrl(String)}, which substitutes {@link #DEFAULT_GAMMA_URL} so a caller always has
     * somewhere to send a browser, this distinguishes "not configured" from "configured to the default value".
     * Callers that must refuse to act without a real URL -- rather than fall back to one -- use this.
     */
    Optional<String> findGammaUrl(final String organizationId);

    @Nullable
    String getGammaAPIUrl(final String organizationId);

    @Nullable
    String getGammaManagementAPIUrl(final String organizationId);
}
