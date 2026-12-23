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
package io.gravitee.apim.rest.api.automation.mapper;

import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerUiConfigurationBuilder;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.open_api.OpenApi;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.DocumentationOpenApiConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationSpec;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiDocumentationMapperTest {

    private static final PortalPageContentId DOC_ID = PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1");
    private static final AuditInfo AUDIT = AuditInfo.builder().organizationId("organization-id").environmentId("environment-id").build();

    @Test
    void put_state_includes_severe_and_warning_errors() {
        var spec = aSpec();
        var errors = List.of(Validator.Error.severe("boom"), Validator.Error.warning("careful"));

        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(spec, DOC_ID.toString(), errors, AUDIT, "pets-api");

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(state.getErrors()).isNotNull();
            soft.assertThat(state.getErrors().getSevere()).containsExactly("boom");
            soft.assertThat(state.getErrors().getWarning()).containsExactly("careful");
        });
    }

    @Test
    void put_state_returns_null_errors_when_list_is_empty() {
        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(aSpec(), DOC_ID.toString(), List.of(), AUDIT, "pets-api");

        assertThat(state.getErrors()).isNull();
    }

    @Test
    void put_state_returns_null_errors_when_list_is_null() {
        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(aSpec(), DOC_ID.toString(), null, AUDIT, "pets-api");

        assertThat(state.getErrors()).isNull();
    }

    @Test
    void put_state_emits_null_id_when_use_case_did_not_produce_one() {
        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(aSpec(), null, List.of(), AUDIT, "pets-api");

        assertThat(state.getId()).isNull();
    }

    @Test
    void put_state_sets_api_hrid_and_leaves_portal_hrid_null() {
        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(aSpec(), DOC_ID.toString(), List.of(), AUDIT, "pets-api");

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(state.getApiHrid()).isEqualTo("pets-api");
            soft.assertThat(state.getPortalHrid()).isNull();
        });
    }

    @Test
    void get_state_copies_persisted_entity_fields() {
        var meta = new AutomationMetadata(
            AutomationMetadata.ReferenceType.API,
            "api-id",
            "Getting Started",
            Optional.of("/getting-started"),
            Optional.of(7)
        );
        var doc = new OpenApiPageContent(
            DOC_ID,
            "organization-id",
            "environment-id",
            OpenApi.of("openapi: 3.0.0"),
            new RedocConfiguration(),
            meta
        );

        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(doc, null, "getting-started", "pets-api");

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(state.getId()).isEqualTo(DOC_ID.toString());
            soft.assertThat(state.getHrid()).isEqualTo("getting-started");
            soft.assertThat(state.getName()).isEqualTo("Getting Started");
            soft.assertThat(state.getType().getValue()).isEqualTo("OPENAPI");
            soft.assertThat(state.getContent()).isEqualTo("openapi: 3.0.0");
            soft.assertThat(state.getLocation()).isEqualTo("/getting-started");
            soft.assertThat(state.getOrder()).isEqualTo(7);
            soft.assertThat(state.getApiHrid()).isEqualTo("pets-api");
            soft.assertThat(state.getPortalHrid()).isNull();
            soft.assertThat(state.getErrors()).isNull();
            soft
                .assertThat(state.getConfiguration().getOpenapi().getViewer())
                .isEqualTo(DocumentationOpenApiConfiguration.ViewerEnum.REDOC);
            soft.assertThat(state.getConfiguration().getOpenapi().getSwagger()).isNull();
        });
    }

    @Test
    void get_state_answers_every_swagger_setting_of_an_openapi_page() {
        var meta = new AutomationMetadata(
            AutomationMetadata.ReferenceType.API,
            "api-id",
            "Getting Started",
            Optional.of("/getting-started"),
            Optional.of(7)
        );
        var doc = new OpenApiPageContent(
            DOC_ID,
            "organization-id",
            "environment-id",
            OpenApi.of("openapi: 3.0.0"),
            aSwaggerUiConfigurationBuilder()
                .docExpansion("list")
                .maxDisplayedTags(5)
                .tryIt(true)
                .tryItUrl("https://api.example.com")
                .build(),
            meta
        );

        var state = ApiDocumentationMapper.INSTANCE.toDocumentationState(doc, null, "getting-started", "pets-api");

        SoftAssertions.assertSoftly(soft -> {
            soft
                .assertThat(state.getConfiguration().getOpenapi().getViewer())
                .isEqualTo(DocumentationOpenApiConfiguration.ViewerEnum.SWAGGER);
            soft.assertThat(state.getConfiguration().getOpenapi().getTryItURL()).isEqualTo("https://api.example.com");
            soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getTryIt()).isTrue();
            soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getDocExpansion().getValue()).isEqualTo("list");
            soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getMaxDisplayedTags()).isEqualTo(5);
        });
    }

    @Test
    void domain_and_wire_type_round_trip_through_each_value() {
        for (PortalPageContentType domain : PortalPageContentType.values()) {
            var wire = ApiDocumentationMapper.INSTANCE.toWireType(domain);
            assertThat(ApiDocumentationMapper.INSTANCE.toDomainType(wire)).isEqualTo(domain);
        }
    }

    @Test
    void enum_conversions_pass_null_through() {
        assertThat(ApiDocumentationMapper.INSTANCE.toDomainType(null)).isNull();
        assertThat(ApiDocumentationMapper.INSTANCE.toWireType(null)).isNull();
    }

    @Test
    void wire_visibility_round_trips_through_domain() {
        SoftAssertions.assertSoftly(soft -> {
            var publicDomain = ApiDocumentationMapper.INSTANCE.toDomainVisibility(
                io.gravitee.apim.rest.api.automation.model.PortalVisibility.PUBLIC
            );
            soft.assertThat(publicDomain).isEqualTo(io.gravitee.apim.core.portal.model.PortalVisibility.PUBLIC);
            soft
                .assertThat(ApiDocumentationMapper.INSTANCE.toWireVisibility(publicDomain))
                .isEqualTo(io.gravitee.apim.rest.api.automation.model.PortalVisibility.PUBLIC);

            var privateDomain = ApiDocumentationMapper.INSTANCE.toDomainVisibility(
                io.gravitee.apim.rest.api.automation.model.PortalVisibility.PRIVATE
            );
            soft.assertThat(privateDomain).isEqualTo(io.gravitee.apim.core.portal.model.PortalVisibility.PRIVATE);
            soft
                .assertThat(ApiDocumentationMapper.INSTANCE.toWireVisibility(privateDomain))
                .isEqualTo(io.gravitee.apim.rest.api.automation.model.PortalVisibility.PRIVATE);

            soft.assertThat(ApiDocumentationMapper.INSTANCE.toDomainVisibility(null)).isNull();
            soft.assertThat(ApiDocumentationMapper.INSTANCE.toWireVisibility(null)).isNull();
        });
    }

    private static DocumentationSpec aSpec() {
        var spec = new DocumentationSpec();
        spec.setHrid("getting-started");
        spec.setName("Getting Started");
        spec.setType(io.gravitee.apim.rest.api.automation.model.DocumentationType.GRAVITEE_MARKDOWN);
        spec.setContent("# Hello");
        spec.setLocation("/getting-started");
        spec.setOrder(1);
        return spec;
    }
}
