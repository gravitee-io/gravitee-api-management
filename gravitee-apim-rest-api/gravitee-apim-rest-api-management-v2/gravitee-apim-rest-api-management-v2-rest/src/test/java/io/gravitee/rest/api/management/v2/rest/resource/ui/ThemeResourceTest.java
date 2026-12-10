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
package io.gravitee.rest.api.management.v2.rest.resource.ui;

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.METHOD_NOT_ALLOWED_405;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import assertions.MAPIAssertions;
import com.fasterxml.jackson.databind.JsonNode;
import inmemory.ThemeCrudServiceInMemory;
import inmemory.ThemeQueryServiceInMemory;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.theme.model.ThemeType;
import io.gravitee.rest.api.management.v2.rest.model.PortalComponentDefinition;
import io.gravitee.rest.api.management.v2.rest.model.PortalCssDefinition;
import io.gravitee.rest.api.management.v2.rest.model.PortalDefinition;
import io.gravitee.rest.api.management.v2.rest.model.PortalNextDefinition;
import io.gravitee.rest.api.management.v2.rest.model.PortalNextDefinitionColor;
import io.gravitee.rest.api.management.v2.rest.model.PortalNextDefinitionFont;
import io.gravitee.rest.api.management.v2.rest.model.UpdateThemePortal;
import io.gravitee.rest.api.management.v2.rest.model.UpdateThemePortalNext;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.theme.portal.ThemeDefinition;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

public class ThemeResourceTest extends AbstractResourceTest {

    private static final String PNG_IMAGE =
        "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jrFYAAAAASUVORK5CYII=";
    private static final String SVG_IMAGE = "data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4=";
    private static final String CHANGED_SVG_IMAGE =
        "data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciPjwvc3ZnPg==";

    private final String ENVIRONMENT = "env-id";
    private final String THEME_ID = "theme-id";

    @Autowired
    private ThemeCrudServiceInMemory themeCrudService;

