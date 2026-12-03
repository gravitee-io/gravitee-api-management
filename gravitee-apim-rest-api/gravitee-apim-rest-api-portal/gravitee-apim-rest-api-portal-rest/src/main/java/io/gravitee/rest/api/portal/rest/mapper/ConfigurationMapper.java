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

import io.gravitee.rest.api.model.settings.*;
import io.gravitee.rest.api.model.settings.OpenAPIDocViewer;
import io.gravitee.rest.api.model.settings.PlanSettings;
import io.gravitee.rest.api.model.settings.PortalApplicationSettings;
import io.gravitee.rest.api.model.settings.PortalNext;
import io.gravitee.rest.api.portal.rest.model.*;
import io.gravitee.rest.api.portal.rest.model.Enabled;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
@Component
public class ConfigurationMapper {

    public ConfigurationResponse convert(PortalSettingsEntity portalConfigEntity, ConsoleSettingsEntity consoleSettingsEntity) {
        ConfigurationResponse configuration = new ConfigurationResponse();
        configuration.setAnalytics(convert(portalConfigEntity.getAnalytics()));
        configuration.setApiReview(convert(portalConfigEntity.getApiReview().getEnabled()));
        configuration.setApplication(convert(portalConfigEntity.getApplication()));
        configuration.setAuthentication(convert(portalConfigEntity.getAuthentication()));
        configuration.setDocumentation(convert(portalConfigEntity.getDocumentation()));
        configuration.setPlan(convert(portalConfigEntity.getPlan()));
        configuration.setPortal(convert(portalConfigEntity.getPortal(), portalConfigEntity.getApplication()));
        configuration.setPortalNext(convert(portalConfigEntity.getPortalNext()));
        configuration.setScheduler(convert(portalConfigEntity.getScheduler()));
        configuration.setRecaptcha(convert(portalConfigEntity.getReCaptcha()));
        configuration.setAlert(convert(consoleSettingsEntity.getAlert().getEnabled()));
        configuration.setOpenAPIDocViewer(convert(portalConfigEntity.getOpenAPIDocViewer()));
        return configuration;
    }

    ConfigurationPortalNext convert(PortalNext portalNext) {
        ConfigurationPortalNext configuration = new ConfigurationPortalNext();
        configuration.setSiteTitle(portalNext.getSiteTitle());
        configuration.setAccess(convert(portalNext.getAccess()));
        configuration.setBanner(convert(portalNext.getBanner()));
        configuration.setCatalog(convert(portalNext.getCatalog()));
        if (portalNext.getMtls() != null) {
            configuration.setMtls(convert(portalNext.getMtls()));
        }
        if (portalNext.getAnalytics() != null) {
            configuration.setAnalytics(convert(portalNext.getAnalytics()));
        }
        if (portalNext.getApplications() != null) {
            configuration.setApplications(convert(portalNext.getApplications()));
        }
        return configuration;
    }

    private ConfigurationPortalNextApplications convert(PortalNext.Applications applications) {
        if (applications.getMembership() == null) {
            return null;
        }
        ConfigurationPortalNextApplicationsMembership membership = convert(applications.getMembership());
        if (membership == null) {
            return null;
        }
        ConfigurationPortalNextApplications config = new ConfigurationPortalNextApplications();
        config.setMembership(membership);
        return config;
    }

    private ConfigurationPortalNextApplicationsMembership convert(PortalNext.Applications.Membership membership) {
        if (membership.getEnabled() == null && membership.getTransferOwnership() == null && membership.getInvitations() == null) {
            return null;
        }
        ConfigurationPortalNextApplicationsMembership config = new ConfigurationPortalNextApplicationsMembership();
        if (membership.getEnabled() != null) {
            config.setEnabled(membership.getEnabled());
        }
        if (membership.getTransferOwnership() != null) {
            config.setTransferOwnership(convert(membership.getTransferOwnership()));
        }
        if (membership.getInvitations() != null) {
            config.setInvitations(convert(membership.getInvitations()));
        }
        return config;
    }

    private ConfigurationPortalNextBanner convert(PortalNext.Banner banner) {
        ConfigurationPortalNextBanner configuration = new ConfigurationPortalNextBanner();
        if (!Objects.isNull(banner)) {
            configuration.setEnabled(banner.getEnabled());
            configuration.setTitle(banner.getTitle());
            configuration.setSubtitle(banner.getSubtitle());
            configuration.setPrimaryButton(convert(banner.getPrimaryButton()));
            configuration.setSecondaryButton(convert(banner.getSecondaryButton()));
        }
        return configuration;
    }

