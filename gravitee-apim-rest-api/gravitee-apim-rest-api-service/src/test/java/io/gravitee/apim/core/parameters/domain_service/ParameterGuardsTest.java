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
package io.gravitee.apim.core.parameters.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ParameterGuardsTest {

    /** Fails the test if the guard creates its refusal while the setting is on. */
    private static final Supplier<RuntimeException> REFUSAL_NOT_EXPECTED = () -> {
        throw new AssertionError("The refusal is created only when the setting is off");
    };
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId("ORG").environmentId("ENV").build();

    @Nested
    class EnsureCsrUploadEnabled {

        @Test
        void should_let_the_operation_through_when_csr_upload_is_enabled() {
            var cut = new ParameterGuards(new Setting(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED, true));

            assertThatCode(() -> cut.ensureCsrUploadEnabled(AUDIT_INFO, REFUSAL_NOT_EXPECTED)).doesNotThrowAnyException();
        }

        @Test
        void should_throw_the_given_refusal_when_csr_upload_is_disabled() {
            var cut = new ParameterGuards(new Setting(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED, false));
            var refusal = new IllegalStateException("refused");

            assertThatThrownBy(() -> cut.ensureCsrUploadEnabled(AUDIT_INFO, () -> refusal)).isSameAs(refusal);
        }

        @Test
        void should_read_the_setting_of_the_environment_of_the_caller() {
            var setting = new Setting(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED, true);

            new ParameterGuards(setting).ensureCsrUploadEnabled(AUDIT_INFO, REFUSAL_NOT_EXPECTED);

            assertThat(setting.contexts).containsExactly(new ParameterContext("ENV", "ORG", ParameterReferenceType.ENVIRONMENT));
        }
    }

    @Nested
    class EnsureCertificateDownloadEnabled {

        @Test
        void should_let_the_operation_through_when_certificate_download_is_enabled() {
            var cut = new ParameterGuards(new Setting(Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED, true));

            assertThatCode(() -> cut.ensureCertificateDownloadEnabled(AUDIT_INFO, REFUSAL_NOT_EXPECTED)).doesNotThrowAnyException();
        }

        @Test
        void should_throw_the_given_refusal_when_certificate_download_is_disabled() {
            var cut = new ParameterGuards(new Setting(Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED, false));
            var refusal = new IllegalStateException("refused");

            assertThatThrownBy(() -> cut.ensureCertificateDownloadEnabled(AUDIT_INFO, () -> refusal)).isSameAs(refusal);
        }

        @Test
        void should_refuse_when_only_csr_upload_is_enabled() {
            var cut = new ParameterGuards(new Setting(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED, true));
            var refusal = new IllegalStateException("refused");

            assertThatThrownBy(() -> cut.ensureCertificateDownloadEnabled(AUDIT_INFO, () -> refusal)).isSameAs(refusal);
        }

        @Test
        void should_read_the_setting_of_the_environment_of_the_caller() {
            var setting = new Setting(Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED, true);

            new ParameterGuards(setting).ensureCertificateDownloadEnabled(AUDIT_INFO, REFUSAL_NOT_EXPECTED);

            assertThat(setting.contexts).containsExactly(new ParameterContext("ENV", "ORG", ParameterReferenceType.ENVIRONMENT));
        }
    }

    /** Answers one setting only, and records where it was looked up. */
    private static class Setting implements ParametersQueryService {

        private final Key key;
        private final boolean enabled;
        private final List<ParameterContext> contexts = new ArrayList<>();

        Setting(Key key, boolean enabled) {
            this.key = key;
            this.enabled = enabled;
        }

        @Override
        public boolean findAsBoolean(Key key, ParameterContext context) {
            contexts.add(context);
            return key == this.key && enabled;
        }

        @Override
        public String findAsString(Key key, ParameterContext context) {
            throw new UnsupportedOperationException();
        }
    }
}
