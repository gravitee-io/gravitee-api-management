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
package io.gravitee.gamma.rest.infra.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.gamma.rest.core.tracing.domain_service.AssembleTraceDetailDomainService;
import io.gravitee.gamma.rest.core.tracing.use_case.GetTraceDetailUseCase;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GammaTracingConfigurationTest {

    /** The live sessions read the detail of a call with it too, and their configuration scans its own package only. */
    @Test
    void should_provide_the_trace_detail_with_the_domain_service_that_assembles_it() {
        try (var context = new AnnotationConfigApplicationContext(GammaTracingConfiguration.class)) {
            // When
            var assemble = context.getBeanProvider(AssembleTraceDetailDomainService.class).getIfAvailable();
            var traceDetail = context.getBeanProvider(GetTraceDetailUseCase.class).getIfAvailable();

            // Then
            assertThat(assemble).as("domain service").isNotNull();
            assertThat(traceDetail).as("trace detail").isNotNull();
        }
    }
}
