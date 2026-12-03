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
package io.gravitee.rest.api.portal.rest.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.gravitee.rest.api.model.settings.ConsoleSettingsEntity;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.PortalNext;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.portal.rest.model.ConfigurationPortalNext;
import io.gravitee.rest.api.portal.rest.model.ConfigurationResponse;
import java.io.IOException;
import java.util.stream.Stream;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ConfigurationMapperTest {

    private ConfigurationMapper configurationMapper;

    @BeforeEach
    public void setup() {
        configurationMapper = new ConfigurationMapper();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("provideParameters")
    public void convertPortalNextShouldReturnConfigurationPortalNextWithCorrectValues(
        String siteTitle,
        Boolean bannerEnabled,
        String bannerTitle,
        String bannerSubtitle,
        Boolean inputEnabled,
        Boolean expectedEnabled,
        String primaryButtonLabel,
        String primaryButtonTarget,
        String primaryButtonType,
        String primaryButtonVisibility,
        Boolean primaryButtonEnabled,
        String secondaryButtonLabel,
        String secondaryButtonTarget,
        String secondaryButtonType,
        String secondaryButtonVisibility,
        Boolean secondaryButtonEnabled
    ) {
        PortalNext portalNext = new PortalNext();
        portalNext.setSiteTitle(siteTitle);
        var banner = new PortalNext.Banner();
        banner.setEnabled(bannerEnabled);
        banner.setTitle(bannerTitle);
        banner.setSubtitle(bannerSubtitle);

        var primaryButton = new PortalNext.Banner.PrimaryButton();
        primaryButton.setEnabled(primaryButtonEnabled);
        primaryButton.setLabel(primaryButtonLabel);
        primaryButton.setTarget(primaryButtonTarget);
        primaryButton.setType(primaryButtonType);
        primaryButton.setVisibility(primaryButtonVisibility);

        banner.setPrimaryButton(primaryButton);

        var secondaryButton = new PortalNext.Banner.SecondaryButton();
        secondaryButton.setEnabled(secondaryButtonEnabled);
        secondaryButton.setLabel(secondaryButtonLabel);
        secondaryButton.setTarget(secondaryButtonTarget);
        secondaryButton.setType(secondaryButtonType);
        secondaryButton.setVisibility(secondaryButtonVisibility);

        banner.setSecondaryButton(secondaryButton);

        portalNext.setBanner(banner);
        portalNext.setAccess(new Enabled(inputEnabled));

        ConfigurationPortalNext configurationPortalNext = configurationMapper.convert(portalNext);

        Assertions.assertEquals(siteTitle, configurationPortalNext.getSiteTitle());
        Assertions.assertNotNull(configurationPortalNext.getBanner());
        Assertions.assertEquals(bannerTitle, configurationPortalNext.getBanner().getTitle());
        Assertions.assertEquals(bannerSubtitle, configurationPortalNext.getBanner().getSubtitle());
        Assertions.assertEquals(bannerEnabled, configurationPortalNext.getBanner().getEnabled());
        Assertions.assertNotNull(configurationPortalNext.getAccess());
        Assertions.assertEquals(expectedEnabled, configurationPortalNext.getAccess().getEnabled());

        Assertions.assertNotNull(configurationPortalNext.getBanner().getPrimaryButton());
        Assertions.assertEquals(primaryButtonEnabled, configurationPortalNext.getBanner().getPrimaryButton().getEnabled());
        Assertions.assertEquals(primaryButtonLabel, configurationPortalNext.getBanner().getPrimaryButton().getLabel());
        Assertions.assertNotNull(configurationPortalNext.getBanner().getPrimaryButton().getType());
        Assertions.assertEquals(primaryButtonType, configurationPortalNext.getBanner().getPrimaryButton().getType().getValue());
        Assertions.assertEquals(primaryButtonTarget, configurationPortalNext.getBanner().getPrimaryButton().getTarget());
        Assertions.assertNotNull(configurationPortalNext.getBanner().getPrimaryButton().getVisibility());
        Assertions.assertEquals(primaryButtonVisibility, configurationPortalNext.getBanner().getPrimaryButton().getVisibility().getValue());

        Assertions.assertNotNull(configurationPortalNext.getBanner().getSecondaryButton());
        Assertions.assertEquals(secondaryButtonEnabled, configurationPortalNext.getBanner().getSecondaryButton().getEnabled());
        Assertions.assertEquals(secondaryButtonLabel, configurationPortalNext.getBanner().getSecondaryButton().getLabel());
        Assertions.assertNotNull(configurationPortalNext.getBanner().getSecondaryButton().getType());
        Assertions.assertEquals(secondaryButtonType, configurationPortalNext.getBanner().getSecondaryButton().getType().getValue());
        Assertions.assertEquals(secondaryButtonTarget, configurationPortalNext.getBanner().getSecondaryButton().getTarget());
        Assertions.assertNotNull(configurationPortalNext.getBanner().getSecondaryButton().getVisibility());
        Assertions.assertEquals(
            secondaryButtonVisibility,
            configurationPortalNext.getBanner().getSecondaryButton().getVisibility().getValue()
        );
    }

    private static Stream<Arguments> provideParameters() {
        return Stream.of(
            Arguments.of(
                "Test Site Title",
                true,
                "Test Banner Title",
                "Test Banner Subtitle",
                true,
                true,
                "Primary button",
                "primary-target",
                "EXTERNAL",
                "PUBLIC",
                true,
                "Secondary button",
                "secondary-target",
                "EXTERNAL",
                "PRIVATE",
                false
            ),
            Arguments.of(
                "Test Site Title",
                false,
                "Test Banner Title",
                "Test Banner Subtitle",
                false,
                false,
                "Primary button",
                "primary-target",
                "EXTERNAL",
                "PUBLIC",
                true,
                "Secondary button",
                "secondary-target",
                "EXTERNAL",
                "PRIVATE",
                false
            )
        );
    }

    @Test
    public void testConvert() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        PortalSettingsEntity portalSettingsEntity = mapper.readValue(
            this.getClass().getResourceAsStream("portalSettingsEntity.json"),
            PortalSettingsEntity.class
        );
        ConsoleSettingsEntity consoleSettingsEntity = mapper.readValue(
            this.getClass().getResourceAsStream("consoleSettingsEntity.json"),
            ConsoleSettingsEntity.class
        );
        String expected = IOUtils.toString(this.getClass().getResourceAsStream("expectedPortalConfiguration.json"), "UTF-8");
        ConfigurationMapper configurationMapper = new ConfigurationMapper();
        ConfigurationResponse configuration = configurationMapper.convert(portalSettingsEntity, consoleSettingsEntity);

        mapper.setSerializationInclusion(Include.NON_NULL);
        mapper.configure(SerializationFeature.INDENT_OUTPUT, true);
        String configurationAsJSON = mapper.writeValueAsString(configuration);
        assertEquals(mapper.readTree(expected), mapper.readTree(configurationAsJSON));
    }

    @Test
    public void convertPortalNextShouldMapMtlsEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setMtls(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getMtls());
        Assertions.assertEquals(Boolean.TRUE, result.getMtls().getEnabled());

        portalNext.setMtls(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getMtls());
        Assertions.assertEquals(Boolean.FALSE, result.getMtls().getEnabled());

        portalNext.setMtls(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getMtls());
    }

    @Test
    public void convertPortalNextShouldMapAnalyticsEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setAnalytics(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getAnalytics());
        Assertions.assertEquals(Boolean.TRUE, result.getAnalytics().getEnabled());

        portalNext.setAnalytics(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getAnalytics());
        Assertions.assertEquals(Boolean.FALSE, result.getAnalytics().getEnabled());

        portalNext.setAnalytics(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getAnalytics());
    }

    @Test
    public void convertPortalNextShouldMapAiWorkspacesEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setAiWorkspaces(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getAiWorkspaces());
        Assertions.assertEquals(Boolean.TRUE, result.getAiWorkspaces().getEnabled());

        portalNext.setAiWorkspaces(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getAiWorkspaces());
        Assertions.assertEquals(Boolean.FALSE, result.getAiWorkspaces().getEnabled());

        portalNext.setAiWorkspaces(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getAiWorkspaces());
    }

    @Test
    public void should_map_skip_login_with_single_idp() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setSkipLoginWithSingleIdp(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getSkipLoginWithSingleIdp());
        Assertions.assertEquals(Boolean.TRUE, result.getSkipLoginWithSingleIdp().getEnabled());

        portalNext.setSkipLoginWithSingleIdp(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getSkipLoginWithSingleIdp());
        Assertions.assertEquals(Boolean.FALSE, result.getSkipLoginWithSingleIdp().getEnabled());

        portalNext.setSkipLoginWithSingleIdp(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getSkipLoginWithSingleIdp());
    }

    @Test
    public void should_map_csr_upload() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setCsrUpload(new Enabled(true));
        portalNext.setCertificateDownload(new Enabled(false));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertEquals(Boolean.TRUE, result.getCsrUpload().getEnabled());
        Assertions.assertEquals(Boolean.FALSE, result.getCertificateDownload().getEnabled());

        portalNext.setCsrUpload(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getCsrUpload());
    }

    @Test
    public void should_map_certificate_download() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.setCertificateDownload(new Enabled(true));
        portalNext.setCsrUpload(new Enabled(false));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertEquals(Boolean.TRUE, result.getCertificateDownload().getEnabled());
        Assertions.assertEquals(Boolean.FALSE, result.getCsrUpload().getEnabled());

        portalNext.setCertificateDownload(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getCertificateDownload());
    }

    @Test
    public void convertPortalNextShouldMapApplicationsMembershipEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.getApplications().getMembership().setEnabled(true);
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getEnabled());
        Assertions.assertEquals(Boolean.TRUE, result.getApplications().getMembership().getEnabled());

        portalNext.getApplications().getMembership().setEnabled(false);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getEnabled());
        Assertions.assertEquals(Boolean.FALSE, result.getApplications().getMembership().getEnabled());

        portalNext.getApplications().getMembership().setEnabled(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getApplications());
    }

    @Test
    public void convertPortalNextShouldMapApplicationsMembershipTransferOwnershipEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.getApplications().getMembership().setTransferOwnership(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getTransferOwnership());
        Assertions.assertEquals(Boolean.TRUE, result.getApplications().getMembership().getTransferOwnership().getEnabled());

        portalNext.getApplications().getMembership().setTransferOwnership(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getTransferOwnership());
        Assertions.assertEquals(Boolean.FALSE, result.getApplications().getMembership().getTransferOwnership().getEnabled());

        portalNext.getApplications().getMembership().setTransferOwnership(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getApplications());
    }

    @Test
    public void convertPortalNextShouldMapApplicationsMembershipInvitationsEnabled() {
        PortalNext portalNext = new PortalNext();
        portalNext.setAccess(new Enabled(false));

        portalNext.getApplications().getMembership().setInvitations(new Enabled(true));
        ConfigurationPortalNext result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getInvitations());
        Assertions.assertEquals(Boolean.TRUE, result.getApplications().getMembership().getInvitations().getEnabled());

        portalNext.getApplications().getMembership().setInvitations(new Enabled(false));
        result = configurationMapper.convert(portalNext);
        Assertions.assertNotNull(result.getApplications().getMembership().getInvitations());
        Assertions.assertEquals(Boolean.FALSE, result.getApplications().getMembership().getInvitations().getEnabled());

        portalNext.getApplications().getMembership().setInvitations(null);
        result = configurationMapper.convert(portalNext);
        Assertions.assertNull(result.getApplications());
    }
}
