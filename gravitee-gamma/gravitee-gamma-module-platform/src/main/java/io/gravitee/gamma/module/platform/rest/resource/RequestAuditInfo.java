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
package io.gravitee.gamma.module.platform.rest.resource;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The organization a request acts on and who is acting, as the audit trail needs them. Resolved in the REST layer:
 * the acting user comes from the request, which the core may not reach.
 */
public final class RequestAuditInfo {

    private RequestAuditInfo() {}

    public static AuditInfo forOrganization(String organizationId) {
        return AuditInfo.builder().organizationId(organizationId).actor(actor()).build();
    }

    /** An empty actor rather than a failure: losing the audit entry would hide the change itself. */
    private static AuditActor actor() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDetails user)) {
            return AuditActor.builder().build();
        }
        return AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build();
    }
}
