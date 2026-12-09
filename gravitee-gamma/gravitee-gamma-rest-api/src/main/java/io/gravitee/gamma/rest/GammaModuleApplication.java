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
package io.gravitee.gamma.rest;

import com.fasterxml.jackson.core.util.JacksonFeature;
import io.gravitee.gamma.rest.resources.GammaRootResource;
import io.gravitee.gamma.rest.resources.GammaTechnicalDomainExceptionMapper;
import io.gravitee.gamma.rest.resources.GammaUIResource;
import io.gravitee.gamma.rest.resources.OpenAPIResource;
import io.gravitee.gamma.rest.resources.ParamExceptionMapper;
import io.gravitee.gamma.rest.resources.UnknownPropertyExceptionMapper;
import io.gravitee.gamma.rest.resources.credential.CredentialResource;
import io.gravitee.gamma.rest.resources.credential.CredentialsResource;
import io.gravitee.gamma.rest.resources.gravitee_plugin.AgentProviderPluginResource;
import io.gravitee.gamma.rest.resources.gravitee_plugin.PluginResource;
import io.gravitee.gamma.rest.resources.gravitee_plugin.PolicyPluginResource;
import io.gravitee.gamma.rest.resources.gravitee_plugin.ResourcePluginResource;
import io.gravitee.gamma.rest.resources.guardrail.GuardrailResource;
import io.gravitee.gamma.rest.resources.guardrail.GuardrailVersionConflictExceptionMapper;
import io.gravitee.gamma.rest.resources.guardrail.GuardrailsResource;
import io.gravitee.gamma.rest.resources.live_session.LiveSessionResource;
import io.gravitee.gamma.rest.resources.live_session.LiveSessionsResource;
import io.gravitee.gamma.rest.resources.live_session.exception.LiveSessionAlreadyRunningExceptionMapper;
import io.gravitee.gamma.rest.resources.observability.GammaObservabilityResource;
import io.gravitee.gamma.rest.resources.observability.analytics.AnalyticsDefinitionResource;
import io.gravitee.gamma.rest.resources.observability.analytics.AnalyticsResource;
import io.gravitee.gamma.rest.resources.observability.capabilities.ObservabilityCapabilitiesResource;
import io.gravitee.gamma.rest.resources.observability.dashboards.ObservabilityDashboardResource;
import io.gravitee.gamma.rest.resources.observability.dashboards.ObservabilityDashboardsResource;
import io.gravitee.gamma.rest.resources.observability.dashboards.exception.DashboardVersionConflictExceptionMapper;
import io.gravitee.gamma.rest.resources.observability.filters.ObservabilityFiltersResource;
import io.gravitee.gamma.rest.resources.observability.logs.LogsResource;
import io.gravitee.gamma.rest.resources.observability.logs.exception.LogsExportForbiddenExceptionMapper;
import io.gravitee.gamma.rest.resources.observability.metricdefinitions.MetricDefinitionResource;
import io.gravitee.gamma.rest.resources.observability.metricdefinitions.MetricDefinitionsResource;
import io.gravitee.gamma.rest.resources.tracing.TracingResource;
import io.gravitee.rest.api.management.rest.provider.BadRequestExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.ByteArrayOutputStreamWriter;
import io.gravitee.rest.api.management.rest.provider.ConflictDomainExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.ConstraintValidationExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.EnumParamConverterProvider;
import io.gravitee.rest.api.management.rest.provider.JsonMappingExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.ManagementExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.NotAllowedDomainExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.NotAllowedExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.NotFoundDomainExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.NotFoundExceptionMapper;
import io.gravitee.rest.api.management.rest.provider.PayloadInputBodyReader;
import io.gravitee.rest.api.management.rest.provider.ThrowableMapper;
import io.gravitee.rest.api.management.rest.provider.ValidationDomainExceptionMapper;
import io.gravitee.rest.api.rest.filter.GraviteeContextResponseFilter;
import io.gravitee.rest.api.rest.filter.GraviteeLicenseFilter;
import io.gravitee.rest.api.rest.filter.MaintenanceFilter;
import io.gravitee.rest.api.rest.filter.PermissionsFilter;
import io.gravitee.rest.api.rest.filter.SecurityContextFilter;
import io.gravitee.rest.api.rest.filter.UriBuilderRequestFilter;
import org.glassfish.jersey.media.multipart.MultiPartFeature;
import org.glassfish.jersey.server.ResourceConfig;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
public class GammaModuleApplication extends ResourceConfig {

    public GammaModuleApplication() {
        register(GammaRootResource.class);
        register(GammaUIResource.class);
        register(OpenAPIResource.class);
        register(GuardrailsResource.class);
        register(GuardrailResource.class);
        register(CredentialsResource.class);
        register(CredentialResource.class);
        register(LiveSessionsResource.class);
        register(LiveSessionResource.class);
        register(GammaObservabilityResource.class);
        register(TracingResource.class);
        register(ObservabilityFiltersResource.class);
        register(LogsResource.class);
        register(AnalyticsResource.class);
        register(AnalyticsDefinitionResource.class);
        register(ObservabilityDashboardsResource.class);
        register(ObservabilityDashboardResource.class);
        register(MetricDefinitionsResource.class);
        register(MetricDefinitionResource.class);
        register(ObservabilityCapabilitiesResource.class);
        register(PluginResource.class);
        register(AgentProviderPluginResource.class);
        register(PolicyPluginResource.class);
        register(ResourcePluginResource.class);

        register(MultiPartFeature.class);
        register(PayloadInputBodyReader.class);
        register(GammaObjectMapperResolver.class);
        register(ManagementExceptionMapper.class);
        register(ConstraintValidationExceptionMapper.class);
        register(UnknownPropertyExceptionMapper.class);
        register(ParamExceptionMapper.class);
        register(ThrowableMapper.class);
        register(NotFoundExceptionMapper.class);
        register(NotAllowedExceptionMapper.class);
        register(BadRequestExceptionMapper.class);
        register(EnumParamConverterProvider.class);
        register(ValidationDomainExceptionMapper.class);
        register(ConflictDomainExceptionMapper.class);
        register(NotAllowedDomainExceptionMapper.class);
        register(NotFoundDomainExceptionMapper.class);
        register(GammaTechnicalDomainExceptionMapper.class);
        register(JsonMappingExceptionMapper.class);
        register(DashboardVersionConflictExceptionMapper.class);
        register(GuardrailVersionConflictExceptionMapper.class);
        register(LiveSessionAlreadyRunningExceptionMapper.class);
        register(LogsExportForbiddenExceptionMapper.class);

        register(SecurityContextFilter.class);
        register(PermissionsFilter.class);
        register(GraviteeLicenseFilter.class);
        register(GraviteeContextResponseFilter.class);
        register(UriBuilderRequestFilter.class);
        register(MaintenanceFilter.class);
        register(ByteArrayOutputStreamWriter.class);
        register(JacksonFeature.class);
    }
}
