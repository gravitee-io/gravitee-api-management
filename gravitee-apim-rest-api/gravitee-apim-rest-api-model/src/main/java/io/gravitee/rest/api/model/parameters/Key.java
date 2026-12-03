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
package io.gravitee.rest.api.model.parameters;

import static io.gravitee.rest.api.model.parameters.KeyScope.*;
import static java.util.Collections.singletonList;

import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@Schema(enumAsRef = true)
public enum Key {
    COMPANY_NAME("company.name", "Gravitee.io", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    PORTAL_TOP_APIS("portal.top-apis", List.class, false, new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_ENTRYPOINT("portal.entrypoint", "https://api.company.com", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_TCP_PORT("portal.tcpPort", "4082", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_KAFKA_DOMAIN("portal.kafkaDomain", "{apiHost}", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_KAFKA_PORT("portal.kafkaPort", "9092", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_KAFKA_SASL_MECHANISMS(
        "portal.kafka.saslMechanisms",
        "PLAIN;SCRAM-SHA-256;SCRAM-SHA-512",
        List.class,
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION))
    ),
    PORTAL_APIKEY_HEADER("portal.apikey.header", "X-Gravitee-Api-Key", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_SUPPORT_ENABLED("portal.support.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_RATING_ENABLED("portal.rating.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_RATING_COMMENT_MANDATORY(
        "portal.rating.comment.mandatory",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_USERCREATION_ENABLED("portal.userCreation.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED(
        "portal.userCreation.automaticValidation.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_ANALYTICS_ENABLED(
        "portal.analytics.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_ANALYTICS_TRACKINGID("portal.analytics.trackingId", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_APIS_TILESMODE_ENABLED("portal.apis.tilesMode.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_APIS_DOCUMENTATIONONLYMODE_ENABLED(
        "portal.apis.documentationOnlyMode.enabled",
        Boolean.FALSE.toString(),
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),
    PORTAL_APIS_CATEGORY_ENABLED(
        "portal.apis.categoryMode.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_APIS_PROMOTED_API_ENABLED("portal.apis.promotedApiMode.enabled", "true", Set.of(ENVIRONMENT)),
    PORTAL_APIS_SHOW_TAGS_IN_APIHEADER(
        "portal.apis.apiheader.showtags.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_APIS_SHOW_CATEGORIES_IN_APIHEADER(
        "portal.apis.apiheader.showcategories.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_UPLOAD_MEDIA_ENABLED(
        "portal.uploadMedia.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_UPLOAD_MEDIA_MAXSIZE(
        "portal.uploadMedia.maxSizeInOctet",
        "1000000",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_URL("portal.url", new HashSet<>(Arrays.asList(ENVIRONMENT, SYSTEM))),
    PORTAL_HOMEPAGE_TITLE("portal.homepageTitle", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_SITE_TITLE("portal.next.siteTitle", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_CONFIG_TITLE(
        "portal.next.banner.title",
        "Welcome to Gravitee Developer Portal!",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_BANNER_CONFIG_SUBTITLE(
        "portal.next.banner.subtitle",
        "Discover powerful APIs to supercharge your projects.",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_BANNER_CONFIG_ENABLED("portal.next.banner.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_PRIMARY_BUTTON_ENABLED("portal.next.banner.primaryButton.enabled", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_PRIMARY_BUTTON_TARGET("portal.next.banner.primaryButton.target", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_PRIMARY_BUTTON_TYPE("portal.next.banner.primaryButton.type", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_PRIMARY_BUTTON_LABEL("portal.next.banner.primaryButton.label", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_PRIMARY_BUTTON_VISIBILITY("portal.next.banner.primaryButton.visibility", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_SECONDARY_BUTTON_ENABLED("portal.next.banner.secondaryButton.enabled", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_SECONDARY_BUTTON_TARGET("portal.next.banner.secondaryButton.target", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_SECONDARY_BUTTON_TYPE("portal.next.banner.secondaryButton.type", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_SECONDARY_BUTTON_LABEL("portal.next.banner.secondaryButton.label", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_BANNER_SECONDARY_BUTTON_VISIBILITY(
        "portal.next.banner.secondaryButton.visibility",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_ACCESS_ENABLED("portal.next.access.enabled", Boolean.FALSE.toString(), new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_COLOR_PRIMARY("portal.next.theme.color.primary", "#275CF6", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_COLOR_SECONDARY("portal.next.theme.color.secondary", "#2051B1", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_COLOR_TERTIARY("portal.next.theme.color.tertiary", "#275CF6", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_COLOR_ERROR("portal.next.theme.color.error", "#EE2623", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_COLOR_BACKGROUND_PAGE(
        "portal.next.theme.color.background.page",
        "#FFFFFF",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_THEME_COLOR_BACKGROUND_CARD(
        "portal.next.theme.color.background.card",
        "#ffffff",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_THEME_CUSTOM_CSS("portal.next.theme.customCss", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_THEME_FONT_FAMILY("portal.next.theme.font.family", "\"Roboto\", sans-serif", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_VIEW_MODE("portal.next.catalog.viewMode", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_MTLS_ENABLED("portal.next.mtls.enabled", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_ANALYTICS_ENABLED("portal.next.analytics.enabled", Boolean.FALSE.toString(), new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_ENABLED(
        "portal.next.applications.membership.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_TRANSFER_OWNERSHIP_ENABLED(
        "portal.next.applications.membership.transferOwnership.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_APPLICATIONS_MEMBERSHIP_INVITATIONS_ENABLED(
        "portal.next.applications.membership.invitations.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_SEARCH_FUZZY(
        "portal.next.catalog.fuzzySearch.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_DOCUMENTATION_DEFAULT_FOLDER_ID("portal.next.documentation.defaultFolderId", new HashSet<>(singletonList(ENVIRONMENT))),

    MANAGEMENT_TITLE("management.title", "Gravitee.io Management", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    MANAGEMENT_URL("management.url", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),

    PORTAL_AUTHENTICATION_FORCELOGIN_ENABLED(
        "portal.authentication.forceLogin.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_AUTHENTICATION_LOCALLOGIN_ENABLED(
        "portal.authentication.localLogin.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),

    PORTAL_SCHEDULER_TASKS("portal.scheduler.tasks", "10", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PORTAL_SCHEDULER_NOTIFICATIONS("portal.scheduler.notifications", "10", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    DOCUMENTATION_URL(
        "documentation.url",
        "https://documentation.gravitee.io/apim",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),

    DOCUMENTATION_PAGE_NOT_FOUND_MESSAGE("documentation.pageNotFoundMessage", "", new HashSet<>(List.of(ENVIRONMENT))),

    PLAN_SECURITY_MTLS_ENABLED("plan.security.mtls.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PLAN_SECURITY_JWT_ENABLED("plan.security.jwt.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PLAN_SECURITY_OAUTH2_ENABLED("plan.security.oauth2.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PLAN_SECURITY_APIKEY_ENABLED("plan.security.apikey.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED(
        "plan.security.apikey.allowCustom.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PLAN_SECURITY_APIKEY_CUSTOM_REUSE_ALLOWED(
        "plan.security.apikey.allowCustomReuse.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PLAN_SECURITY_APIKEY_SHARED_ALLOWED("plan.security.apikey.allowShared.enabled", Boolean.FALSE.toString(), Set.of(ENVIRONMENT, SYSTEM)),
    PLAN_SECURITY_KEYLESS_ENABLED("plan.security.keyless.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    PLAN_SECURITY_SUBSCRIPTION_ENABLED(
        "plan.security.subscription.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PLAN_SECURITY_PUSH_ENABLED("plan.security.push.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    OPEN_API_DOC_TYPE_SWAGGER_ENABLED(
        "open.api.doc.type.swagger.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_REDOC_ENABLED(
        "open.api.doc.type.redoc.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_GRAVITEE_ENABLED(
        "open.api.doc.type.gravitee.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_SCALAR_ENABLED(
        "open.api.doc.type.scalar.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_RAPIDOC_ENABLED(
        "open.api.doc.type.rapidoc.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_STOPLIGHT_ENABLED(
        "open.api.doc.type.stoplight.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    OPEN_API_DOC_TYPE_DEFAULT("open.api.doc.type.default", "Swagger", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    API_SCORE_ENABLED("api.score.enabled", Boolean.FALSE.toString(), new HashSet<>(singletonList(ENVIRONMENT))),
    API_QUALITY_METRICS_ENABLED(
        "api.quality.metrics.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_FUNCTIONAL_DOCUMENTATION_WEIGHT(
        "api.quality.metrics.functional.documentation.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_TECHNICAL_DOCUMENTATION_WEIGHT(
        "api.quality.metrics.technical.documentation.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_HEALTHCHECK_WEIGHT(
        "api.quality.metrics.healthcheck.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_DESCRIPTION_WEIGHT(
        "api.quality.metrics.description.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_DESCRIPTION_MIN_LENGTH(
        "api.quality.metrics.description.min.length",
        "100",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_LOGO_WEIGHT(
        "api.quality.metrics.logo.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_CATEGORIES_WEIGHT(
        "api.quality.metrics.categories.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_QUALITY_METRICS_LABELS_WEIGHT(
        "api.quality.metrics.labels.weight",
        "0",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),

    ALERT_ENABLED("alert.enabled", "true", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),

    LOGGING_DEFAULT_MAX_DURATION("logging.default.max.duration", "0", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    LOGGING_AUDIT_ENABLED("logging.audit.enabled", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    LOGGING_AUDIT_TRAIL_ENABLED(
        "logging.audit.trail.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    LOGGING_USER_DISPLAYED("logging.user.displayed", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    LOGGING_MESSAGE_SAMPLING_COUNT_DEFAULT("logging.messageSampling.count.default", "100", Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)),
    LOGGING_MESSAGE_SAMPLING_COUNT_LIMIT("logging.messageSampling.count.limit", "10", Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)),
    LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_DEFAULT(
        "logging.messageSampling.probabilistic.default",
        "0.01",
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),
    LOGGING_MESSAGE_SAMPLING_PROBABILISTIC_LIMIT(
        "logging.messageSampling.probabilistic.limit",
        "0.5",
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),
    LOGGING_MESSAGE_SAMPLING_TEMPORAL_DEFAULT(
        "logging.messageSampling.temporal.default",
        "PT1S",
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),
    LOGGING_MESSAGE_SAMPLING_TEMPORAL_LIMIT("logging.messageSampling.temporal.limit", "PT1S", Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)),
    LOGGING_MESSAGE_SAMPLING_WINDOWED_COUNT_DEFAULT(
        "logging.messageSampling.windowed_count.default",
        "1/PT10S",
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),
    LOGGING_MESSAGE_SAMPLING_WINDOWED_COUNT_LIMIT(
        "logging.messageSampling.windowed_count.limit",
        "1/PT1S",
        Set.of(ENVIRONMENT, ORGANIZATION, SYSTEM)
    ),

    ANALYTICS_CLIENT_TIMEOUT("analytics.client.timeout", "30000", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    APPLICATION_TYPE_SIMPLE_ENABLED(
        "application.types.simple.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    APPLICATION_TYPE_BROWSER_ENABLED(
        "application.types.browser.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    APPLICATION_TYPE_WEB_ENABLED("application.types.web.enabled", "true", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    APPLICATION_TYPE_NATIVE_ENABLED(
        "application.types.native.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    APPLICATION_TYPE_BACKEND_TO_BACKEND_ENABLED(
        "application.types.backend_to_backend.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    APPLICATION_REGISTRATION_ENABLED(
        "application.registration.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),

    API_REVIEW_ENABLED("api.review.enabled", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    KAFKA_PORT_ROUTING_ENABLED("console.kafka.portRouting.enabled", Boolean.FALSE.toString(), new HashSet<>(singletonList(ENVIRONMENT))),
    MAINTENANCE_MODE_ENABLED("maintenance.enabled", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    NEWSLETTER_ENABLED("newsletter.enabled", "true", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),

    PORTAL_RECAPTCHA_ENABLED(
        "portal.reCaptcha.enabled",
        Boolean.FALSE.toString(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_RECAPTCHA_SITE_KEY("portal.reCaptcha.siteKey", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    PORTAL_HTTP_CORS_ALLOW_ORIGIN(
        "http.api.portal.cors.allow-origin",
        "*",
        List.class,
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_HTTP_CORS_ALLOW_HEADERS(
        "http.api.portal.cors.allow-headers",
        "Cache-Control;Pragma;Origin;Authorization;Content-Type;X-Requested-With;If-Match;X-Xsrf-Token;X-Recaptcha-Token",
        List.class,
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_HTTP_CORS_ALLOW_METHODS(
        "http.api.portal.cors.allow-methods",
        "OPTIONS;GET;POST;PUT;DELETE;PATCH",
        List.class,
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_HTTP_CORS_EXPOSED_HEADERS(
        "http.api.portal.cors.exposed-headers",
        "ETag;X-Xsrf-Token",
        List.class,
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    PORTAL_HTTP_CORS_MAX_AGE("http.api.portal.cors.max-age", "1728000", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),

    EMAIL_ENABLED("email.enabled", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_HOST("email.host", "smtp.my.domain", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_PORT("email.port", "587", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_USERNAME("email.username", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_PASSWORD("email.password", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_PROTOCOL("email.protocol", "smtp", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_SUBJECT("email.subject", "[Gravitee.io] %s", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_FROM("email.from", "noreply@my.domain", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_BRANDED_SENDERS("email.branded_senders", "[]", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_PROPERTIES_AUTH_ENABLED("email.properties.auth", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),
    EMAIL_PROPERTIES_STARTTLS_ENABLE(
        "email.properties.starttls.enable",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)),
        true
    ),
    EMAIL_PROPERTIES_SSL_TRUST("email.properties.ssl.trust", new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM)), true),

    API_LABELS_DICTIONARY("api.labelsDictionary", List.class, new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))),
    API_PRIMARY_OWNER_MODE(
        "api.primary.owner.mode",
        ApiPrimaryOwnerMode.HYBRID.name(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    API_PRODUCT_PRIMARY_OWNER_MODE(
        "api.product.primary.owner.mode",
        ApiPrimaryOwnerMode.HYBRID.name(),
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),

    CONSOLE_AUTHENTICATION_LOCALLOGIN_ENABLED(
        "console.authentication.localLogin.enabled",
        "true",
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_SCHEDULER_TASKS("console.scheduler.tasks", "10", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_SCHEDULER_NOTIFICATIONS("console.scheduler.notifications", "10", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_RECAPTCHA_ENABLED("console.reCaptcha.enabled", Boolean.FALSE.toString(), new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_RECAPTCHA_SITE_KEY("console.reCaptcha.siteKey", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_HTTP_CORS_ALLOW_ORIGIN(
        "http.api.management.cors.allow-origin",
        "*",
        List.class,
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_HTTP_CORS_ALLOW_HEADERS(
        "http.api.management.cors.allow-headers",
        "Cache-Control;Pragma;Origin;Authorization;Content-Type;X-Requested-With;If-Match;X-Xsrf-Token;X-Recaptcha-Token",
        List.class,
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_HTTP_CORS_ALLOW_METHODS(
        "http.api.management.cors.allow-methods",
        "OPTIONS;GET;POST;PUT;DELETE;PATCH",
        List.class,
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_HTTP_CORS_EXPOSED_HEADERS(
        "http.api.management.cors.exposed-headers",
        "ETag;X-Xsrf-Token",
        List.class,
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_HTTP_CORS_MAX_AGE("http.api.management.cors.max-age", "1728000", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_USERCREATION_ENABLED("console.userCreation.enabled", "true", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_USERCREATION_AUTOMATICVALIDATION_ENABLED(
        "console.userCreation.automaticValidation.enabled",
        "true",
        new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))
    ),
    CONSOLE_SUPPORT_ENABLED("console.support.enabled", "true", new HashSet<>(Arrays.asList(ORGANIZATION, SYSTEM))),
    CONSOLE_DASHBOARDS_API_STATUS(
        "console.dashboards.apiStatus.enabled",
        "true",
        new HashSet<>(Arrays.asList(ENVIRONMENT, ORGANIZATION, SYSTEM))
    ),
    CONSOLE_SYSTEM_ROLE_EDITION_ENABLED("console.systemRoleEdition.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),

    CONSOLE_ANALYTICS_PENDO_ENABLED("console.analytics.pendo.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),
    CONSOLE_ANALYTICS_PENDO_API_KEY("console.analytics.pendo.apiKey", "", Set.of(SYSTEM)),
    CONSOLE_ANALYTICS_PENDO_ACCOUNT_ID("console.analytics.pendo.account.id", (String) null, Set.of(SYSTEM)),
    CONSOLE_ANALYTICS_PENDO_ACCOUNT_HRID("console.analytics.pendo.account.hrid", (String) null, Set.of(SYSTEM)),
    CONSOLE_ANALYTICS_PENDO_ACCOUNT_TYPE("console.analytics.pendo.account.type", (String) null, Set.of(SYSTEM)),

    CONSOLE_CUSTOMIZATION_TITLE("console.customization.title", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_FAVICON("console.customization.favicon", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_LOGO("console.customization.logo", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_THEME_MENUACTIVE("console.customization.theme.menuActive", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_THEME_MENUBACKGROUND("console.customization.theme.menuBackground", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_THEME_CTACONFIGURATION_CUSTOMEENTERPRISENAME(
        "console.customization.ctaConfiguration.customEnterpriseName",
        (String) null,
        Set.of(SYSTEM)
    ),
    CONSOLE_CUSTOMIZATION_THEME_CTACONFIGURATION_TITLE("console.customization.ctaConfiguration.title", (String) null, Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_THEME_CTACONFIGURATION_HIDEDAYS("console.customization.ctaConfiguration.hideDays", "true", Set.of(SYSTEM)),
    CONSOLE_CUSTOMIZATION_THEME_CTACONFIGURATION_TRIALBUTTONLABEL(
        "console.customization.ctaConfiguration.trialButtonLabel",
        (String) null,
        Set.of(SYSTEM)
    ),
    CONSOLE_CUSTOMIZATION_THEME_CTACONFIGURATION_TRIALURL("console.customization.ctaConfiguration.trialURL", (String) null, Set.of(SYSTEM)),
    CONSOLE_LICENSE_EXPIRATION_NOTIFICATION_ENABLED("console.licenseExpirationNotification.enabled", "true", Set.of(SYSTEM)),

    V4_EMULATION_ENGINE_DEFAULT("api.v2.emulateV4Engine.default", "yes", Set.of(SYSTEM)),

    ALERT_ENGINE_ENABLED("alerts.alert-engine.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),
    FEDERATION_ENABLED("integration.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),
    NEWTAI_ELGEN_ENABLED("newtai.elgen.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),

    INSTALLATION_TYPE("installation.type", "standalone", Set.of(SYSTEM)),
    TRIAL_INSTANCE("trialInstance.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),
    CLOUD_HOSTED_ENABLED("cloud-hosted.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),

    EXTERNAL_AUTH_ENABLED("auth.external.enabled", Boolean.FALSE.toString(), Set.of(SYSTEM)),
    EXTERNAL_AUTH_ACCOUNT_DELETION_ENABLED("auth.external.allowAccountDeletion", "true", Set.of(SYSTEM)),
    USER_GROUP_REQUIRED_ENABLED("userGroup.required.enabled", Boolean.FALSE.toString(), Set.of(ORGANIZATION, ENVIRONMENT)),

    KAFKA_CONSOLE_ENABLED("kafka.console.enabled", Boolean.FALSE.toString(), Set.of(KeyScope.SYSTEM)),

    PORTAL_NEXT_CATALOG_TILE_NAME_ENABLED("portal.next.catalog.tile.name.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TILE_TYPE_ENABLED("portal.next.catalog.tile.type.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TILE_IMAGE_ENABLED("portal.next.catalog.tile.image.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TILE_VERSION_ENABLED("portal.next.catalog.tile.version.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TILE_DESCRIPTION_ENABLED(
        "portal.next.catalog.tile.description.enabled",
        "true",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_CATALOG_TILE_STATUS_ENABLED("portal.next.catalog.tile.status.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TILE_OWNER_ENABLED("portal.next.catalog.tile.owner.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_CARD_TEMPLATE("portal.next.catalog.cardTemplate", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_PUBLISHED("portal.next.catalog.published", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_PAGE_CONTENT("portal.next.catalog.pageContent", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_TOP_CONTENT("portal.next.catalog.topContent", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_BOTTOM_CONTENT("portal.next.catalog.bottomContent", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_CATEGORY_FILTER_ENABLED(
        "portal.next.catalog.categoryFilter.enabled",
        "true",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_CATALOG_CATEGORY_FILTER_LABEL(
        "portal.next.catalog.categoryFilter.label",
        "Category",
        new HashSet<>(singletonList(ENVIRONMENT))
    ),
    PORTAL_NEXT_CATALOG_CARDS_VIEW_ENABLED("portal.next.catalog.cardsView.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_CARDS_VIEW_LABEL("portal.next.catalog.cardsView.label", "Cards", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_LIST_VIEW_ENABLED("portal.next.catalog.listView.enabled", "true", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_LIST_VIEW_LABEL("portal.next.catalog.listView.label", "List", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_DEFAULT_DISPLAY_MODE("portal.next.catalog.defaultDisplayMode", "grid", new HashSet<>(singletonList(ENVIRONMENT))),
    PORTAL_NEXT_CATALOG_LIST_COLUMNS(
        "portal.next.catalog.listColumns",
        "name,labels,category,version,mcp",
        new HashSet<>(singletonList(ENVIRONMENT))
    );

    final String key;
    String defaultValue;
    Class<?> type;

    @Getter
    boolean isOverridable = true;

    final Set<KeyScope> scopes;

    @Getter
    boolean isHiddenForTrial = false;

    Key(String key, Set<KeyScope> scopes) {
        this.key = key;
        this.scopes = scopes;
    }

    Key(String key, String defaultValue, Class<?> type, Set<KeyScope> scopes) {
        this.key = key;
        this.type = type;
        this.defaultValue = defaultValue;
        this.scopes = scopes;
    }

    Key(String key, Class<?> type, Set<KeyScope> scopes) {
        this.key = key;
        this.type = type;
        this.scopes = scopes;
    }

    Key(String key, Class<?> type, boolean isOverridable, Set<KeyScope> scopes) {
        this.key = key;
        this.type = type;
        this.isOverridable = isOverridable;
        this.scopes = scopes;
    }

    Key(String key, String defaultValue, Set<KeyScope> scopes) {
        this.key = key;
        this.defaultValue = defaultValue;
        this.scopes = scopes;
    }

    Key(String key, String defaultValue, Set<KeyScope> scopes, boolean isHiddenForTrial) {
        this.key = key;
        this.defaultValue = defaultValue;
        this.scopes = scopes;
        this.isHiddenForTrial = isHiddenForTrial;
    }

    Key(String key, Set<KeyScope> scopes, boolean isHiddenForTrial) {
        this.key = key;
        this.scopes = scopes;
        this.isHiddenForTrial = isHiddenForTrial;
    }

    public static Key findByKey(String value) {
        for (Key key : Key.values()) {
            if (key.key.equals(value)) {
                return key;
            }
        }
        throw new IllegalArgumentException(value + " is not a valid Key");
    }

    public String key() {
        return key;
    }

    public String defaultValue() {
        return defaultValue;
    }

    public Class<?> type() {
        return type;
    }

    public Set<KeyScope> scopes() {
        return scopes;
    }
}