    @Autowired
    private ThemeQueryServiceInMemory themeQueryService;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/ui/themes/" + THEME_ID;
    }

    @BeforeEach
    void init() {
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENVIRONMENT);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        themeQueryService.reset();
        themeCrudService.reset();
    }

    @Test
    void should_return_405_when_getting_theme_by_id() {
        try (Response response = rootTarget().request().get()) {
            MAPIAssertions.assertThat(response).hasStatus(METHOD_NOT_ALLOWED_405);
        }
    }

    @Nested
    class UpdateTheme {

        @Test
        public void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(RolePermission.ENVIRONMENT_THEME),
                    eq(ENVIRONMENT),
                    eq(RolePermissionAction.UPDATE)
                )
            ).thenReturn(false);
            final Response response = rootTarget().request().put(Entity.json(new UpdateThemePortal().id(THEME_ID)));

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        public void should_not_update_if_path_theme_id_does_not_match_body() {
            final Response response = rootTarget().request().put(Entity.json(new UpdateThemePortal().id("another-id")));

            MAPIAssertions.assertThat(response)
                .hasStatus(BAD_REQUEST_400)
                .asError()
                .hasHttpStatus(BAD_REQUEST_400)
                .hasMessage("Theme update of theme [ " + THEME_ID + " ] is invalid.");
        }

        @Test
        void should_return_400_when_body_matches_no_or_several_theme_types() {
            try (Response response = rootTarget().request().put(Entity.json("{}"))) {
                MAPIAssertions.assertThat(response).hasStatus(BAD_REQUEST_400);
            }
        }

        @Test
        public void should_not_update_non_existing_theme() {
            final Response response = rootTarget().request().put(Entity.json(new UpdateThemePortal().id(THEME_ID)));
            MAPIAssertions.assertThat(response)
                .hasStatus(NOT_FOUND_404)
                .asError()
                .hasHttpStatus(NOT_FOUND_404)
                .hasMessage("Theme [ " + THEME_ID + " ] not found");
        }

        @Test
        public void should_not_update_theme_with_different_environment() {
            themeQueryService.initWith(List.of(aPortalTheme().toBuilder().referenceId("another-env").build()));
            themeCrudService.initWith(List.of(aPortalTheme().toBuilder().referenceId("another-env").build()));

            final Response response = rootTarget().request().put(Entity.json(new UpdateThemePortal().id(THEME_ID)));
            MAPIAssertions.assertThat(response)
                .hasStatus(NOT_FOUND_404)
                .asError()
                .hasHttpStatus(NOT_FOUND_404)
                .hasMessage("Theme [ " + THEME_ID + " ] not found");
        }

        @ParameterizedTest
        @CsvSource(
            {
                "PORTAL,logo",
                "PORTAL,optionalLogo",
                "PORTAL,favicon",
                "PORTAL,backgroundImage",
                "PORTAL_NEXT,logo",
                "PORTAL_NEXT,optionalLogo",
                "PORTAL_NEXT,favicon",
            }
        )
        void should_reject_mismatched_image_without_updating_theme(ThemeType type, String field) {
            var existingTheme = type == ThemeType.PORTAL ? aPortalTheme() : aPortalNextTheme();
            var expectedTheme = existingTheme.toBuilder().build();
            themeQueryService.initWith(List.of(existingTheme));
            themeCrudService.initWith(List.of(existingTheme));
            var definition = type == ThemeType.PORTAL ? Map.of("data", List.of()) : Map.of("customCss", "a new style");
            var updateTheme = Map.of(
                "id",
                THEME_ID,
                "type",
                type.name(),
                "name",
                "new name",
                "enabled",
                false,
                "definition",
                definition,
                field,
                "data:image/png;base64,PGh0bWw+PC9odG1sPg=="
            );

            try (Response response = rootTarget().request().put(Entity.json(updateTheme))) {
                MAPIAssertions.assertThat(response)
                    .hasStatus(BAD_REQUEST_400)
                    .asError()
                    .hasHttpStatus(BAD_REQUEST_400)
                    .hasMessage("Invalid theme image in " + field + ": image content does not match its declared media type");
            }
            assertThat(themeCrudService.storage()).containsExactly(expectedTheme);
        }

        @ParameterizedTest
        @EnumSource(value = ThemeType.class, names = { "PORTAL", "PORTAL_NEXT" })
        void should_update_name_and_colors_while_preserving_unchanged_legacy_svg_images(ThemeType type) {
            var existingTheme = aThemeWithImages(type, SVG_IMAGE);
            themeQueryService.initWith(List.of(existingTheme));
            themeCrudService.initWith(List.of(existingTheme));
            var definition = type == ThemeType.PORTAL
                ? Map.of("data", List.of(Map.of("name", "title", "css", List.of(Map.of("name", "background", "value", "#000")))))
                : Map.of("color", Map.of("primary", "#000"));
            var updateTheme = new HashMap<String, Object>(
                Map.of(
                    "id",
                    THEME_ID,
                    "type",
                    type.name(),
                    "name",
                    "Updated colors",
                    "enabled",
                    true,
                    "definition",
                    definition,
                    "logo",
                    SVG_IMAGE,
                    "optionalLogo",
                    SVG_IMAGE,
                    "favicon",
                    SVG_IMAGE
                )
            );
            if (type == ThemeType.PORTAL) {
                updateTheme.put("backgroundImage", SVG_IMAGE);
            }

            try (Response response = rootTarget().request().put(Entity.json(updateTheme))) {
                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(JsonNode.class)
                    .satisfies(theme -> {
                        assertThat(theme.path("name").asText()).isEqualTo("Updated colors");
                        assertThat(theme.path("logo").asText()).isEqualTo(SVG_IMAGE);
                        assertThat(theme.path("optionalLogo").asText()).isEqualTo(SVG_IMAGE);
                        assertThat(theme.path("favicon").asText()).isEqualTo(SVG_IMAGE);
                        var colorPath = type == ThemeType.PORTAL ? "/definition/data/0/css/0/value" : "/definition/color/primary";
                        assertThat(theme.at(colorPath).asText()).isEqualTo("#000");
                        if (type == ThemeType.PORTAL) {
                            assertThat(theme.path("backgroundImage").asText()).isEqualTo(SVG_IMAGE);
                        }
                    });
            }
            var storedTheme = themeCrudService.get(THEME_ID);
            assertThat(storedTheme.getName()).isEqualTo("Updated colors");
            assertThat(storedTheme.getLogo()).isEqualTo(SVG_IMAGE);
            assertThat(storedTheme.getOptionalLogo()).isEqualTo(SVG_IMAGE);
            assertThat(storedTheme.getFavicon()).isEqualTo(SVG_IMAGE);
            if (type == ThemeType.PORTAL) {
                assertThat(storedTheme.getBackgroundImage()).isEqualTo(SVG_IMAGE);
                assertThat(storedTheme.getDefinitionPortal().getData().getFirst().getCss().getFirst().getValue()).isEqualTo("#000");
            } else {
                assertThat(storedTheme.getDefinitionPortalNext().getColor().getPrimary()).isEqualTo("#000");
            }
        }

        @ParameterizedTest
        @CsvSource(
            {
                "PORTAL,logo,false",
                "PORTAL,optionalLogo,false",
                "PORTAL,favicon,false",
                "PORTAL,backgroundImage,false",
                "PORTAL_NEXT,logo,false",
                "PORTAL_NEXT,optionalLogo,false",
                "PORTAL_NEXT,favicon,false",
                "PORTAL,logo,true",
                "PORTAL,optionalLogo,true",
                "PORTAL,favicon,true",
                "PORTAL,backgroundImage,true",
                "PORTAL_NEXT,logo,true",
                "PORTAL_NEXT,optionalLogo,true",
                "PORTAL_NEXT,favicon,true",
            }
        )
        void should_reject_new_or_changed_svg_without_updating_theme(ThemeType type, String field, boolean replacingLegacyImage) {
            var existingTheme = aThemeWithImages(type, replacingLegacyImage ? SVG_IMAGE : null);
            var expectedTheme = existingTheme.toBuilder().build();
            themeQueryService.initWith(List.of(existingTheme));
            themeCrudService.initWith(List.of(existingTheme));
            var definition = type == ThemeType.PORTAL ? Map.of("data", List.of()) : Map.of("color", Map.of("primary", "#000"));
            var updateTheme = Map.of(
                "id",
                THEME_ID,
                "type",
                type.name(),
                "name",
                "Updated colors",
                "enabled",
                true,
                "definition",
                definition,
                field,
                CHANGED_SVG_IMAGE
            );

            try (Response response = rootTarget().request().put(Entity.json(updateTheme))) {
                MAPIAssertions.assertThat(response)
                    .hasStatus(BAD_REQUEST_400)
                    .asError()
                    .hasHttpStatus(BAD_REQUEST_400)
                    .hasMessage("Invalid theme image in " + field + ": unsupported image media type");
            }
            assertThat(themeCrudService.storage()).containsExactly(expectedTheme);
        }

        @Test
        public void should_update_portal_theme() {
            themeQueryService.initWith(List.of(aPortalTheme()));
            themeCrudService.initWith(List.of(aPortalTheme()));

            var updateTheme = (UpdateThemePortal) new UpdateThemePortal()
                .backgroundImage(PNG_IMAGE)
                .definition(
                    new PortalDefinition().data(
                        List.of(
                            new PortalComponentDefinition()
                                .name("title")
                                .css(List.of(new PortalCssDefinition().name("background").value("#000")))
                        )
                    )
                )
                .id(THEME_ID)
                .name("new name")
                .enabled(false)
                .logo(PNG_IMAGE)
                .optionalLogo(PNG_IMAGE)
                .favicon(PNG_IMAGE);

            final Response response = rootTarget().request().put(Entity.json(updateTheme));

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.Theme.class)
                .extracting(io.gravitee.rest.api.management.v2.rest.model.Theme::getThemePortal)
                .satisfies(theme -> {
                    assertThat(theme.getId()).isEqualTo(updateTheme.getId());
                    assertThat(theme.getName()).isEqualTo(updateTheme.getName());
                    assertThat(theme.getDefinition()).isEqualTo(updateTheme.getDefinition());
                    assertThat(theme.getEnabled()).isEqualTo(updateTheme.getEnabled());
                    assertThat(theme.getLogo()).isEqualTo(updateTheme.getLogo());
                    assertThat(theme.getOptionalLogo()).isEqualTo(updateTheme.getOptionalLogo());
                    assertThat(theme.getFavicon()).isEqualTo(updateTheme.getFavicon());
                    assertThat(theme.getBackgroundImage()).isEqualTo(updateTheme.getBackgroundImage());
                });
        }

        @Test
        public void should_update_portal_next_theme() {
            themeQueryService.initWith(List.of(aPortalNextTheme()));
            themeCrudService.initWith(List.of(aPortalNextTheme()));

            var updateTheme = (UpdateThemePortalNext) new UpdateThemePortalNext()
                .definition(
                    new PortalNextDefinition()
                        .color(new PortalNextDefinitionColor().primary("#666").secondary("#444"))
                        .font(new PortalNextDefinitionFont().fontFamily("Comic Sans"))
                        .customCss("a new style")
                )
                .id(THEME_ID)
                .name("new name")
                .enabled(false)
                .optionalLogo(PNG_IMAGE)
                .logo(PNG_IMAGE)
                .favicon(PNG_IMAGE);

            final Response response = rootTarget().request().put(Entity.json(updateTheme));

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.Theme.class)
                .extracting(io.gravitee.rest.api.management.v2.rest.model.Theme::getThemePortalNext)
                .satisfies(theme -> {
                    assertThat(theme.getId()).isEqualTo(updateTheme.getId());
                    assertThat(theme.getName()).isEqualTo(updateTheme.getName());
                    assertThat(theme.getDefinition()).isEqualTo(updateTheme.getDefinition());
                    assertThat(theme.getEnabled()).isEqualTo(updateTheme.getEnabled());
                    assertThat(theme.getLogo()).isEqualTo(updateTheme.getLogo());
                    assertThat(theme.getOptionalLogo()).isEqualTo(updateTheme.getOptionalLogo());
                    assertThat(theme.getFavicon()).isEqualTo(updateTheme.getFavicon());
                });
        }

        @Test
        public void should_update_enabled_theme() {
            var currentThemeEnabled = aPortalNextTheme().toBuilder().enabled(true).id("current-theme").build();
            var disabledTheme = aPortalNextTheme().toBuilder().enabled(false).build();

            themeQueryService.initWith(List.of(disabledTheme, currentThemeEnabled));
            themeCrudService.initWith(List.of(disabledTheme, currentThemeEnabled));

            var updateTheme = (UpdateThemePortalNext) new UpdateThemePortalNext()
                .definition(
                    new PortalNextDefinition()
                        .color(new PortalNextDefinitionColor().primary("#666").secondary("#444"))
                        .font(new PortalNextDefinitionFont().fontFamily("Comic Sans"))
                        .customCss("a new style")
                )
                .id(THEME_ID)
                .name("new name")
                .enabled(true)
                .logo(PNG_IMAGE)
                .optionalLogo(PNG_IMAGE);

            final Response response = rootTarget().request().put(Entity.json(updateTheme));

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.Theme.class)
                .extracting(io.gravitee.rest.api.management.v2.rest.model.Theme::getThemePortalNext)
                .satisfies(theme -> {
                    assertThat(theme.getId()).isEqualTo(updateTheme.getId());
                    assertThat(theme.getName()).isEqualTo(updateTheme.getName());
                    assertThat(theme.getDefinition()).isEqualTo(updateTheme.getDefinition());
                    assertThat(theme.getEnabled()).isEqualTo(updateTheme.getEnabled());
                    assertThat(theme.getLogo()).isEqualTo(updateTheme.getLogo());
                    assertThat(theme.getOptionalLogo()).isEqualTo(updateTheme.getOptionalLogo());
                });

            assertThat(themeCrudService.get(currentThemeEnabled.getId())).extracting(Theme::isEnabled).isEqualTo(false);
        }
    }

    private Theme aPortalTheme() {
        var portalDefinition = new ThemeDefinition();
        portalDefinition.setData(List.of());
        return Theme.builder()
            .id(THEME_ID)
            .name(THEME_ID)
            .type(ThemeType.PORTAL)
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .referenceId(ENVIRONMENT)
            .definitionPortal(portalDefinition)
            .createdAt(ZonedDateTime.now())
            .updatedAt(ZonedDateTime.now())
            .backgroundImage("hehe")
            .enabled(true)
            .build();
    }

    private Theme aThemeWithImages(ThemeType type, String image) {
        var theme = type == ThemeType.PORTAL ? aPortalTheme() : aPortalNextTheme();
        return theme
            .toBuilder()
            .logo(image)
            .optionalLogo(image)
            .favicon(image)
            .backgroundImage(type == ThemeType.PORTAL ? image : null)
            .build();
    }

    private Theme aPortalNextTheme() {
        var portalDefinition = io.gravitee.rest.api.model.theme.portalnext.ThemeDefinition.builder()
            .color(io.gravitee.rest.api.model.theme.portalnext.ThemeDefinition.Color.builder().primary("#fff").build())
            .build();
        return Theme.builder()
            .id(THEME_ID)
            .name(THEME_ID)
            .type(ThemeType.PORTAL_NEXT)
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .referenceId(ENVIRONMENT)
            .definitionPortalNext(portalDefinition)
            .createdAt(ZonedDateTime.now())
            .updatedAt(ZonedDateTime.now())
            .enabled(true)
            .build();
    }
}
