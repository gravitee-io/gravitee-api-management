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
package io.gravitee.gamma.module.platform.rest.resource.custom_plugin;

import static io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture.ORGANIZATION_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.gamma.module.platform.core.custom_plugin.exception.CustomPluginNotFoundException;
import io.gravitee.gamma.module.platform.core.custom_plugin.model.CustomPluginAuditEvent;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.DeleteCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.GetCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.InstallCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.ListCustomPluginsUseCase;
import io.gravitee.gamma.module.platform.fixtures.CustomPluginFixture;
import io.gravitee.gamma.module.platform.fixtures.PluginArchives;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginDetail;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginSummary;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

// Resource-level wiring: the resources forward to the real use cases over in-memory ports, no Jersey container.
// Mockito fills the resources' fields by type; the spies delegate to the fixture's use cases.
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CustomPluginsResourceTest {

    private final CustomPluginFixture fixture = new CustomPluginFixture();

    @Spy
    private ListCustomPluginsUseCase listCustomPluginsUseCase = fixture.listCustomPluginsUseCase;

    @Spy
    private InstallCustomPluginUseCase installCustomPluginUseCase = fixture.installCustomPluginUseCase;

    @Spy
    private GetCustomPluginUseCase getCustomPluginUseCase = fixture.getCustomPluginUseCase;

    @Spy
    private DeleteCustomPluginUseCase deleteCustomPluginUseCase = fixture.deleteCustomPluginUseCase;

    @InjectMocks
    private CustomPluginsResource collection;

    @InjectMocks
    private CustomPluginResource single;

    @BeforeEach
    void setUp() {
        var user = new UserDetails("uploader", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void should_audit_an_upload_and_a_deletion_as_the_authenticated_user() {
        var created = (CustomPluginDetail) collection
            .install(ORGANIZATION_ID, PluginArchives.aPolicyArchive("my-policy", "1.0.0"))
            .getEntity();
        single.delete(ORGANIZATION_ID, created.id());

        assertThat(fixture.auditLog.entries())
            .extracting(entry -> entry.event(), entry -> entry.auditInfo().organizationId(), entry -> entry.auditInfo().actor().userId())
            .containsExactly(
                tuple(CustomPluginAuditEvent.CUSTOM_PLUGIN_CREATED, ORGANIZATION_ID, "uploader"),
                tuple(CustomPluginAuditEvent.CUSTOM_PLUGIN_DELETED, ORGANIZATION_ID, "uploader")
            );
    }

    @Test
    void should_answer_201_on_a_first_upload_and_200_when_replacing() {
        var created = collection.install(ORGANIZATION_ID, PluginArchives.aPolicyArchive("my-policy", "1.0.0"));
        var replaced = collection.install(ORGANIZATION_ID, PluginArchives.aPolicyArchive("my-policy", "2.0.0"));

        assertThat(created.getStatus()).isEqualTo(201);
        assertThat(((CustomPluginDetail) created.getEntity()).createdBy()).isEqualTo("uploader");
        assertThat(((CustomPluginDetail) created.getEntity()).createdAt()).matches("\\d{4}-\\d{2}-\\d{2}T.*Z");
        assertThat(replaced.getStatus()).isEqualTo(200);
        assertThat(((CustomPluginDetail) replaced.getEntity()).version()).isEqualTo("2.0.0");
    }

    @Test
    void should_refuse_a_request_without_archive() {
        assertThatThrownBy(() -> collection.install(ORGANIZATION_ID, null)).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void should_list_by_type_and_refuse_an_unknown_type() {
        fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");

        assertThat(collection.list(ORGANIZATION_ID, "policy").data())
            .extracting(CustomPluginSummary::pluginId)
            .containsExactly("my-policy");
        assertThat(collection.list(ORGANIZATION_ID, "RESOURCE").data()).isEmpty();
        assertThatThrownBy(() -> collection.list(ORGANIZATION_ID, "endpoint")).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void should_get_then_delete_a_plugin() {
        var plugin = fixture.givenACustomPolicy(ORGANIZATION_ID, "my-policy");

        assertThat(single.get(ORGANIZATION_ID, plugin.getId()).schemas()).containsKey("schema-form.json");
        assertThat(single.delete(ORGANIZATION_ID, plugin.getId()).getStatus()).isEqualTo(204);
        assertThatThrownBy(() -> single.get(ORGANIZATION_ID, plugin.getId())).isInstanceOf(CustomPluginNotFoundException.class);
    }
}
