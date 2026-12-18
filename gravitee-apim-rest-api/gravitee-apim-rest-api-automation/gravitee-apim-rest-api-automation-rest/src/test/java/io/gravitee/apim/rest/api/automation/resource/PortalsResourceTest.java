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
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_THEME;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.PortalFixtures;
import inmemory.PortalCrudServiceInMemory;
import io.gravitee.apim.core.portal.model.NavigationPath;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalNavigationStructure;
import io.gravitee.apim.core.portal.use_case.CreateOrUpdatePortalUseCase;
import io.gravitee.apim.core.portal.use_case.ValidatePortalUseCase;
import io.gravitee.apim.core.theme.exception.ThemeNotFoundException;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.PortalNavigationPath;
import io.gravitee.apim.rest.api.automation.model.PortalState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermission;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class PortalsResourceTest extends AbstractResourceTest {

    @Inject
    private CreateOrUpdatePortalUseCase createOrUpdatePortalUseCase;

    @Inject
    private ValidatePortalUseCase validatePortalUseCase;

    @Inject
    private PortalCrudServiceInMemory portalCrudService;

    @AfterEach
    void tearDown() {
        reset(createOrUpdatePortalUseCase, validatePortalUseCase);
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/portals";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_populated_state_without_calling_use_case() {
            when(validatePortalUseCase.execute(any())).thenAnswer(inv -> {
                var input = (CreateOrUpdatePortalUseCase.Input) inv.getArgument(0);
                return new ValidatePortalUseCase.Output(input.portalId(), input.name(), input.structure(), null, List.of());
            });

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdatePortalUseCase);

                var state = response.readEntity(PortalState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getHrid()).isEqualTo("default-portal");
                    soft.assertThat(state.getName()).isEqualTo("Default Portal");
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getId()).isNotBlank();
                });
            }
        }

        @Test
        void should_echo_navigation_in_dry_run() {
            when(validatePortalUseCase.execute(any())).thenAnswer(inv -> {
                var input = (CreateOrUpdatePortalUseCase.Input) inv.getArgument(0);
                return new ValidatePortalUseCase.Output(input.portalId(), input.name(), input.structure(), null, List.of());
            });

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-with-navigation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdatePortalUseCase);

                var state = response.readEntity(PortalState.class);
                assertThat(state.getNavigation())
                    .extracting(PortalNavigationPath::getPath)
                    .containsExactly("/projects/alpha", "/projects/alpha/docs");
                assertThat(state.getNavigation()).first().extracting(PortalNavigationPath::getDisplayName).isEqualTo("Alpha");
            }
        }

        @Test
        void should_return_400_when_hrid_is_missing() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("invalid-portal.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdatePortalUseCase);
                verifyNoInteractions(validatePortalUseCase);
            }
        }
    }

    @Nested
    class Run {

        @Test
        void should_create_or_update_portal() {
            var persisted = PortalFixtures.aPortal(
                PortalId.of("00000000-0000-0000-0000-0000000000a1"),
                ENVIRONMENT,
                ORGANIZATION,
                "Default Portal"
            );
            when(createOrUpdatePortalUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalUseCase.Output(persisted, PortalNavigationStructure.empty(), null, List.of())
            );

            try (var response = rootTarget().request().accept(MediaType.APPLICATION_JSON_TYPE).put(Entity.json(readJSON("portal.json")))) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdatePortalUseCase).execute(any(CreateOrUpdatePortalUseCase.Input.class));

                var state = response.readEntity(PortalState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000a1");
                    soft.assertThat(state.getHrid()).isEqualTo("default-portal");
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getName()).isEqualTo("Default Portal");
                    soft.assertThat(state.getNavigation()).isNullOrEmpty();
                });
            }
        }

        @Test
        void should_pass_navigation_to_use_case_and_echo_in_response() {
            var persisted = PortalFixtures.aPortal(
                PortalId.of("00000000-0000-0000-0000-0000000000a1"),
                ENVIRONMENT,
                ORGANIZATION,
                "Default Portal"
            );
            var echoed = List.of(
                new NavigationPath("/projects", null),
                new NavigationPath("/projects/alpha", "Alpha"),
                new NavigationPath("/projects/alpha/docs", null)
            );
            when(createOrUpdatePortalUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalUseCase.Output(persisted, PortalNavigationStructure.ofTopNavbar(echoed), null, List.of())
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-with-navigation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);

                var inputCaptor = ArgumentCaptor.forClass(CreateOrUpdatePortalUseCase.Input.class);
                verify(createOrUpdatePortalUseCase).execute(inputCaptor.capture());
                assertThat(inputCaptor.getValue().structure().forArea(PortalArea.TOP_NAVBAR))
                    .extracting(NavigationPath::path)
                    .containsExactly("/projects/alpha", "/projects/alpha/docs");
                assertThat(inputCaptor.getValue().structure().forArea(PortalArea.TOP_NAVBAR).get(0).displayName()).isEqualTo("Alpha");

                var state = response.readEntity(PortalState.class);
                assertThat(state.getNavigation())
                    .extracting(PortalNavigationPath::getPath)
                    .containsExactly("/projects", "/projects/alpha", "/projects/alpha/docs");
                assertThat(state.getNavigation()).element(1).extracting(PortalNavigationPath::getDisplayName).isEqualTo("Alpha");
                assertThat(state.getStructure()).isNotNull();
                assertThat(state.getStructure().getTopNavbar())
                    .extracting(PortalNavigationPath::getPath)
                    .containsExactly("/projects", "/projects/alpha", "/projects/alpha/docs");
            }
        }

        @Test
        void should_accept_structure_field_and_use_it_as_top_navbar() {
            var persisted = PortalFixtures.aPortal(
                PortalId.of("00000000-0000-0000-0000-0000000000a1"),
                ENVIRONMENT,
                ORGANIZATION,
                "Default Portal"
            );
            when(createOrUpdatePortalUseCase.execute(any())).thenAnswer(inv -> {
                var input = (CreateOrUpdatePortalUseCase.Input) inv.getArgument(0);
                return new CreateOrUpdatePortalUseCase.Output(persisted, input.structure(), null, List.of());
            });

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-with-structure.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);

                var inputCaptor = ArgumentCaptor.forClass(CreateOrUpdatePortalUseCase.Input.class);
                verify(createOrUpdatePortalUseCase).execute(inputCaptor.capture());
                assertThat(inputCaptor.getValue().structure().forArea(PortalArea.TOP_NAVBAR))
                    .extracting(NavigationPath::path)
                    .containsExactly("/projects/alpha", "/projects/alpha/docs");
            }
        }

        @Test
        void should_answer_404_when_the_active_theme_does_not_exist() {
            when(createOrUpdatePortalUseCase.execute(any())).thenThrow(new ThemeNotFoundException("ghost-theme"));

            try (var response = rootTarget().request().accept(MediaType.APPLICATION_JSON_TYPE).put(Entity.json(readJSON("portal.json")))) {
                assertThat(response.getStatus()).isEqualTo(404);
                assertThat(response.readEntity(String.class)).contains("Theme [ ghost-theme ] not found");
            }
        }

        @Test
        void should_report_on_a_dry_run_the_severe_errors_the_write_would_answer() {
            when(validatePortalUseCase.execute(any())).thenAnswer(inv -> {
                var input = (CreateOrUpdatePortalUseCase.Input) inv.getArgument(0);
                return new ValidatePortalUseCase.Output(
                    input.portalId(),
                    input.name(),
                    input.structure(),
                    null,
                    List.of(Validator.Error.severe("Theme [ ghost-theme ] not found"))
                );
            });

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.readEntity(PortalState.class).getErrors().getSevere()).containsExactly(
                    "Theme [ ghost-theme ] not found"
                );
            }
        }

        @Test
        void should_reject_when_both_structure_and_navigation_are_present() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-with-both-structure-and-navigation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdatePortalUseCase);
                verifyNoInteractions(validatePortalUseCase);
            }
        }

        @Test
        void should_echo_both_structure_and_deprecated_navigation_in_response() {
            var persisted = PortalFixtures.aPortal(
                PortalId.of("00000000-0000-0000-0000-0000000000a1"),
                ENVIRONMENT,
                ORGANIZATION,
                "Default Portal"
            );
            var echoed = List.of(new NavigationPath("/x", null));
            when(createOrUpdatePortalUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalUseCase.Output(persisted, PortalNavigationStructure.ofTopNavbar(echoed), null, List.of())
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-with-structure.json")))
            ) {
                var state = response.readEntity(PortalState.class);
                assertThat(state.getNavigation()).extracting(PortalNavigationPath::getPath).containsExactly("/x");
                assertThat(state.getStructure()).isNotNull();
                assertThat(state.getStructure().getTopNavbar()).extracting(PortalNavigationPath::getPath).containsExactly("/x");
            }
        }
    }

    @Nested
    class Authorization {

        private final ExecutionContext executionContext = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
        private final PortalId portalId = PortalId.of(HRIDToUUID.portal().context(executionContext).hrid("default-portal").id());
        private final String themeId = HRIDToUUID.portalTheme().context(executionContext).hrid("default-theme").id();

        @BeforeEach
        void setUp() {
            var output = new CreateOrUpdatePortalUseCase.Output(
                PortalFixtures.aPortal(portalId, ENVIRONMENT, ORGANIZATION, "Default Portal"),
                PortalNavigationStructure.empty(),
                null,
                List.of()
            );
            when(createOrUpdatePortalUseCase.execute(any())).thenReturn(output);
            when(validatePortalUseCase.execute(any())).thenReturn(
                new ValidatePortalUseCase.Output(portalId, "Default Portal", PortalNavigationStructure.empty(), null, List.of())
            );
        }

        @AfterEach
        void tearDown() {
            portalCrudService.reset();
            reset(permissionService);
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_portal() {
            givenPortal(null);
            deny(ENVIRONMENT_PORTAL, UPDATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_portal() {
            givenPortal(null);
            deny(ENVIRONMENT_PORTAL, UPDATE);

            assertThat(put(readJSON("portal.json"), true)).isEqualTo(403);
            verify(validatePortalUseCase, never()).execute(any());
        }

        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        void should_return_403_when_the_caller_cannot_read_portals(boolean dryRun) {
            givenPortal(null);
            deny(ENVIRONMENT_PORTAL, READ);

            assertThat(put(readJSON("portal.json"), dryRun)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_portal_with_update_and_no_create() {
            givenPortal(null);
            deny(ENVIRONMENT_PORTAL, CREATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(200);
            verify(createOrUpdatePortalUseCase).execute(any());
        }

        @Test
        void should_create_a_new_portal_with_create_and_no_update() {
            deny(ENVIRONMENT_PORTAL, UPDATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(200);
            verify(createOrUpdatePortalUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_portal() {
            deny(ENVIRONMENT_PORTAL, CREATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_themes_and_the_import_activates_one() {
            givenPortal(null);
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(portalWithActiveTheme("default-theme"), false)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_themes_and_the_import_activates_one() {
            givenPortal(null);
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(portalWithActiveTheme("default-theme"), true)).isEqualTo(403);
            verify(validatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_themes_and_a_new_portal_activates_one() {
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(portalWithActiveTheme("default-theme"), false)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_themes_and_the_import_deactivates_the_active_one() {
            givenPortal(themeId);
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(403);
            verify(createOrUpdatePortalUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_portal_without_theme_rights_when_the_active_theme_is_unchanged() {
            givenPortal(themeId);
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(portalWithActiveTheme("default-theme"), false)).isEqualTo(200);
            verify(createOrUpdatePortalUseCase).execute(any());
        }

        @Test
        void should_update_the_portal_without_theme_rights_when_no_theme_is_involved() {
            givenPortal(null);
            deny(ENVIRONMENT_THEME, UPDATE);

            assertThat(put(readJSON("portal.json"), false)).isEqualTo(200);
            verify(createOrUpdatePortalUseCase).execute(any());
        }

        private void givenPortal(String activeThemeId) {
            portalCrudService.initWith(
                List.of(PortalFixtures.aPortal(portalId, ENVIRONMENT, ORGANIZATION, "Default Portal").withActiveThemeId(activeThemeId))
            );
        }

        private void deny(RolePermission permission, RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(permission), eq(ENVIRONMENT), eq(action))).thenReturn(false);
        }

        private String portalWithActiveTheme(String themeHrid) {
            return "{\"hrid\": \"default-portal\", \"name\": \"Default Portal\", \"activeThemeHrid\": \"" + themeHrid + "\"}";
        }

        private int put(String spec, boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(spec))
            ) {
                return response.getStatus();
            }
        }
    }
}
