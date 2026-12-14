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
package io.gravitee.rest.api.portal.rest.resource;

import static fixtures.core.model.PortalNavigationItemFixtures.PORTAL_REFERENCE;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.MembershipQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.documentation.PageQuery;
import io.gravitee.rest.api.model.federation.FederatedApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.portal.rest.model.*;
import io.gravitee.rest.api.portal.rest.model.Error;
import io.gravitee.rest.api.portal.rest.model.Link.ResourceTypeEnum;
import io.gravitee.rest.api.portal.rest.resource.param.PortalApiViewParam;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiResourceTest extends AbstractResourceTest {

    private static final String API = "my-api";
    private static final String ENV_ID = "DEFAULT";

    @Autowired
    private PortalNavigationItemsQueryServiceInMemory portalNavigationItemsQueryService;

    @Autowired
    private MembershipQueryServiceInMemory membershipQueryService;

    @Autowired
    private PlanCrudServiceInMemory planCrudService;

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @AfterEach
    public void tearDown() {
        portalNavigationItemsQueryService.reset();
        membershipQueryService.reset();
        planCrudService.reset();
    }

    @BeforeEach
    public void init() {
        resetAllMocks();

        ApiEntity mockApi = new ApiEntity();
        mockApi.setId(API);
        doReturn(mockApi).when(apiSearchService).findGenericById(GraviteeContext.getExecutionContext(), API, false, false, true);

        doReturn(true)
            .when(accessControlService)
            .canAccessApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class));
        doReturn(Set.of(API))
            .when(apiAuthorizationService)
            .findIdsByUser(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false));

        Api api = new Api();
        api.setId(API);
        doReturn(api).when(apiMapper).convert(eq(GraviteeContext.getExecutionContext()), any());
        doReturn(new Page()).when(pageMapper).convert(any());
        doReturn(new Plan()).when(planMapper).convert(any());
        doReturn(new Rating()).when(ratingMapper).convert(eq(GraviteeContext.getExecutionContext()), any(), any());
    }

    @Test
    public void shouldGetApiWithoutIncluded() {
        final Response response = target(API).request().get();

        assertEquals(OK_200, response.getStatus());

        final Api responseApi = response.readEntity(Api.class);
        assertNotNull(responseApi);

        ArgumentCaptor<String> ac = ArgumentCaptor.forClass(String.class);
        Mockito.verify(apiMapper, Mockito.times(1)).computeApiLinks(ac.capture(), ArgumentCaptor.forClass(Date.class).capture());

        String expectedBasePath = target(API).getUriBuilder().build().toString();
        List<String> bastPathList = ac.getAllValues();
        assertTrue(bastPathList.contains(expectedBasePath));
    }

    @Test
    public void shouldGetApiWithIncluded() {
        // mock pages
        PageEntity pagePublished = new PageEntity();
        pagePublished.setPublished(true);
        pagePublished.setType("SWAGGER");
        pagePublished.setLastModificationDate(Date.from(Instant.now()));
        pagePublished.setContent("some page content");
        doReturn(Arrays.asList(pagePublished)).when(pageService).search(eq(GraviteeContext.getCurrentEnvironment()), any());

        // mock plans
        PlanEntity plan1 = new PlanEntity();
        plan1.setId("A");
        plan1.setSecurity(PlanSecurityType.API_KEY);
        plan1.setValidation(PlanValidationType.AUTO);
        plan1.setStatus(PlanStatus.PUBLISHED);

        PlanEntity plan2 = new PlanEntity();
        plan2.setId("B");
        plan2.setSecurity(PlanSecurityType.KEY_LESS);
        plan2.setValidation(PlanValidationType.MANUAL);
        plan2.setStatus(PlanStatus.PUBLISHED);

        PlanEntity plan3 = new PlanEntity();
        plan3.setId("C");
        plan3.setSecurity(PlanSecurityType.KEY_LESS);
        plan3.setValidation(PlanValidationType.MANUAL);
        plan3.setStatus(PlanStatus.CLOSED);

        doReturn(new HashSet<>(Arrays.asList(plan1, plan2, plan3)))
            .when(planSearchService)
            .findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(true));

        // For pages
        doReturn(true).when(accessControlService).canAccessApiFromPortal(GraviteeContext.getExecutionContext(), API);
        doReturn(true).when(accessControlService).canAccessPageFromPortal(GraviteeContext.getExecutionContext(), pagePublished);
        // For plans
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());

        // test
        final Response response = target(API).queryParam("include", "pages", "plans").request().get();

        assertEquals(OK_200, response.getStatus());

        final Api responseApi = response.readEntity(Api.class);
        assertNotNull(responseApi);

        List<Page> pages = responseApi.getPages();
        assertNotNull(pages);
        assertEquals(1, pages.size());

        final List<Plan> plans = responseApi.getPlans();
        assertNotNull(plans);
        assertEquals(2, plans.size());
    }

    @Test
    public void shouldHaveNotFoundWhileGettingApi() {
        // init
        ApiEntity userApi = new ApiEntity();
        userApi.setId("1");
        doReturn(false)
            .when(accessControlService)
            .canAccessApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class));

        // test
        final Response response = target(API).request().get();
        assertEquals(NOT_FOUND_404, response.getStatus());

        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        List<Error> errors = errorResponse.getErrors();
        assertNotNull(errors);
        assertEquals(1, errors.size());

        Error error = errors.get(0);
        assertNotNull(error);
        assertEquals("errors.api.notFound", error.getCode());
        assertEquals("404", error.getStatus());
        assertEquals("Api [" + API + "] cannot be found.", error.getMessage());
    }

    @Test
    public void shouldGetApiPicture() throws IOException, URISyntaxException {
        // init
        InlinePictureEntity mockImage = new InlinePictureEntity();
        byte[] apiLogoContent = Files.readAllBytes(Paths.get(this.getClass().getClassLoader().getResource("media/logo.svg").toURI()));
        mockImage.setContent(apiLogoContent);
        mockImage.setType("image/svg");
        doReturn(mockImage).when(apiService).getPicture(GraviteeContext.getExecutionContext(), API);

        // test
        final Response response = target(API).path("picture").request().get();
        assertEquals(OK_200, response.getStatus());
    }

    @Test
    public void shouldHaveNotFoundWhileGettingApiPicture() {
        // init
        when(apiAuthorizationService.findIdsByUser(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false))).thenReturn(
            Set.of("1")
        );

        // test
        final Response response = target(API).path("picture").request().get();
        assertEquals(NOT_FOUND_404, response.getStatus());

        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        List<Error> errors = errorResponse.getErrors();
        assertNotNull(errors);
        assertEquals(1, errors.size());

        Error error = errors.get(0);
        assertNotNull(error);
        assertEquals("errors.api.notFound", error.getCode());
        assertEquals("404", error.getStatus());
        assertEquals("Api [" + API + "] cannot be found.", error.getMessage());
    }

    @Test
    public void should_return_not_found_for_api_links_when_access_is_denied() {
        when(accessControlService.canAccessApiFromPortal(GraviteeContext.getExecutionContext(), API)).thenReturn(false);

        final Response response = target(API).path("links").request().get();

        assertEquals(NOT_FOUND_404, response.getStatus());
        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        assertEquals(1, errorResponse.getErrors().size());
        assertEquals("errors.api.notFound", errorResponse.getErrors().getFirst().getCode());
        verifyNoInteractions(pageService);
    }

    @Test
    public void should_return_not_found_for_api_links_when_api_lookup_fails() {
        when(accessControlService.canAccessApiFromPortal(GraviteeContext.getExecutionContext(), API)).thenThrow(
            new ApiNotFoundException(API)
        );

        final Response response = target(API).path("links").request().get();

        assertEquals(NOT_FOUND_404, response.getStatus());
        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        assertEquals(1, errorResponse.getErrors().size());
        assertEquals("errors.api.notFound", errorResponse.getErrors().getFirst().getCode());
        verifyNoInteractions(pageService);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "fr")
    public void should_get_accessible_api_links(String locale) {
        resetAllMocks();
        when(accessControlService.canAccessApiFromPortal(GraviteeContext.getExecutionContext(), API)).thenReturn(true);

        PageEntity sysFolder = new PageEntity();
        sysFolder.setId("SYS_FOLDER");
        sysFolder.setType("SYSTEM_FOLDER");
        sysFolder.setName("SYSTEM_FOLDER");
        sysFolder.setPublished(true);

        PageEntity unpublishedSysFolder = new PageEntity();
        unpublishedSysFolder.setId("UNPUBLISHED_SYS_FOLDER");
        unpublishedSysFolder.setType("SYSTEM_FOLDER");
        unpublishedSysFolder.setPublished(false);

        PageEntity linkSysFolder = new PageEntity();
        linkSysFolder.setId("LINK_SYS_FOLDER");
        linkSysFolder.setParentId("SYS_FOLDER");
        linkSysFolder.setType("LINK");
        linkSysFolder.setName("LINK");
        linkSysFolder.setContent("LINK_RES_REF");
        linkSysFolder.setPublished(true);
        Map<String, String> linkConf = new HashMap<>();
        linkConf.put(PageConfigurationKeys.LINK_RESOURCE_TYPE, "external");
        linkSysFolder.setConfiguration(linkConf);

        PageEntity swaggerSysFolder = new PageEntity();
        swaggerSysFolder.setId("SWAGGER_SYS_FOLDER");
        swaggerSysFolder.setParentId("SYS_FOLDER");
        swaggerSysFolder.setType("SWAGGER");
        swaggerSysFolder.setName("SWAGGER");
        swaggerSysFolder.setPublished(true);

        PageEntity folderSysFolder = new PageEntity();
        folderSysFolder.setId("FOLDER_SYS_FOLDER");
        folderSysFolder.setParentId("SYS_FOLDER");
        folderSysFolder.setType("FOLDER");
        folderSysFolder.setName("FOLDER");
        folderSysFolder.setPublished(true);

        PageEntity markdownFolderSysFolder = new PageEntity();
        markdownFolderSysFolder.setId("MARKDOWN_FOLDER_SYS_FOLDER");
        markdownFolderSysFolder.setParentId("FOLDER_SYS_FOLDER");
        markdownFolderSysFolder.setType("MARKDOWN");
        markdownFolderSysFolder.setName("MARKDOWN");
        markdownFolderSysFolder.setPublished(true);

        PageEntity markdownTemplate = new PageEntity();
        markdownTemplate.setId("MARKDOWN_TEMPLATE");
        markdownTemplate.setParentId("SYS_FOLDER");
        markdownTemplate.setType("MARKDOWN_TEMPLATE");
        markdownTemplate.setName("MARKDOWN_TEMPLATE");
        markdownTemplate.setPublished(true);

        PageEntity inaccessiblePage = new PageEntity();
        inaccessiblePage.setId("INACCESSIBLE_PAGE");
        inaccessiblePage.setParentId("SYS_FOLDER");
        inaccessiblePage.setType("MARKDOWN");
        inaccessiblePage.setName("INACCESSIBLE_PAGE");
        inaccessiblePage.setPublished(true);

        when(pageService.search(eq(GraviteeContext.getCurrentEnvironment()), any(PageQuery.class), eq(locale))).thenAnswer(
            (Answer<List<PageEntity>>) invocation -> {
                PageQuery pq = invocation.getArgument(1);
                if (PageType.SYSTEM_FOLDER.equals(pq.getType()) && API.equals(pq.getApi())) {
                    return Arrays.asList(sysFolder, unpublishedSysFolder);
                } else if ("SYS_FOLDER".equals(pq.getParent()) && API.equals(pq.getApi())) {
                    return Arrays.asList(linkSysFolder, swaggerSysFolder, folderSysFolder, markdownTemplate, inaccessiblePage);
                } else if ("FOLDER_SYS_FOLDER".equals(pq.getParent()) && API.equals(pq.getApi())) {
                    return Collections.singletonList(markdownFolderSysFolder);
                }
                return null;
            }
        );

        when(accessControlService.canAccessPageFromPortal(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(true);
        when(accessControlService.canAccessPageFromPortal(GraviteeContext.getExecutionContext(), inaccessiblePage)).thenReturn(false);

        final Response response = target(API).path("links").request().header(HttpHeaders.ACCEPT_LANGUAGE, locale).get();
        assertEquals(HttpStatusCode.OK_200, response.getStatus());

        final LinksResponse links = response.readEntity(LinksResponse.class);
        assertNotNull(links);
        Map<String, List<CategorizedLinks>> slots = links.getSlots();
        assertNotNull(slots);
        assertEquals(1, slots.size());

        List<CategorizedLinks> sysFolderList = slots.get("system_folder");
        assertNotNull(sysFolderList);
        assertEquals(2, sysFolderList.size());

        CategorizedLinks rootCat = sysFolderList.get(0);
        assertNotNull(rootCat);
        assertTrue(rootCat.getRoot());
        assertEquals("SYSTEM_FOLDER", rootCat.getCategory());
        List<Link> rootCatLinks = rootCat.getLinks();
        assertNotNull(rootCatLinks);
        assertEquals(2, rootCatLinks.size());
        Link rootCatLink = rootCatLinks.get(0);
        assertNotNull(rootCatLink);
        assertEquals("LINK", rootCatLink.getName());
        assertEquals("LINK_RES_REF", rootCatLink.getResourceRef());
        assertEquals(ResourceTypeEnum.EXTERNAL, rootCatLink.getResourceType());
        assertNull(rootCatLink.getFolder());
        Link rootCatSwagger = rootCatLinks.get(1);
        assertNotNull(rootCatSwagger);
        assertEquals("SWAGGER", rootCatSwagger.getName());
        assertEquals("SWAGGER_SYS_FOLDER", rootCatSwagger.getResourceRef());
        assertEquals(ResourceTypeEnum.PAGE, rootCatSwagger.getResourceType());

        CategorizedLinks folderCat = sysFolderList.get(1);
        assertNotNull(folderCat);
        assertFalse(folderCat.getRoot());
        assertEquals("FOLDER", folderCat.getCategory());
        List<Link> folderCatLinks = folderCat.getLinks();
        assertNotNull(folderCatLinks);
        assertEquals(1, folderCatLinks.size());
        Link folderCatMarkdown = folderCatLinks.get(0);
        assertNotNull(folderCatMarkdown);
        assertEquals("MARKDOWN", folderCatMarkdown.getName());
        assertEquals("MARKDOWN_FOLDER_SYS_FOLDER", folderCatMarkdown.getResourceRef());
        assertEquals(ResourceTypeEnum.PAGE, folderCatMarkdown.getResourceType());
    }

    @Test
    public void should_get_api_with_documentation_view() {
        portalNavigationItemsQueryService.initWith(
            List.of(
                PortalNavigationApi.builder()
                    .reference(PORTAL_REFERENCE)
                    .id(PortalNavigationItemId.random())
                    .organizationId("DEFAULT")
                    .environmentId(ENV_ID)
                    .title("Nav for " + API)
                    .area(PortalArea.TOP_NAVBAR)
                    .order(0)
                    .apiId(API)
                    .published(true)
                    .visibility(PortalVisibility.PUBLIC)
                    .segment(PortalNavigationItem.slugify("Nav for " + API).value())
                    .build()
            )
        );

        final Response response = target(API)
            .queryParam(PortalApiViewParam.QUERY_PARAM_NAME, PortalApiViewParam.DOCUMENTATION)
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());
        final Api responseApi = response.readEntity(Api.class);
        assertNotNull(responseApi);
    }

    @Test
    public void should_return_not_found_with_documentation_view_when_not_visible() {
        portalNavigationItemsQueryService.initWith(
            List.of(
                PortalNavigationApi.builder()
                    .reference(PORTAL_REFERENCE)
                    .id(PortalNavigationItemId.random())
                    .organizationId("DEFAULT")
                    .environmentId(ENV_ID)
                    .title("Nav for " + API)
                    .area(PortalArea.TOP_NAVBAR)
                    .order(0)
                    .apiId(API)
                    .published(true)
                    .visibility(PortalVisibility.PRIVATE)
                    .segment(PortalNavigationItem.slugify("Nav for " + API).value())
                    .build()
            )
        );

        final Response response = target(API)
            .queryParam(PortalApiViewParam.QUERY_PARAM_NAME, PortalApiViewParam.DOCUMENTATION)
            .request()
            .get();

        assertEquals(NOT_FOUND_404, response.getStatus());
        ErrorResponse errorResponse = response.readEntity(ErrorResponse.class);
        List<Error> errors = errorResponse.getErrors();
        assertNotNull(errors);
        assertEquals(1, errors.size());
        assertEquals("errors.api.notFound", errors.get(0).getCode());
    }

    @Test
    public void should_get_api_with_documentation_view_when_private_and_member() {
        portalNavigationItemsQueryService.initWith(
            List.of(
                PortalNavigationApi.builder()
                    .reference(PORTAL_REFERENCE)
                    .id(PortalNavigationItemId.random())
                    .organizationId("DEFAULT")
                    .environmentId(ENV_ID)
                    .title("Nav for " + API)
                    .area(PortalArea.TOP_NAVBAR)
                    .order(0)
                    .apiId(API)
                    .published(true)
                    .visibility(PortalVisibility.PRIVATE)
                    .segment(PortalNavigationItem.slugify("Nav for " + API).value())
                    .build()
            )
        );

        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("membership-" + USER_NAME + "-" + API)
                    .memberId(USER_NAME)
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.API)
                    .referenceId(API)
                    .build()
            )
        );

        final Response response = target(API)
            .queryParam(PortalApiViewParam.QUERY_PARAM_NAME, PortalApiViewParam.DOCUMENTATION)
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());
        final Api responseApi = response.readEntity(Api.class);
        assertNotNull(responseApi);
    }

    @Test
    public void should_not_include_plans_with_documentation_view_when_api_is_not_accessible() {
        givenPublicNavigationItemWithOnePublishedPlan();
        doReturn(false)
            .when(accessControlService)
            .canConsumeApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class));

        final Response response = target(API)
            .queryParam(PortalApiViewParam.QUERY_PARAM_NAME, PortalApiViewParam.DOCUMENTATION)
            .queryParam("include", "plans")
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());
        final List<Plan> plans = response.readEntity(Api.class).getPlans();
        assertTrue(plans == null || plans.isEmpty());
    }

    @Test
    public void should_include_plans_with_documentation_view_when_api_is_accessible() {
        givenPublicNavigationItemWithOnePublishedPlan();
        doReturn(true)
            .when(accessControlService)
            .canConsumeApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class));

        final Response response = target(API)
            .queryParam(PortalApiViewParam.QUERY_PARAM_NAME, PortalApiViewParam.DOCUMENTATION)
            .queryParam("include", "plans")
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());
        assertEquals(1, response.readEntity(Api.class).getPlans().size());
    }

    @Test
    void should_not_include_a_federated_mtls_plan_whose_product_is_not_confirmed_certificate_only() {
        givenPublicNavigationItemWithOnePublishedPlan();
        var federatedApi = FederatedApiEntity.builder().id(API).build();
        doReturn(federatedApi).when(apiSearchService).findGenericById(GraviteeContext.getExecutionContext(), API, false, false, true);
        doReturn(true)
            .when(accessControlService)
            .canConsumeApiFromPortal(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class));
        // A federated mTLS plan whose API and integration are unknown: its brokers cannot be resolved.
        planCrudService.initWith(
            List.of(
                io.gravitee.apim.core.plan.model.Plan.builder()
                    .id("A")
                    .referenceId(API)
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(FederatedPlan.builder().id("A").security(PlanSecurity.builder().type("mtls").build()).build())
                    .build()
            )
        );

        final Response response = target(API).queryParam("include", "plans").request().get();

        assertEquals(OK_200, response.getStatus());
        final List<Plan> plans = response.readEntity(Api.class).getPlans();
        assertTrue(plans == null || plans.isEmpty());
    }

    private void givenPublicNavigationItemWithOnePublishedPlan() {
        portalNavigationItemsQueryService.initWith(
            List.of(
                PortalNavigationApi.builder()
                    .reference(PORTAL_REFERENCE)
                    .id(PortalNavigationItemId.random())
                    .organizationId("DEFAULT")
                    .environmentId(ENV_ID)
                    .title("Nav for " + API)
                    .area(PortalArea.TOP_NAVBAR)
                    .order(0)
                    .apiId(API)
                    .published(true)
                    .visibility(PortalVisibility.PUBLIC)
                    .segment(PortalNavigationItem.slugify("Nav for " + API).value())
                    .build()
            )
        );

        PlanEntity plan = new PlanEntity();
        plan.setId("A");
        plan.setSecurity(PlanSecurityType.API_KEY);
        plan.setStatus(PlanStatus.PUBLISHED);
        doReturn(Set.of(plan))
            .when(planSearchService)
            .findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(true));
        doReturn(true).when(groupService).isUserAuthorizedToAccessApiData(any(), any(), any());
    }
}
