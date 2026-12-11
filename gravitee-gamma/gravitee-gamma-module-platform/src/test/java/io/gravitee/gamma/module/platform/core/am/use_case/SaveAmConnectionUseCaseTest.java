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
package io.gravitee.gamma.module.platform.core.am.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import inmemory.AuditCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnection;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnectionRepository;
import io.gravitee.gamma.module.platform.core.am.domain_service.AmConnectionViewDomainService;
import io.gravitee.gamma.module.platform.core.am.use_case.connection.SaveAmConnectionUseCase;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveAmConnectionUseCaseTest {

    private static final AuditActor ACTOR = AuditActor.builder().userId("user-id").build();

    private static final String TOKEN_CHANGED = "\"path\":\"/tokenChanged\",\"value\":true";
    private static final String TOKEN_UNCHANGED = "\"path\":\"/tokenChanged\",\"value\":false";

    private AmConnectionRepository repository;
    private AuditCrudServiceInMemory auditCrudService;
    private SaveAmConnectionUseCase useCase;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(AmConnectionRepository.class);
        auditCrudService = new AuditCrudServiceInMemory();
        useCase = new SaveAmConnectionUseCase(
            repository,
            new AmConnectionViewDomainService(repository),
            new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor())
        );
    }

    @Test
    void should_persist_connection_with_all_input_fields() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.empty());
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(
            new SaveAmConnectionUseCase.Input(
                "ORG",
                "https://am.example",
                "secret-token",
                "am-org-1",
                "env-1",
                "domain-1",
                "my-domain",
                "https://gw.example",
                ACTOR
            )
        );

        var saved = ArgumentCaptor.forClass(AmConnection.class);
        Mockito.verify(repository).save(Mockito.eq("ORG"), saved.capture());
        assertThat(saved.getValue()).isEqualTo(
            new AmConnection("https://am.example", "secret-token", "am-org-1", "env-1", "domain-1", "my-domain", "https://gw.example")
        );
    }

    @Test
    void should_return_readback_view_with_token_flagged_present() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(
                new AmConnection("https://am.example", "secret-token", "am-org-1", "env-1", "domain-1", "my-domain", "https://gw.example")
            )
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        var output = useCase.execute(
            new SaveAmConnectionUseCase.Input(
                "ORG",
                "https://am.example",
                "secret-token",
                "am-org-1",
                "env-1",
                "domain-1",
                "my-domain",
                "https://gw.example",
                ACTOR
            )
        );

        assertThat(output.baseUrl()).isEqualTo("https://am.example");
        assertThat(output.hasAccessToken()).isTrue();
        assertThat(output.environmentId()).isEqualTo("env-1");
        assertThat(output.defaultDomainId()).isEqualTo("domain-1");
        assertThat(output.defaultDomainHrid()).isEqualTo("my-domain");
        assertThat(output.gatewayUrl()).isEqualTo("https://gw.example");
    }

    @Test
    void should_report_no_token_when_blank_token_clears_it() {
        // Blank token clears the saved ciphertext (see AmConnectionRepository#save semantics),
        // so the read-back reports the connection present but no token.
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://am.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(false);

        var output = useCase.execute(
            new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "", "am-org-1", null, null, null, null, ACTOR)
        );

        assertThat(output.baseUrl()).isEqualTo("https://am.example");
        assertThat(output.hasAccessToken()).isFalse();
    }

    @Test
    void should_trim_am_organization_before_persisting() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.empty());
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(
            new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "secret-token", "  am-org  ", null, null, null, null, ACTOR)
        );

        var saved = ArgumentCaptor.forClass(AmConnection.class);
        Mockito.verify(repository).save(Mockito.eq("ORG"), saved.capture());
        assertThat(saved.getValue().amOrganizationId()).isEqualTo("am-org");
    }

    @Test
    void should_reject_blank_am_organization() {
        assertThatThrownBy(() ->
            useCase.execute(
                new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "secret-token", "   ", null, null, null, null, ACTOR)
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("AM organization is required");

        Mockito.verify(repository, never()).save(Mockito.any(), Mockito.any());
    }

    @Test
    void should_reject_null_am_organization() {
        assertThatThrownBy(() ->
            useCase.execute(
                new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "secret-token", null, null, null, null, null, ACTOR)
            )
        ).isInstanceOf(ValidationDomainException.class);

        Mockito.verify(repository, never()).save(Mockito.any(), Mockito.any());
    }

    @Test
    void should_create_organization_audit_log_without_token() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.empty(),
            Optional.of(new AmConnection("https://am.example", "secret-token", "am-org-1", null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(
            new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "secret-token", "am-org-1", null, null, null, null, ACTOR)
        );

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo("AM_CONNECTION_UPDATED");
                assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.ORGANIZATION);
                assertThat(audit.getReferenceId()).isEqualTo("ORG");
                assertThat(audit.getUser()).isEqualTo("user-id");
                assertThat(audit.getPatch()).contains("https://am.example").doesNotContain("secret-token");
            });
    }

    @Test
    void should_save_when_the_stored_token_cannot_be_read() {
        when(repository.findByOrg("ORG")).thenThrow(new IllegalStateException("cannot decrypt the stored token"));
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://am.example", null, "am-org-1", null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(
            new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "new-token", "am-org-1", null, null, null, null, ACTOR)
        );

        Mockito.verify(repository).save(Mockito.eq("ORG"), Mockito.any());
    }

    @Test
    void should_record_a_changed_token_in_the_audit_log() {
        var connection = new AmConnection("https://am.example", null, "am-org-1", null, null, null, null);
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.of(connection));
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(
            new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "new-token", "am-org-1", null, null, null, null, ACTOR)
        );

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> assertThat(audit.getPatch()).contains(TOKEN_CHANGED).doesNotContain("new-token"));
    }

    @Test
    void should_record_an_unchanged_token_when_a_blank_token_meets_no_saved_token() {
        var connection = new AmConnection("https://am.example", null, "am-org-1", null, null, null, null);
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.of(connection));
        when(repository.hasTokenForOrg("ORG")).thenReturn(false);

        useCase.execute(new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "", "am-org-1", null, null, null, null, ACTOR));

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> assertThat(audit.getPatch()).contains(TOKEN_UNCHANGED));
    }

    @Test
    void should_record_an_unchanged_token_when_the_saved_token_is_kept() {
        var connection = new AmConnection("https://am.example", null, "am-org-1", null, null, null, null);
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.of(connection));
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        useCase.execute(new SaveAmConnectionUseCase.Input("ORG", "https://am.example", null, "am-org-1", null, null, null, null, ACTOR));

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> assertThat(audit.getPatch()).contains(TOKEN_UNCHANGED));
    }

    @Test
    void should_record_a_changed_token_when_a_blank_token_clears_the_saved_one() {
        var connection = new AmConnection("https://am.example", null, "am-org-1", null, null, null, null);
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.of(connection));
        when(repository.hasTokenForOrg("ORG")).thenReturn(true, false);

        useCase.execute(new SaveAmConnectionUseCase.Input("ORG", "https://am.example", "", "am-org-1", null, null, null, null, ACTOR));

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> assertThat(audit.getPatch()).contains(TOKEN_CHANGED));
    }

    @Test
    void should_reject_a_missing_base_url() {
        assertThatThrownBy(() ->
            useCase.execute(new SaveAmConnectionUseCase.Input("ORG", null, "secret-token", "am-org-1", null, null, null, null, ACTOR))
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("AM base URL is required");

        Mockito.verify(repository, never()).save(Mockito.any(), Mockito.any());
    }
}