    private BannerButton convert(PortalNext.Banner.PrimaryButton primaryButton) {
        BannerButton button = new BannerButton();
        if (Objects.nonNull(primaryButton)) {
            button.enabled(primaryButton.getEnabled());
            button.label(primaryButton.getLabel());
            button.target(primaryButton.getTarget());
            button.type(convertBannerButtonType(primaryButton.getType()));
            button.visibility(convertBannerButtonVisibility(primaryButton.getVisibility()));
        }
        return button;
    }

    private BannerButton convert(PortalNext.Banner.SecondaryButton secondaryButton) {
        BannerButton button = new BannerButton();
        if (Objects.nonNull(secondaryButton)) {
            button.enabled(secondaryButton.getEnabled());
            button.label(secondaryButton.getLabel());
            button.target(secondaryButton.getTarget());
            button.type(convertBannerButtonType(secondaryButton.getType()));
            button.visibility(convertBannerButtonVisibility(secondaryButton.getVisibility()));
        }
        return button;
    }

    private BannerButton.TypeEnum convertBannerButtonType(String bannerButtonType) {
        try {
            return BannerButton.TypeEnum.fromValue(bannerButtonType);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private BannerButton.VisibilityEnum convertBannerButtonVisibility(String bannerButtonVisibility) {
        try {
            return BannerButton.VisibilityEnum.fromValue(bannerButtonVisibility);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private ConfigurationPortalNextCatalog convert(PortalNext.Catalog catalog) {
        ConfigurationPortalNextCatalog configuration = new ConfigurationPortalNextCatalog();
        if (!Objects.isNull(catalog)) {
            configuration.setViewMode(catalog.getViewMode());
            configuration.setCardTemplate(catalog.getCardTemplate());
            configuration.setPageContent(catalog.getPageContent());
            configuration.setTopContent(catalog.getTopContent());
            configuration.setBottomContent(catalog.getBottomContent());
            configuration.setDefaultDisplayMode(catalog.getDefaultDisplayMode());
            configuration.setListColumns(catalog.getListColumns());
            if (catalog.getPublished() != null) {
                configuration.setPublished(convert(catalog.getPublished()));
            }
            if (catalog.getCategoryFilter() != null) {
                configuration.setCategoryFilter(convert(catalog.getCategoryFilter()));
            }
            if (catalog.getCardsView() != null) {
                configuration.setCardsView(convert(catalog.getCardsView()));
            }
            if (catalog.getListView() != null) {
                configuration.setListView(convert(catalog.getListView()));
            }
            if (catalog.getTile() != null) {
                configuration.setTile(convert(catalog.getTile()));
            }
        }
        return configuration;
    }

    private ConfigurationPortalNextCatalogCategoryFilter convert(PortalNext.Catalog.CategoryFilter filter) {
        ConfigurationPortalNextCatalogCategoryFilter configuration = new ConfigurationPortalNextCatalogCategoryFilter();
        configuration.setEnabled(filter.getEnabled());
        configuration.setLabel(filter.getLabel());
        return configuration;
    }

    private ConfigurationPortalNextCatalogDisplayMode convert(PortalNext.Catalog.DisplayModeOption option) {
        ConfigurationPortalNextCatalogDisplayMode configuration = new ConfigurationPortalNextCatalogDisplayMode();
        configuration.setEnabled(option.getEnabled());
        configuration.setLabel(option.getLabel());
        return configuration;
    }

    private ConfigurationPortalNextCatalogTile convert(PortalNext.Catalog.Tile tile) {
        ConfigurationPortalNextCatalogTile configuration = new ConfigurationPortalNextCatalogTile();
        if (tile.getName() != null) {
            configuration.setName(convert(tile.getName()));
        }
        if (tile.getType() != null) {
            configuration.setType(convert(tile.getType()));
        }
        if (tile.getImage() != null) {
            configuration.setImage(convert(tile.getImage()));
        }
        if (tile.getVersion() != null) {
            configuration.setVersion(convert(tile.getVersion()));
        }
        if (tile.getDescription() != null) {
            configuration.setDescription(convert(tile.getDescription()));
        }
        if (tile.getStatus() != null) {
            configuration.setStatus(convert(tile.getStatus()));
        }
        if (tile.getOwner() != null) {
            configuration.setOwner(convert(tile.getOwner()));
        }
        return configuration;
    }

    private ConfigurationAnalytics convert(Analytics analytics) {
        ConfigurationAnalytics configuration = new ConfigurationAnalytics();
        configuration.setClientTimeout(analytics.getClientTimeout());
        return configuration;
    }

    private ConfigurationScheduler convert(PortalScheduler scheduler) {
        ConfigurationScheduler configuration = new ConfigurationScheduler();
        configuration.setNotificationsInSeconds(scheduler.getNotificationsInSeconds());
        return configuration;
    }

    private ConfigurationPortal convert(Portal portal, PortalApplicationSettings application) {
        ConfigurationPortal configuration = new ConfigurationPortal();
        configuration.setAnalytics(convert(portal.getAnalytics()));
        configuration.setApikeyHeader(portal.getApikeyHeader());
        configuration.setKafkaSaslMechanisms(portal.getKafkaSaslMechanisms());
        configuration.setApis(convert(portal.getApis()));
        configuration.setEntrypoint(portal.getEntrypoint());
        configuration.setUploadMedia(convert(portal.getUploadMedia()));
        configuration.setRating(convert(portal.getRating()));
        configuration.setSupport(convert(portal.getSupport()));
        configuration.setUserCreation(convert(portal.getUserCreation()));
        configuration.setHomepageTitle(portal.getHomepageTitle());

        PortalApplicationSettings.ApplicationTypes types = application.getTypes();
        if (
            (!application.getRegistration().getEnabled() && !types.getSimpleType().isEnabled()) ||
            (!types.getSimpleType().isEnabled() &&
                !types.getWebType().isEnabled() &&
                !types.getNativeType().isEnabled() &&
                !types.getBackendToBackendType().isEnabled() &&
                !types.getBrowserType().isEnabled())
        ) {
            configuration.setApplicationCreation(convert(false));
        } else {
            configuration.setApplicationCreation(convert(true));
        }

        return configuration;
    }

    private ConfigurationPortalUserCreation convert(Portal.PortalUserCreation userCreation) {
        ConfigurationPortalUserCreation configuration = new ConfigurationPortalUserCreation();
        configuration.setEnabled(userCreation.getEnabled());
        if (!Objects.isNull(userCreation.getAutomaticValidation())) {
            configuration.setAutomaticValidation(convert(userCreation.getAutomaticValidation()));
        }
        return configuration;
    }

    private ConfigurationPortalRating convert(Portal.PortalRating rating) {
        ConfigurationPortalRating configuration = new ConfigurationPortalRating();
        configuration.setComment(convert(rating.getComment()));
        configuration.setEnabled(rating.isEnabled());
        return configuration;
    }

    private ConfigurationPortalRatingComment convert(Portal.PortalRating.RatingComment comment) {
        ConfigurationPortalRatingComment configuration = new ConfigurationPortalRatingComment();
        configuration.setMandatory(comment.isMandatory());
        return configuration;
    }

    private ConfigurationPortalMedia convert(Portal.PortalUploadMedia uploadMedia) {
        ConfigurationPortalMedia configuration = new ConfigurationPortalMedia();
        configuration.setEnabled(uploadMedia.getEnabled());
        configuration.setMaxSizeInBytes(uploadMedia.getMaxSizeInOctet());
        return configuration;
    }

    private ConfigurationPortalApis convert(Portal.PortalApis apis) {
        ConfigurationPortalApis configuration = new ConfigurationPortalApis();
        configuration.setApiHeaderShowTags(convert(apis.getApiHeaderShowTags()));
        configuration.setApiHeaderShowCategories(convert(apis.getApiHeaderShowCategories()));
        configuration.setTilesMode(convert(apis.getTilesMode()));
        configuration.setDocumentationOnlyMode(convert(apis.getDocumentationOnlyMode()));
        configuration.setCategoryMode(convert(apis.getCategoryMode()));
        configuration.setPromotedApiMode(convert(apis.getPromotedApiMode()));
        return configuration;
    }

    private ConfigurationPortalAnalytics convert(Portal.PortalAnalytics analytics) {
        ConfigurationPortalAnalytics configuration = new ConfigurationPortalAnalytics();
        configuration.setEnabled(analytics.isEnabled());
        configuration.setTrackingId(analytics.getTrackingId());
        return configuration;
    }

    private ConfigurationPlan convert(PlanSettings plan) {
        ConfigurationPlan configuration = new ConfigurationPlan();
        configuration.setSecurity(convert(plan.getSecurity()));
        return configuration;
    }

    private ConfigurationPlanSecurity convert(PlanSettings.PlanSecurity security) {
        ConfigurationPlanSecurity configuration = new ConfigurationPlanSecurity();
        configuration.setApikey(convert(security.getApikey()));
        configuration.setSharedApiKey(convert(security.getSharedApiKey()));
        configuration.setJwt(convert(security.getJwt()));
        configuration.setMtls(convert(security.getMtls()));
        configuration.setKeyless(convert(security.getKeyless()));
        configuration.setOauth2(convert(security.getOauth2()));
        return configuration;
    }

    private ConfigurationDocumentation convert(Documentation documentation) {
        ConfigurationDocumentation configuration = new ConfigurationDocumentation();
        configuration.setUrl(documentation.getUrl());
        configuration.setPageNotFoundMessage(documentation.getPageNotFoundMessage());
        return configuration;
    }

    private ConfigurationAuthentication convert(PortalAuthentication authentication) {
        ConfigurationAuthentication configuration = new ConfigurationAuthentication();
        configuration.setForceLogin(convert(authentication.getForceLogin()));
        configuration.setLocalLogin(convert(authentication.getLocalLogin()));
        return configuration;
    }

    private ConfigurationApplication convert(PortalApplicationSettings application) {
        ConfigurationApplication configuration = new ConfigurationApplication();
        configuration.setRegistration(convert(application.getRegistration().getEnabled()));
        configuration.setTypes(convert(application.getTypes()));
        return configuration;
    }

    private ConfigurationApplicationTypes convert(PortalApplicationSettings.ApplicationTypes types) {
        ConfigurationApplicationTypes configuration = new ConfigurationApplicationTypes();
        configuration.setBackendToBackend(convert(types.getBackendToBackendType()));
        configuration.setBrowser(convert(types.getBrowserType()));
        configuration.setNative(convert(types.getNativeType()));
        configuration.setSimple(convert(types.getSimpleType()));
        configuration.setWeb(convert(types.getWebType()));

        return configuration;
    }

    private ConfigurationReCaptcha convert(PortalReCaptcha reCaptcha) {
        ConfigurationReCaptcha configuration = new ConfigurationReCaptcha();
        configuration.setEnabled(reCaptcha.getEnabled());
        configuration.setSiteKey(reCaptcha.getSiteKey());
        return configuration;
    }

    private ConfigurationOpenAPIDocViewer convert(OpenAPIDocViewer openAPIDocViewer) {
        ConfigurationOpenAPIDocViewer configuration = new ConfigurationOpenAPIDocViewer();
        if (openAPIDocViewer != null && openAPIDocViewer.getOpenAPIDocType() != null) {
            OpenAPIDocViewer.OpenAPIDocType docType = openAPIDocViewer.getOpenAPIDocType();
            ConfigurationOpenAPIDocType configDocType = new ConfigurationOpenAPIDocType();
            if (docType.getSwagger() != null) {
                configDocType.setSwagger(convert(docType.getSwagger()));
            }
            if (docType.getRedoc() != null) {
                configDocType.setRedoc(convert(docType.getRedoc()));
            }
            if (docType.getGravitee() != null) {
                configDocType.setGravitee(convert(docType.getGravitee()));
            }
            if (docType.getScalar() != null) {
                configDocType.setScalar(convert(docType.getScalar()));
            }
            if (docType.getRapidoc() != null) {
                configDocType.setRapidoc(convert(docType.getRapidoc()));
            }
            if (docType.getDefaultType() != null) {
                try {
                    configDocType.setDefaultType(ConfigurationOpenAPIDocType.DefaultTypeEnum.fromValue(docType.getDefaultType()));
                } catch (IllegalArgumentException ignored) {
                    // Unknown value: omit the field rather than crashing
                }
            }
            configuration.setOpenAPIDocType(configDocType);
        }
        return configuration;
    }

    private Enabled convert(Boolean enabled) {
        return new Enabled().enabled(enabled);
    }

    private Enabled convert(io.gravitee.rest.api.model.settings.Enabled enabledEntity) {
        return new Enabled().enabled(enabledEntity.isEnabled());
    }
}
