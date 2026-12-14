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
package io.gravitee.apim.core.theme.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.parameters.domain_service.ParametersDomainService;
import io.gravitee.apim.core.theme.exception.ThemeTypeNotSupportedException;
import io.gravitee.apim.core.theme.model.NewTheme;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.theme.model.ThemeType;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.theme.portalnext.ThemeDefinition;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
public class DefaultThemeDomainService {

    private final ParametersDomainService parametersDomainService;
    private final ThemeDomainService themeDomainService;
    private final ThemeServiceLegacyWrapper themeServiceLegacyWrapper;
    private final ThemePortalNextAssetsDomainService themePortalNextAssetsDomainService;

    private static final List<Key> PORTAL_NEXT_THEME_KEYS = List.of(
        Key.PORTAL_NEXT_THEME_COLOR_PRIMARY,
        Key.PORTAL_NEXT_THEME_COLOR_SECONDARY,
        Key.PORTAL_NEXT_THEME_COLOR_TERTIARY,
        Key.PORTAL_NEXT_THEME_COLOR_ERROR,
        Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_PAGE,
        Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_CARD,
        Key.PORTAL_NEXT_THEME_CUSTOM_CSS,
        Key.PORTAL_NEXT_THEME_FONT_FAMILY
    );

    public Theme getDefaultTheme(ThemeType themeType, ExecutionContext executionContext) {
        if (Objects.requireNonNull(themeType) == ThemeType.PORTAL_NEXT) {
            return this.getPortalNextDefaultTheme(executionContext);
        }

        throw new ThemeTypeNotSupportedException(themeType.name());
    }

    /**
     * Fills the font and colors a PORTAL_NEXT theme omits with the environment defaults.
     * The result is meant for display: persisting it would make an automation-managed theme drift from its source.
     */
    public Theme completeWithDefaults(Theme theme, ExecutionContext executionContext) {
        if (theme.getType() != ThemeType.PORTAL_NEXT) {
            return theme;
        }

        var definition = Objects.requireNonNullElseGet(theme.getDefinitionPortalNext(), ThemeDefinition::new);
        var color = Objects.requireNonNullElseGet(definition.getColor(), ThemeDefinition.Color::new);
        var background = Objects.requireNonNullElseGet(color.getBackground(), ThemeDefinition.Background::new);
        var font = Objects.requireNonNullElseGet(definition.getFont(), ThemeDefinition.Font::new);

        var isComplete = Stream.of(
            color.getPrimary(),
            color.getSecondary(),
            color.getTertiary(),
            color.getError(),
            background.getPage(),
            background.getCard(),
            font.getFontFamily()
        ).noneMatch(DefaultThemeDomainService::isOmitted);
        if (isComplete) {
            return theme;
        }

        var defaults = getPortalNextDefaultDefinition(executionContext);
        var defaultColor = defaults.getColor();
        var defaultBackground = defaultColor.getBackground();

        return theme
            .toBuilder()
            .definitionPortalNext(
                ThemeDefinition.builder()
                    .color(
                        ThemeDefinition.Color.builder()
                            .primary(valueOrDefault(color.getPrimary(), defaultColor.getPrimary()))
                            .secondary(valueOrDefault(color.getSecondary(), defaultColor.getSecondary()))
                            .tertiary(valueOrDefault(color.getTertiary(), defaultColor.getTertiary()))
                            .error(valueOrDefault(color.getError(), defaultColor.getError()))
                            .background(
                                ThemeDefinition.Background.builder()
                                    .page(valueOrDefault(background.getPage(), defaultBackground.getPage()))
                                    .card(valueOrDefault(background.getCard(), defaultBackground.getCard()))
                                    .build()
                            )
                            .build()
                    )
                    .customCss(definition.getCustomCss())
                    .font(
                        ThemeDefinition.Font.builder()
                            .fontFamily(valueOrDefault(font.getFontFamily(), defaults.getFont().getFontFamily()))
                            .build()
                    )
                    .build()
            )
            .build();
    }

    public Theme createAndEnableDefaultTheme(ThemeType themeType, ExecutionContext executionContext) {
        if (ThemeType.PORTAL_NEXT.equals(themeType)) {
            var defaultTheme = this.getDefaultTheme(themeType, executionContext);
            return this.themeDomainService.create(
                NewTheme.builder()
                    .referenceId(defaultTheme.getReferenceId())
                    .referenceType(defaultTheme.getReferenceType())
                    .name(defaultTheme.getName())
                    .definitionPortalNext(defaultTheme.getDefinitionPortalNext())
                    .type(ThemeType.PORTAL_NEXT)
                    .enabled(true)
                    .logo(defaultTheme.getLogo())
                    .favicon(defaultTheme.getFavicon())
                    .build()
            );
        } else if (ThemeType.PORTAL.equals(themeType)) {
            return this.themeServiceLegacyWrapper.getCurrentOrCreateDefaultPortalTheme(executionContext);
        }

        throw new ThemeTypeNotSupportedException(themeType.name());
    }

    private Theme getPortalNextDefaultTheme(ExecutionContext executionContext) {
        return Theme.builder()
            .type(ThemeType.PORTAL_NEXT)
            .name("Default Portal Next Theme")
            .referenceId(executionContext.getEnvironmentId())
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .logo(themePortalNextAssetsDomainService.getPortalNextLogo())
            .favicon(themePortalNextAssetsDomainService.getPortalNextFavicon())
            .definitionPortalNext(getPortalNextDefaultDefinition(executionContext))
            .build();
    }

    private ThemeDefinition getPortalNextDefaultDefinition(ExecutionContext executionContext) {
        Map<Key, String> parameters = parametersDomainService.getEnvironmentParameters(executionContext, PORTAL_NEXT_THEME_KEYS);

        return ThemeDefinition.builder()
            .color(
                ThemeDefinition.Color.builder()
                    .primary(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_PRIMARY))
                    .secondary(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_SECONDARY))
                    .tertiary(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_TERTIARY))
                    .error(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_ERROR))
                    .background(
                        ThemeDefinition.Background.builder()
                            .card(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_CARD))
                            .page(parameters.get(Key.PORTAL_NEXT_THEME_COLOR_BACKGROUND_PAGE))
                            .build()
                    )
                    .build()
            )
            .customCss(parameters.get(Key.PORTAL_NEXT_THEME_CUSTOM_CSS))
            .font(ThemeDefinition.Font.builder().fontFamily(parameters.get(Key.PORTAL_NEXT_THEME_FONT_FAMILY)).build())
            .build();
    }

    private static boolean isOmitted(String value) {
        return value == null || value.isBlank();
    }

    private static String valueOrDefault(String value, String defaultValue) {
        return isOmitted(value) ? defaultValue : value;
    }
}
