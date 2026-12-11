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
package io.gravitee.gamma.module.platform.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static io.gravitee.gamma.module.platform.architecture.UseCaseRulesTest.BASE_PACKAGE;
import static io.gravitee.gamma.module.platform.architecture.UseCaseRulesTest.CORE_PACKAGE;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces the platform module AGENTS.md §5 (Core layer independence): the {@code core} package depends on no
 * framework or infrastructure library. Spring, JAX-RS, the repository SPIs and the node logger belong in
 * {@code infra} or {@code rest}.
 */
@AnalyzeClasses(packages = BASE_PACKAGE, importOptions = { ImportOption.DoNotIncludeTests.class })
class CoreRulesTest {

    @ArchTest
    static final ArchRule core_should_only_depend_on_allowed_packages = classes()
        .that()
        .resideInAPackage(CORE_PACKAGE)
        .should()
        .onlyDependOnClassesThat(
            resideInAnyPackage(
                "java..",
                "jakarta..",
                "lombok..",
                "com.fasterxml..",
                "org.slf4j..",
                "io.gravitee.common..",
                "io.gravitee.definition..",
                // the apim core, as gamma-rest-api allows it: custom plugins share their model with the Management
                // API, which serves them, and write the organization audit log through AuditDomainService. A Gamma
                // copy would only map over the same table. Requested by the lead on AIAM-1574.
                "io.gravitee.apim.core..",
                // the AM connection domain stores its connection through the gamma plugin API's identity port,
                // which predates this rule: an existing exception to §5, not an allowance for new code.
                "io.gravitee.apim.plugin.gamma.api.identity..",
                // meta-annotation pulled transitively by {@code @UseCase} (accepted trade-off, AGENTS.md §5).
                "org.springframework.transaction.annotation..",
                CORE_PACKAGE
            )
        );
}
