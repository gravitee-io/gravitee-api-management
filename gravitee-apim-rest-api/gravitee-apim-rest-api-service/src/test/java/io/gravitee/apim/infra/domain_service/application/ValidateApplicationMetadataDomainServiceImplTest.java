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
package io.gravitee.apim.infra.domain_service.application;

import static org.assertj.core.api.Assertions.assertThat;

import inmemory.ApplicationMetadataQueryServiceInMemory;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationMetadataDomainService;
import io.gravitee.apim.core.application.model.crd.ApplicationMetadataCRD;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import java.util.List;
import org.junit.jupiter.api.Test;

class ValidateApplicationMetadataDomainServiceImplTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId("org").environmentId("env").build();

    private final ValidateApplicationMetadataDomainServiceImpl cut = new ValidateApplicationMetadataDomainServiceImpl(
        new MetadataServiceImpl(),
        new ApplicationMetadataQueryServiceInMemory()
    );

    @Test
    void should_refuse_a_value_that_does_not_match_its_format_as_the_write_does() {
        var result = validate("nope");

        assertThat(result.severe()).hasValueSatisfying(errors ->
            assertThat(errors)
                .extracting(Validator.Error::getMessage)
                .containsExactly("Error occurred while trying to validate format MAIL of value nope")
        );
    }

    @Test
    void should_not_check_the_format_of_a_templated_value_that_only_the_write_can_fill() {
        assertThat(validate("${application.name}").severe()).isEmpty();
    }

    private Validator.Result<ValidateApplicationMetadataDomainService.Input> validate(String value) {
        var metadata = ApplicationMetadataCRD.builder().name("m").format(MetadataFormat.MAIL).value(value).build();
        return cut.validateAndSanitize(new ValidateApplicationMetadataDomainService.Input(AUDIT_INFO, "app-id", List.of(metadata)));
    }
}
