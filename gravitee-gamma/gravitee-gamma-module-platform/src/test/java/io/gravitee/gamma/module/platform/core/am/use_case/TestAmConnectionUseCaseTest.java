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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.am_connection.exception.AmConnectionTokenRequiredException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnection;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnectionRepository;
import io.gravitee.gamma.module.platform.core.am.model.AmModels.AmConnectionTestResult;
import io.gravitee.gamma.module.platform.core.am.port.service_provider.AmConnectionTester;
import io.gravitee.gamma.module.platform.core.am.use_case.connection.TestAmConnectionUseCase;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TestAmConnectionUseCaseTest {

    private AmConnectionRepository repository;
    private AmConnectionTester tester;
    private TestAmConnectionUseCase useCase;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(AmConnectionRepository.class);
        tester = Mockito.mock(AmConnectionTester.class);
        useCase = new TestAmConnectionUseCase(repository, tester);
    }

    @Test
    void should_use_inbound_when_supplied_and_strip_trailing_slash() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(Optional.empty());
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://am.example/", "inbound-token", "am-org"));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().baseUrl()).isEqualTo("https://am.example");
        assertThat(captor.getValue().serviceAccountAccessToken()).isEqualTo("inbound-token");
        assertThat(captor.getValue().amOrganizationId()).isEqualTo("am-org");
    }

    @Test
    void should_use_inbound_am_organization_over_stored() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", "stored-token", "stored-am-org", null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://am.example", "inbound-token", "  edited-am-org  "));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().amOrganizationId()).isEqualTo("edited-am-org");
    }

    @Test
    void should_fall_back_to_stored_am_organization_when_inbound_blank() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", "stored-token", "stored-am-org", null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://am.example", "inbound-token", "   "));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().amOrganizationId()).isEqualTo("stored-am-org");
    }

    @Test
    void should_fall_back_to_stored_base_url_and_token_when_inbound_blank() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);
        when(repository.findByOrg("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", "stored-token", null, null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "", null, null));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().baseUrl()).isEqualTo("https://stored.example");
        assertThat(captor.getValue().serviceAccountAccessToken()).isEqualTo("stored-token");
    }

    @Test
    void should_treat_empty_inbound_token_as_clear() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", "stored-token", null, null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.failure(400, "no token"));

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://am.example", "", null));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().serviceAccountAccessToken()).isNull();
    }

    @Test
    void should_not_send_stored_token_when_base_url_differs_from_stored() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        assertThatThrownBy(() ->
            useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://other.example", null, null))
        ).isInstanceOf(ValidationDomainException.class);
        verify(tester, never()).test(Mockito.any(), Mockito.any());
    }

    @Test
    void should_test_an_inbound_token_when_the_stored_token_cannot_be_read() {
        when(repository.findByOrg("ORG")).thenThrow(new IllegalStateException("cannot decrypt the stored token"));
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, "am-org", null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://stored.example", "fresh-token", null));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().serviceAccountAccessToken()).isEqualTo("fresh-token");
        assertThat(captor.getValue().amOrganizationId()).isEqualTo("am-org");
    }

    @Test
    void should_reuse_stored_token_for_same_origin() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);
        when(repository.findByOrg("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", "stored-token", null, null, null, null, null))
        );
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.success());

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://STORED.example:443/am/", null, null));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().serviceAccountAccessToken()).isEqualTo("stored-token");
    }

    @Test
    void should_ask_for_the_token_for_a_new_host_when_the_stored_token_cannot_be_read() {
        when(repository.findByOrg("ORG")).thenThrow(new IllegalStateException("cannot decrypt the stored token"));
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);

        assertThatThrownBy(() ->
            useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://other.example", null, null))
        ).isInstanceOf(AmConnectionTokenRequiredException.class);
        verify(tester, never()).test(Mockito.any(), Mockito.any());
    }

    @Test
    void should_not_send_a_token_that_a_concurrent_save_stored_for_another_host() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(true);
        when(repository.findByOrg("ORG")).thenReturn(
            Optional.of(new AmConnection("https://other.example", "other-token", null, null, null, null, null))
        );

        assertThatThrownBy(() ->
            useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://stored.example", null, null))
        ).isInstanceOf(AmConnectionTokenRequiredException.class);
        verify(tester, never()).test(Mockito.any(), Mockito.any());
    }

    @Test
    void should_test_a_new_host_without_a_token_when_none_is_stored() {
        when(repository.findByOrgWithoutToken("ORG")).thenReturn(
            Optional.of(new AmConnection("https://stored.example", null, null, null, null, null, null))
        );
        when(repository.hasTokenForOrg("ORG")).thenReturn(false);
        when(tester.test(Mockito.eq("ORG"), Mockito.any())).thenReturn(AmConnectionTestResult.failure(401, "no token"));

        useCase.execute(new TestAmConnectionUseCase.Input("ORG", "https://other.example", null, null));

        ArgumentCaptor<AmConnection> captor = ArgumentCaptor.forClass(AmConnection.class);
        verify(tester).test(Mockito.eq("ORG"), captor.capture());
        assertThat(captor.getValue().baseUrl()).isEqualTo("https://other.example");
        assertThat(captor.getValue().serviceAccountAccessToken()).isNull();
    }
}
