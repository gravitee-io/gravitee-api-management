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
package io.gravitee.apim.rest.api.automation.resource;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.portal_page.exception.PageContentNotFoundException;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.portal_page.use_case.DeleteApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiDocumentationUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.ApiDocumentationOwnership;
import io.gravitee.apim.rest.api.automation.helpers.ApiIdResolver;
import io.gravitee.apim.rest.api.automation.mapper.ApiDocumentationMapper;
import io.gravitee.apim.rest.api.automation.model.DocumentationState;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.util.List;

/**
 * @author GraviteeSource Team
 */
public class ApiDocumentationResource extends AbstractResource {

    @Inject
    private GetApiDocumentationUseCase getApiDocumentationUseCase;

    @Inject
    private DeleteApiDocumentationUseCase deleteApiDocumentationUseCase;

    @Inject
    private PortalPageContentQueryService portalPageContentQueryService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DOCUMENTATION, acls = RolePermissionAction.READ) })
    public Response getApiDocumentationByHRID(
        @PathParam("apiHrid") String apiHrid,
        @PathParam("docHrid") String docHrid,
        @Context ContainerRequestContext requestContext
    ) {
        var auditInfo = getAuditInfo();
        var documentationId = PortalPageContentId.of(HRIDToUUID.apiDocumentation().context(auditInfo).api(apiHrid).hrid(docHrid).id());
        ApiDocumentationOwnership.requireOwnedBy(
            portalPageContentQueryService.findById(documentationId),
            ApiIdResolver.authorizedApiId(requestContext),
            docHrid
        );
        try {
            return Response.ok(storedState(auditInfo, documentationId, docHrid, apiHrid, List.of())).build();
        } catch (PageContentNotFoundException e) {
            throw new HRIDNotFoundException(docHrid);
        }
    }

    /**
     * The page as APIM stores it: what a GET answers, and what a PUT answers after its write, with the write's errors.
     */
    DocumentationState storedState(
        AuditInfo auditInfo,
        PortalPageContentId documentationId,
        String docHrid,
        String apiHrid,
        List<Validator.Error> errors
    ) {
        var output = getApiDocumentationUseCase.execute(new GetApiDocumentationUseCase.Input(auditInfo, documentationId));
        return ApiDocumentationMapper.INSTANCE.toDocumentationState(output.pageContent(), output.visibility(), docHrid, apiHrid, errors);
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.API_DOCUMENTATION, acls = RolePermissionAction.DELETE) })
    public Response deleteApiDocumentationByHrid(
        @PathParam("apiHrid") String apiHrid,
        @PathParam("docHrid") String docHrid,
        @Context ContainerRequestContext requestContext
    ) {
        var auditInfo = getAuditInfo();
        var documentationId = PortalPageContentId.of(HRIDToUUID.apiDocumentation().context(auditInfo).api(apiHrid).hrid(docHrid).id());
        ApiDocumentationOwnership.requireOwnedBy(
            portalPageContentQueryService.findById(documentationId),
            ApiIdResolver.authorizedApiId(requestContext),
            docHrid
        );
        try {
            deleteApiDocumentationUseCase.execute(new DeleteApiDocumentationUseCase.Input(auditInfo, documentationId));
        } catch (PageContentNotFoundException e) {
            throw new HRIDNotFoundException(docHrid);
        }
        return Response.noContent().build();
    }
}
