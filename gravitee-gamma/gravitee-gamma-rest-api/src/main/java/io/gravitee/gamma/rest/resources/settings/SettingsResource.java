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
package io.gravitee.gamma.rest.resources.settings;

import io.gravitee.gamma.rest.core.settings.use_case.GetSettingsUseCase;
import io.gravitee.gamma.rest.resources.settings.dto.SettingsDto;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.UnauthorizedAccessException;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The settings of an organization, mounted under {@code /gamma/organizations/{orgId}/settings} by
 * {@code GammaRootResource}.
 * <p>
 * Read by every member of the organization, whatever their role: the check is a membership, not a {@code @Permissions}.
 * The permission a role would need, {@code ORGANIZATION_ENVIRONMENT[READ]}, is checked by no other code, so a role
 * edited without it would go unnoticed until this endpoint refused its members.
 * <p>
 * Being open to every member, it holds only what a member needs to use a feature: never a secret, a URL, a credential,
 * an index name or the type of a backend.
 */
@Produces(MediaType.APPLICATION_JSON)
public class SettingsResource {

    @Inject
    private MembershipService membershipService;

    @Inject
    private GetSettingsUseCase getSettingsUseCase;

    /** An unknown organization is refused as one the caller has no role in: the answer does not tell it exists. */
    @GET
    public SettingsDto getSettings(@PathParam("orgId") String organizationId) {
        requireMember(organizationId, identifiedUser());
        return SettingsDto.from(getSettingsUseCase.execute(new GetSettingsUseCase.Input(organizationId)).settings());
    }

    // Not CurrentAuditInfo.of(), which needs the environment an organization path does not carry.
    private static String identifiedUser() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDetails user)) {
            throw new UnauthorizedAccessException();
        }
        return user.getUsername();
    }

    // Not the ORGANIZATION:ADMIN authority of the token, which does not say which organization the user administers.
    private void requireMember(String organizationId, String userId) {
        var roles = membershipService.getRoles(MembershipReferenceType.ORGANIZATION, organizationId, MembershipMemberType.USER, userId);
        if (roles.isEmpty()) {
            throw new ForbiddenAccessException();
        }
    }
}
