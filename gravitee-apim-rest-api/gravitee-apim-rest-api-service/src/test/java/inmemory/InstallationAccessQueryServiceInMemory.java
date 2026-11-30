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
package inmemory;

import io.gravitee.apim.core.installation.model.RestrictedDomain;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.model.PortalHostTemplate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public class InstallationAccessQueryServiceInMemory implements InstallationAccessQueryService {

    private final Map<String, String> portalUrls = new HashMap<>();
    private PortalHostTemplate portalHostTemplate;
    private boolean requestMemo;
    private String memoizedPortalUrl;

    public InstallationAccessQueryServiceInMemory withPortalUrl(final String environmentId, final String portalUrl) {
        portalUrls.put(environmentId, portalUrl);
        return this;
    }

    public InstallationAccessQueryServiceInMemory withPortalHostTemplate(final PortalHostTemplate template) {
        portalHostTemplate = template;
        return this;
    }

    /** Like the real service within one request: the first portal URL read is returned for every environment. */
    public InstallationAccessQueryServiceInMemory withRequestMemo() {
        requestMemo = true;
        return this;
    }

    public void reset() {
        portalUrls.clear();
        requestMemo = false;
        memoizedPortalUrl = null;
        portalHostTemplate = null;
    }

    @Override
    public List<String> getPortalInstanceUrls() {
        return List.of();
    }

    @Override
    public List<String> getPortalInstanceUrls(final String environmentId) {
        return List.of();
    }

    @Override
    public Optional<PortalHostTemplate> getPortalHostTemplate() {
        return Optional.ofNullable(portalHostTemplate);
    }

    @Override
    public String getConsoleApiPath() {
        return "/management";
    }

    @Override
    public String getPortalApiPath() {
        return "/portal";
    }

    @Override
    public List<String> getConsoleUrls() {
        return List.of();
    }

    @Override
    public List<String> getConsoleUrls(final String organizationId) {
        return List.of();
    }

    @Override
    public String getConsoleUrl(final String organizationId) {
        return null;
    }

    @Override
    public String getConsoleAPIUrl(final String organizationId) {
        return null;
    }

    @Override
    public List<String> getPortalUrls() {
        return List.of();
    }

    @Override
    public List<String> getPortalUrls(final String environmentId) {
        return List.of();
    }

    @Override
    public String getPortalUrl(final String environmentId) {
        if (!requestMemo) {
            return portalUrls.get(environmentId);
        }
        if (memoizedPortalUrl == null) {
            memoizedPortalUrl = portalUrls.get(environmentId);
        }
        return memoizedPortalUrl;
    }

    @Override
    public String getPortalUrlOfAnyEnvironment(final String environmentId) {
        return portalUrls.get(environmentId);
    }

    @Override
    public String getPortalAPIUrl(final String environmentId) {
        return null;
    }

    @Override
    public List<RestrictedDomain> getGatewayRestrictedDomains(final String environmentId) {
        return List.of();
    }

    @Override
    public String getGammaApiPath() {
        return "/gamma";
    }

    @Override
    public List<String> getGammaUrls() {
        return List.of();
    }

    @Override
    public List<String> getGammaUrls(final String organizationId) {
        return List.of();
    }

    @Override
    public String getGammaUrl(final String organizationId) {
        return null;
    }

    @Override
    public Optional<String> findGammaUrl(final String organizationId) {
        return Optional.empty();
    }

    @Override
    public String getGammaAPIUrl(final String organizationId) {
        return null;
    }

    @Override
    public String getGammaManagementAPIUrl(final String organizationId) {
        return null;
    }
}
