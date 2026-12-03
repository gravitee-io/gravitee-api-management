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
package io.gravitee.apim.core.documentation.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.AuditInfoFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IndexerInMemory;
import inmemory.PageCrudServiceInMemory;
import inmemory.PageQueryServiceInMemory;
import inmemory.PageRevisionCrudServiceInMemory;
import inmemory.PageSourceDomainServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.model.PageSource;
import io.gravitee.apim.infra.domain_service.documentation.PageSourceDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.definition.model.DefinitionVersion;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Audit entries are readable long after the page changes, so their patch never carries the secret of a page source.
 * Only the recorded copy is masked: the stored page keeps the secret it needs to fetch. A removal's patch names the removed
 * fields without their values, so the deletion audits are guarded rather than masked.
 */
class ApiDocumentationAuditSensitiveSourceTest {

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("organization-id", "environment-id", "user-id");
    private static final String API_ID = "api-id";
    private static final String PAGE_ID = "page-id";
    // Value that the in-memory page source service recognises as a stored secret and masks.
    private static final String SECRET = "I'm a sensitive" + " data";
    private static final String MASK = PageSourceDomainServiceImpl.SENSITIVE_DATA_REPLACEMENT;
    private static final String STORED_CONFIGURATION = "{\"branch\":\"main\",\"token\":\"" + SECRET + "\"}";

    private final PageCrudServiceInMemory pageCrudService = new PageCrudServiceInMemory();
    private final PageQueryServiceInMemory pageQueryService = new PageQueryServiceInMemory();
    private final PageRevisionCrudServiceInMemory pageRevisionCrudService = new PageRevisionCrudServiceInMemory();
    private final PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    private final IndexerInMemory indexer = new IndexerInMemory();
    private final PageSourceDomainServiceInMemory pageSourceDomainService = new PageSourceDomainServiceInMemory();

    private CreateApiDocumentationDomainService createService;
    private UpdateApiDocumentationDomainService updateService;
    private DeleteApiDocumentationDomainService deleteService;
    private ClearIngestedApiDocumentationDomainService clearIngestedService;

    @BeforeEach
    void setUp() {
        var auditDomainService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        createService = new CreateApiDocumentationDomainService(
            pageCrudService,
            pageRevisionCrudService,
            auditDomainService,
            indexer,
            pageSourceDomainService
        );
        updateService = new UpdateApiDocumentationDomainService(
            pageCrudService,
            pageRevisionCrudService,
            auditDomainService,
            indexer,
            pageSourceDomainService
        );
        deleteService = new DeleteApiDocumentationDomainService(
            pageCrudService,
            pageQueryService,
            auditDomainService,
            updateService,
            planQueryService,
            indexer,
            new ApiDocumentationDomainService(pageQueryService, planQueryService)
        );
        clearIngestedService = new ClearIngestedApiDocumentationDomainService(
            pageCrudService,
            auditDomainService,
            indexer,
            pageQueryService
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(pageCrudService, pageQueryService, pageRevisionCrudService, planQueryService, auditCrudService, userCrudService).forEach(
            InMemoryAlternative::reset
        );
    }

    @Test
    void should_mask_the_source_secret_in_the_page_created_audit() {
        createService.createPage(pageWithSecret(), AUDIT_INFO);

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> recordsTheMaskedSource(audit, "PAGE_CREATED"));
        assertThat(pageCrudService.get(PAGE_ID).getSource().getConfiguration()).isEqualTo(STORED_CONFIGURATION);
    }

    @Test
    void should_mask_the_source_secret_in_the_page_updated_audit() {
        var stored = pageWithSecret();
        pageCrudService.initWith(List.of(stored));
        var updatedConfiguration = STORED_CONFIGURATION.replace("main", "dev");
        var updated = stored
            .toBuilder()
            .source(PageSource.builder().type("github-fetcher").configuration(updatedConfiguration).build())
            .build();

        updateService.updatePage(updated, stored, AUDIT_INFO);

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> recordsTheMaskedSource(audit, "PAGE_UPDATED"));
        assertThat(pageCrudService.get(PAGE_ID).getSource().getConfiguration()).isEqualTo(updatedConfiguration);
    }

    @Test
    void should_keep_the_source_secret_out_of_the_page_deleted_audit() {
        var stored = pageWithSecret();
        pageCrudService.initWith(List.of(stored));
        pageQueryService.initWith(List.of(stored));

        deleteService.delete(Api.builder().id(API_ID).definitionVersion(DefinitionVersion.V4).build(), PAGE_ID, AUDIT_INFO);

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> recordsNoSecret(audit, "PAGE_DELETED"));
    }

    @Test
    void should_keep_the_source_secret_out_of_the_audit_of_a_cleared_ingested_page() {
        var stored = pageWithSecret().toBuilder().ingested(true).build();
        pageCrudService.initWith(List.of(stored));
        pageQueryService.initWith(List.of(stored));

        clearIngestedService.clearIngestedPagesOf(API_ID, List.of(), AUDIT_INFO);

        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> recordsNoSecret(audit, "PAGE_DELETED"));
    }

    private static void recordsTheMaskedSource(AuditEntity audit, String event) {
        assertThat(audit.getEvent()).isEqualTo(event);
        assertThat(audit.getPatch()).doesNotContain(SECRET).contains(MASK);
    }

    private static void recordsNoSecret(AuditEntity audit, String event) {
        assertThat(audit.getEvent()).isEqualTo(event);
        assertThat(audit.getPatch()).doesNotContain(SECRET);
    }

    private static Page pageWithSecret() {
        var date = new Date();
        return Page.builder()
            .id(PAGE_ID)
            .referenceType(Page.ReferenceType.API)
            .referenceId(API_ID)
            .type(Page.Type.MARKDOWN)
            .name("page")
            .content("content")
            .visibility(Page.Visibility.PUBLIC)
            .order(0)
            .createdAt(date)
            .updatedAt(date)
            .source(PageSource.builder().type("github-fetcher").configuration(STORED_CONFIGURATION).build())
            .build();
    }
}
