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

import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_PORTAL;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.PortalListingCrudServiceInMemory;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_listing.model.PortalListing;
import io.gravitee.apim.core.portal_listing.model.PortalListingApiEntry;
import io.gravitee.apim.core.portal_listing.model.PortalListingId;
import io.gravitee.apim.core.portal_listing.use_case.CreateOrUpdatePortalListingUseCase;
import io.gravitee.apim.core.portal_listing.use_case.GetPortalListingUseCase;
import io.gravitee.apim.core.portal_listing.use_case.ValidatePortalListingUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.PortalListingState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PortalListingsResourceTest extends AbstractResourceTest {

    private static final String PORTAL_HRID = "default-portal";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private CreateOrUpdatePortalListingUseCase createOrUpdatePortalListingUseCase;

    @Inject
    private ValidatePortalListingUseCase validatePortalListingUseCase;

    @Inject
    private GetPortalListingUseCase getPortalListingUseCase;

    @Inject
    private PortalListingCrudServiceInMemory portalListingCrudService;

    @BeforeEach
    void givenTheWriteStoresTheListing() {
        when(createOrUpdatePortalListingUseCase.execute(any())).thenAnswer(call -> {
            var input = call.getArgument(0, CreateOrUpdatePortalListingUseCase.Input.class);
            // APIM resolves the visibility the request leaves out: the stored listing holds it, the request does not.
            var apis = input
                .apis()
                .stream()
                .map(api -> new PortalListingApiEntry(api.apiHrid(), api.location(), api.order(), PortalVisibility.PUBLIC))
                .toList();
            var stored = PortalListing.of(input.listingId(), ENVIRONMENT, ORGANIZATION, input.portalId(), apis);
            when(getPortalListingUseCase.execute(any())).thenReturn(new GetPortalListingUseCase.Output(stored));
            return new CreateOrUpdatePortalListingUseCase.Output(input.listingId(), List.of());
        });
    }

    @AfterEach
    void tearDown() {
        reset(createOrUpdatePortalListingUseCase, validatePortalListingUseCase, getPortalListingUseCase, permissionService);
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/portals/" + PORTAL_HRID + "/listings";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_populated_state_when_validation_passes() {
            when(validatePortalListingUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalListingUseCase.Output(PortalListingId.of("00000000-0000-0000-0000-0000000000b1"), List.of())
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                verify(validatePortalListingUseCase).execute(any(CreateOrUpdatePortalListingUseCase.Input.class));
                verifyNoInteractions(createOrUpdatePortalListingUseCase);

                var state = response.readEntity(PortalListingState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getHrid()).isEqualTo("default-listing");
                    soft.assertThat(state.getPortalHrid()).isEqualTo(PORTAL_HRID);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000b1");
                    soft.assertThat(state.getApis()).hasSize(2);
                    soft.assertThat(state.getApis().get(0).getApiHrid()).isEqualTo("pets-api");
                    soft.assertThat(state.getErrors()).isNull();
                });
            }
        }

        @Test
        void should_return_state_with_errors_when_validation_fails() {
            when(validatePortalListingUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalListingUseCase.Output(
                    PortalListingId.of("00000000-0000-0000-0000-0000000000b1"),
                    List.of(Validator.Error.severe("Portal [%s] does not exist", "unknown"))
                )
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdatePortalListingUseCase);

                var state = response.readEntity(PortalListingState.class);
                assertThat(state.getErrors()).isNotNull();
                assertThat(state.getErrors().getSevere()).hasSize(1);
                assertThat(state.getErrors().getSevere().get(0)).contains("Portal").contains("unknown");
            }
        }

        @Test
        void should_return_400_when_hrid_is_missing() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("invalid-portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(validatePortalListingUseCase);
                verifyNoInteractions(createOrUpdatePortalListingUseCase);
            }
        }
    }

    @Nested
    class Run {

        @Test
        void should_create_or_update_portal_listing() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdatePortalListingUseCase).execute(any(CreateOrUpdatePortalListingUseCase.Input.class));

                var state = response.readEntity(PortalListingState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo(listingId().toString());
                    soft.assertThat(state.getHrid()).isEqualTo("default-listing");
                    soft.assertThat(state.getPortalHrid()).isEqualTo(PORTAL_HRID);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getApis()).hasSize(2);
                });
            }
        }

        @Test
        void should_answer_the_listing_as_stored_which_a_get_reads_back() throws Exception {
            String put;
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo("true");
                put = response.readEntity(String.class);
            }
            String get;
            try (var response = rootTarget().path("default-listing").request().get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                get = response.readEntity(String.class);
            }

            assertThat(JSON.readTree(put)).isEqualTo(JSON.readTree(get));
            assertThat(JSON.readValue(put, PortalListingState.class).getApis()).allSatisfy(api ->
                assertThat(api.getVisibility()).hasToString("PUBLIC")
            );
        }

        @Test
        void should_answer_the_request_when_the_caller_cannot_read_portals() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_PORTAL), eq(ENVIRONMENT), eq(READ))).thenReturn(false);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                var state = response.readEntity(PortalListingState.class);
                assertThat(state.getApis()).allSatisfy(api -> assertThat(api.getVisibility()).isNull());
                verifyNoInteractions(getPortalListingUseCase);
            }
        }

        @Test
        void should_return_400_when_validation_severe_error_raised() {
            doThrow(new ValidationDomainException("apis[0].location must start with '/'"))
                .when(createOrUpdatePortalListingUseCase)
                .execute(any());

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }
    }

    private static PortalListingId listingId() {
        return PortalListingId.of(
            HRIDToUUID.portalListing()
                .context(new ExecutionContext(ORGANIZATION, ENVIRONMENT))
                .portal(PORTAL_HRID)
                .hrid("default-listing")
                .id()
        );
    }

    @Nested
    class Authorization {

        private final ExecutionContext executionContext = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
        private final PortalId portalId = PortalId.of(HRIDToUUID.portal().context(executionContext).hrid(PORTAL_HRID).id());
        private final PortalListingId listingId = PortalListingId.of(
            HRIDToUUID.portalListing().context(executionContext).portal(PORTAL_HRID).hrid("default-listing").id()
        );

        @BeforeEach
        void setUp() {
            when(validatePortalListingUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalListingUseCase.Output(listingId, List.of())
            );
        }

        @AfterEach
        void tearDown() {
            portalListingCrudService.reset();
            reset(permissionService);
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_listing() {
            portalListingCrudService.initWith(List.of(PortalListing.of(listingId, ENVIRONMENT, ORGANIZATION, portalId, List.of())));
            deny(UPDATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdatePortalListingUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_listing() {
            portalListingCrudService.initWith(List.of(PortalListing.of(listingId, ENVIRONMENT, ORGANIZATION, portalId, List.of())));
            deny(UPDATE);

            assertThat(put(true)).isEqualTo(403);
            verify(validatePortalListingUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_listing_with_update_and_no_create() {
            portalListingCrudService.initWith(List.of(PortalListing.of(listingId, ENVIRONMENT, ORGANIZATION, portalId, List.of())));
            deny(CREATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdatePortalListingUseCase).execute(any());
        }

        @Test
        void should_create_a_new_listing_with_create_and_no_update() {
            deny(UPDATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdatePortalListingUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_listing() {
            deny(CREATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdatePortalListingUseCase, never()).execute(any());
        }

        private void deny(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_PORTAL), eq(ENVIRONMENT), eq(action))).thenReturn(false);
        }

        private int put(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-listing.json")))
            ) {
                return response.getStatus();
            }
        }
    }
}
