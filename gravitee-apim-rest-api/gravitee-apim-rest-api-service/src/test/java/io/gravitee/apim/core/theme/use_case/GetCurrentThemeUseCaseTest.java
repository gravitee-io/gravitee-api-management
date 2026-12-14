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
package io.gravitee.apim.core.theme.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fixtures.core.model.PortalFixtures;
import inmemory.InMemoryAlternative;
import inmemory.ParametersDomainServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.ThemeCrudServiceInMemory;
import inmemory.ThemeImageWriteValidatorInMemory;
import inmemory.ThemePortalNextAssetsDomainServiceInMemory;
import inmemory.ThemeQueryServiceInMemory;
import inmemory.ThemeServiceLegacyWrapperInMemory;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.theme.domain_service.DefaultThemeDomainService;
import io.gravitee.apim.core.theme.domain_service.ThemeDomainService;
import io.gravitee.apim.core.theme.domain_service.ThemePortalNextAssetsDomainService;
import io.gravitee.apim.core.theme.exception.ThemeTypeNotSupportedException;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.theme.model.ThemeType;
import io.gravitee.apim.core.theme.query_service.ThemeQueryService;
import io.gravitee.apim.infra.domain_service.theme.ThemePortalNextAssetsDomainServiceImpl;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.theme.portalnext.ThemeDefinition;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class GetCurrentThemeUseCaseTest {

    private final ExecutionContext EXECUTION_CONTEXT = GraviteeContext.getExecutionContext();

    private final ThemeDefinition EXPECTED_PORTAL_NEXT_THEME_DEFINITION = ThemeDefinition.builder()
        .color(
            ThemeDefinition.Color.builder()
                .primary("#fff")
                .secondary("#000")
                .tertiary("#111")
                .error("#222")
                .background(ThemeDefinition.Background.builder().page("#333").card("#444").build())
                .build()
        )
        .font(ThemeDefinition.Font.builder().fontFamily("Comic Sans").build())
        .customCss(".style { }")
        .build();

    ThemeCrudServiceInMemory themeCrudService = new ThemeCrudServiceInMemory();
    ParametersDomainServiceInMemory parametersDomainService = new ParametersDomainServiceInMemory();
    ThemeServiceLegacyWrapperInMemory themeServiceLegacyWrapper = new ThemeServiceLegacyWrapperInMemory();
    ThemeQueryServiceInMemory themeQueryServiceInMemory = new ThemeQueryServiceInMemory(themeCrudService);
    ThemePortalNextAssetsDomainServiceInMemory themePortalNextAssetsDomainService = new ThemePortalNextAssetsDomainServiceInMemory();
    PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();

    DefaultThemeDomainService defaultThemeDomainService;
    GetCurrentThemeUseCase cut;

    @BeforeEach
    void setUp() {
        parametersDomainService.initWith(
            List.of(
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_PRIMARY.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getPrimary())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_SECONDARY.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getSecondary())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_TERTIARY.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getTertiary())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_ERROR.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getError())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_PAGE.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getBackground().getPage())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_CARD.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getBackground().getCard())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_CUSTOM_CSS.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getCustomCss())
                    .build(),
                Parameter.builder()
                    .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .key(Key.PORTAL_NEXT_THEME_FONT_FAMILY.key())
                    .value(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getFont().getFontFamily())
                    .build()
            )
        );

        defaultThemeDomainService = new DefaultThemeDomainService(
            parametersDomainService,
            new ThemeDomainService(themeCrudService, new ThemeImageWriteValidatorInMemory()),
            themeServiceLegacyWrapper,
            themePortalNextAssetsDomainService
        );
        cut = new GetCurrentThemeUseCase(themeQueryServiceInMemory, defaultThemeDomainService, portalCrudService, themeCrudService);
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            parametersDomainService,
            themeCrudService,
            themeServiceLegacyWrapper,
            themeQueryServiceInMemory,
            portalCrudService
        ).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_return_existing_portal_next_theme() {
        themeCrudService.initWith(List.of(aPortalNextTheme(true)));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));
        assertThat(result).extracting(GetCurrentThemeUseCase.Output::result).isEqualTo(aPortalNextTheme(true));
    }

    @Test
    void should_return_existing_portal_theme() {
        themeCrudService.initWith(List.of(aPortalTheme(true)));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL, EXECUTION_CONTEXT));
        assertThat(result).extracting(GetCurrentThemeUseCase.Output::result).isEqualTo(aPortalTheme(true));
    }

    @Test
    void should_return_default_portal_next_theme() {
        themeCrudService.initWith(List.of(aPortalNextTheme(false)));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));
        assertThat(result)
            .extracting(GetCurrentThemeUseCase.Output::result)
            .satisfies(res -> {
                var defaultPortalTheme = defaultThemeDomainService.getDefaultTheme(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT);

                assertThat(res.getId()).isNotBlank();
                assertThat(res.getName()).isEqualTo(defaultPortalTheme.getName());
                assertThat(res.getDefinitionPortalNext()).isEqualTo(defaultPortalTheme.getDefinitionPortalNext());
                assertThat(res.isEnabled()).isEqualTo(true);
                assertThat(res.getCreatedAt()).isNotNull();
                assertThat(res.getUpdatedAt()).isNotNull();
            });

        assertThat(themeCrudService.storage()).hasSize(2).contains(result.result());
    }

    @Test
    void should_return_default_portal_theme() {
        themeCrudService.initWith(List.of(aPortalTheme(false)));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL, EXECUTION_CONTEXT));
        assertThat(result)
            .extracting(GetCurrentThemeUseCase.Output::result)
            .satisfies(res -> {
                assertThat(res.getId()).isEqualTo("portal-default-theme");
            });
    }

    @Test
    void should_return_portal_referenced_theme_when_portal_id_provided() {
        var portalTheme = aPortalNextTheme(false).toBuilder().id("portal-attached-theme").build();
        var envWideTheme = aPortalNextTheme(true).toBuilder().id("env-enabled-theme").build();
        themeCrudService.initWith(List.of(portalTheme, envWideTheme));
        var portal = aPortalIn(EXECUTION_CONTEXT.getEnvironmentId()).withActiveThemeId("portal-attached-theme");
        portalCrudService.initWith(List.of(portal));

        var result = cut.execute(
            GetCurrentThemeUseCase.Input.builder()
                .type(ThemeType.PORTAL_NEXT)
                .executionContext(EXECUTION_CONTEXT)
                .portalId(portal.getId())
                .build()
        );

        assertThat(result.result().getId()).isEqualTo("portal-attached-theme");
    }

    @Test
    void should_fall_back_to_enabled_theme_when_portal_has_no_active_theme() {
        var envWideTheme = aPortalNextTheme(true);
        themeCrudService.initWith(List.of(envWideTheme));
        var portal = aPortalIn(EXECUTION_CONTEXT.getEnvironmentId());
        portalCrudService.initWith(List.of(portal));

        var result = cut.execute(
            GetCurrentThemeUseCase.Input.builder()
                .type(ThemeType.PORTAL_NEXT)
                .executionContext(EXECUTION_CONTEXT)
                .portalId(portal.getId())
                .build()
        );

        assertThat(result.result()).isEqualTo(envWideTheme);
    }

    @Test
    void should_fall_back_to_enabled_theme_when_portal_id_unknown() {
        var envWideTheme = aPortalNextTheme(true);
        themeCrudService.initWith(List.of(envWideTheme));

        var result = cut.execute(
            GetCurrentThemeUseCase.Input.builder()
                .type(ThemeType.PORTAL_NEXT)
                .executionContext(EXECUTION_CONTEXT)
                .portalId(PortalId.of("00000000-0000-0000-0000-0000000000ff"))
                .build()
        );

        assertThat(result.result()).isEqualTo(envWideTheme);
    }

    @Test
    void should_complete_omitted_values_with_defaults_for_portal_next_theme() {
        themeCrudService.initWith(List.of(aPortalNextThemeWithOnlyPrimaryColor("#ee000a")));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));

        assertThat(result.result().getDefinitionPortalNext()).isEqualTo(defaultDefinitionWithPrimaryColor("#ee000a"));
    }

    @Test
    void should_complete_omitted_values_of_the_theme_attached_to_the_portal() {
        themeCrudService.initWith(List.of(aPortalNextThemeWithOnlyPrimaryColor("#ee000a")));
        var portal = aPortalIn(EXECUTION_CONTEXT.getEnvironmentId()).withActiveThemeId("portal-next-theme");
        portalCrudService.initWith(List.of(portal));

        var result = cut.execute(
            GetCurrentThemeUseCase.Input.builder()
                .type(ThemeType.PORTAL_NEXT)
                .executionContext(EXECUTION_CONTEXT)
                .portalId(portal.getId())
                .build()
        );

        assertThat(result.result().getDefinitionPortalNext()).isEqualTo(defaultDefinitionWithPrimaryColor("#ee000a"));
    }

    @Test
    void should_treat_blank_values_as_omitted() {
        var blankDefinition = ThemeDefinition.builder()
            .color(
                ThemeDefinition.Color.builder()
                    .primary("#ee000a")
                    .secondary("")
                    .tertiary(" ")
                    .error("")
                    .background(ThemeDefinition.Background.builder().page("").card(" ").build())
                    .build()
            )
            .font(ThemeDefinition.Font.builder().fontFamily("").build())
            .build();
        themeCrudService.initWith(List.of(aPortalNextTheme(true).toBuilder().definitionPortalNext(blankDefinition).build()));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));

        assertThat(result.result().getDefinitionPortalNext()).isEqualTo(defaultDefinitionWithPrimaryColor("#ee000a"));
    }

    @Test
    void should_complete_a_portal_next_theme_without_definition() {
        themeCrudService.initWith(List.of(aPortalNextTheme(true).toBuilder().definitionPortalNext(null).build()));

        var result = cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));

        assertThat(result.result().getDefinitionPortalNext()).isEqualTo(
            defaultDefinitionWithPrimaryColor(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor().getPrimary())
        );
    }

    @Test
    void should_not_persist_completed_values() {
        themeCrudService.initWith(List.of(aPortalNextThemeWithOnlyPrimaryColor("#ee000a")));

        cut.execute(new GetCurrentThemeUseCase.Input(ThemeType.PORTAL_NEXT, EXECUTION_CONTEXT));

        assertThat(themeCrudService.storage()).containsExactly(aPortalNextThemeWithOnlyPrimaryColor("#ee000a"));
    }

    private Portal aPortalIn(String environmentId) {
        return PortalFixtures.aPortal(
            PortalId.of("00000000-0000-0000-0000-0000000000a1"),
            environmentId,
            "organization-id",
            "Default Portal"
        );
    }

    private Theme aPortalTheme(boolean enabled) {
        var portalDefinition = new io.gravitee.rest.api.model.theme.portal.ThemeDefinition();
        portalDefinition.setData(List.of());

        return Theme.builder()
            .id("portal-theme")
            .name("a portal theme")
            .type(ThemeType.PORTAL)
            .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .definitionPortal(portalDefinition)
            .enabled(enabled)
            .build();
    }

    private Theme aPortalNextTheme(boolean enabled) {
        return Theme.builder()
            .id("portal-next-theme")
            .name("a portal next theme")
            .type(ThemeType.PORTAL_NEXT)
            .referenceId(EXECUTION_CONTEXT.getEnvironmentId())
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .definitionPortalNext(
                ThemeDefinition.builder()
                    .color(
                        ThemeDefinition.Color.builder()
                            .primary("#aaa")
                            .secondary("#bbb")
                            .tertiary("#ccc")
                            .error("#ddd")
                            .background(ThemeDefinition.Background.builder().page("#eee").card("#fafafa").build())
                            .build()
                    )
                    .font(ThemeDefinition.Font.builder().fontFamily("Arial").build())
                    .build()
            )
            .enabled(enabled)
            .build();
    }

    private Theme aPortalNextThemeWithOnlyPrimaryColor(String primaryColor) {
        return aPortalNextTheme(true)
            .toBuilder()
            .definitionPortalNext(ThemeDefinition.builder().color(ThemeDefinition.Color.builder().primary(primaryColor).build()).build())
            .build();
    }

    private ThemeDefinition defaultDefinitionWithPrimaryColor(String primaryColor) {
        var defaultColor = EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getColor();
        return ThemeDefinition.builder()
            .color(
                ThemeDefinition.Color.builder()
                    .primary(primaryColor)
                    .secondary(defaultColor.getSecondary())
                    .tertiary(defaultColor.getTertiary())
                    .error(defaultColor.getError())
                    .background(defaultColor.getBackground())
                    .build()
            )
            .font(EXPECTED_PORTAL_NEXT_THEME_DEFINITION.getFont())
            .build();
    }
}
