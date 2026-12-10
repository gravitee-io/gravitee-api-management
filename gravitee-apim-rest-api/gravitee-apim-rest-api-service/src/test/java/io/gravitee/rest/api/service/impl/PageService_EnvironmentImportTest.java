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
package io.gravitee.rest.api.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.plugin.core.api.PluginManager;
import io.gravitee.plugin.fetcher.FetcherPlugin;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.EnvironmentRepository;
import io.gravitee.repository.management.api.PageRepository;
import io.gravitee.repository.management.api.search.PageCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Environment;
import io.gravitee.repository.management.model.Page;
import io.gravitee.repository.management.model.PageReferenceType;
import io.gravitee.repository.management.model.PageSource;
import io.gravitee.rest.api.fetcher.FetcherConfigurationFactory;
import io.gravitee.rest.api.model.ImportPageEntity;
import io.gravitee.rest.api.model.PageSourceEntity;
import io.gravitee.rest.api.model.PageType;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.model.documentation.PageQuery;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.GraviteeDescriptorService;
import io.gravitee.rest.api.service.PageRevisionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;

/**
 * Environment-level Git imports and their auto-fetch, against a page store that, like the MongoDB and JDBC repositories, ignores
 * a null criterion.
 */
@ExtendWith(MockitoExtension.class)
class PageService_EnvironmentImportTest {

    private static final String ORGANIZATION = "ORG_A";
    private static final String ENVIRONMENT = "TENANT_A";
    private static final String OTHER_ENVIRONMENT = "TENANT_B";
    private static final String API_ID = "api-1";
    private static final ExecutionContext TENANT_A_CONTEXT = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
    private static final String SOURCE_TYPE = "files-fetcher";
    private static final String API_ROOT_SOURCE_CONFIGURATION =
        "{\"filepath\":\"/api-docs\",\"autoFetch\":true,\"fetchCron\":\"0 0 * * * *\"}";

    @InjectMocks
    private PageServiceImpl pageService = new PageServiceImpl();

    @Mock
    private PageRepository pageRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApiSearchService apiSearchService;

    @Mock
    private AuditService auditService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private PluginManager<FetcherPlugin> fetcherPluginManager;

    @Mock
    private FetcherConfigurationFactory fetcherConfigurationFactory;

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private GraviteeDescriptorService graviteeDescriptorService;

    @Mock
    private ImportConfiguration importConfiguration;

    @Mock
    private PageRevisionService pageRevisionService;

    private final ObjectMapper mapper = new ObjectMapper();

    private final Map<String, Page> store = new LinkedHashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        pageService.setObjectMapper(mapper);
        givenFilesFetcher();
        givenPageStore();
        lenient()
            .when(environmentRepository.findById(ENVIRONMENT))
            .thenReturn(Optional.of(Environment.builder().id(ENVIRONMENT).organizationId(ORGANIZATION).build()));
        lenient().when(apiRepository.findById(API_ID)).thenReturn(Optional.of(Api.builder().id(API_ID).environmentId(ENVIRONMENT).build()));
    }

    @AfterEach
    void resetSourceFiles() {
        PageService_AutoFetchFilesMockFetcher.resetFiles();
    }

    @Test
    void should_store_root_page_under_the_environment_when_importing_at_environment_level() {
        pageService.importFiles(TENANT_A_CONTEXT, anImport());

        assertThat(rootPages())
            .singleElement()
            .satisfies(root -> {
                assertThat(root.getReferenceType()).isEqualTo(PageReferenceType.ENVIRONMENT);
                assertThat(root.getReferenceId()).isEqualTo(ENVIRONMENT);
            });
    }

    @Test
    void should_update_imported_pages_in_place_when_reimporting_at_environment_level() {
        pageService.importFiles(TENANT_A_CONTEXT, anImport());
        Set<String> idsAfterFirstImport = Set.copyOf(store.keySet());

        pageService.importFiles(TENANT_A_CONTEXT, anImport());

        assertThat(store.keySet()).containsExactlyInAnyOrderElementsOf(idsAfterFirstImport);
        assertThat(importedPages())
            .hasSize(3)
            .allSatisfy(page -> assertOwnedByTenantA(page));
    }

    @Test
    void should_not_change_api_pages_when_importing_at_environment_level() {
        Page apiRoot = anApiPage("api-root", "ROOT", null, API_ROOT_SOURCE_CONFIGURATION);
        apiRoot.setUseAutoFetch(true);
        Page apiIntro = anApiPage("api-intro", "MARKDOWN", "intro", "{\"filepath\":\"/intro.md\"}");
        apiIntro.setContent("API content");
        store.put(apiRoot.getId(), apiRoot);
        store.put(apiIntro.getId(), apiIntro);

        pageService.importFiles(TENANT_A_CONTEXT, anImport());

        assertThat(store.get("api-root")).satisfies(root -> {
            assertThat(root.getReferenceType()).isEqualTo(PageReferenceType.API);
            assertThat(root.getReferenceId()).isEqualTo(API_ID);
            assertThat(root.getSource().getConfiguration()).isEqualTo(API_ROOT_SOURCE_CONFIGURATION);
        });
        assertThat(store.get("api-intro")).satisfies(intro -> {
            assertThat(intro.getReferenceId()).isEqualTo(API_ID);
            assertThat(intro.getContent()).isEqualTo("API content");
        });
    }

    @Test
    void should_not_change_another_environment_import_when_importing_at_environment_level() {
        storeTenantBPage("b-root", "ROOT", null, null);
        storeTenantBPage("b-docs", "FOLDER", "docs", null);
        storeTenantBPage("b-readme", "MARKDOWN", "readme", "b-docs");
        storeTenantBPage("b-intro", "MARKDOWN", "intro", null);

        pageService.importFiles(TENANT_A_CONTEXT, anImport());

        assertThat(store.values())
            .filteredOn(page -> page.getId().startsWith("b-"))
            .hasSize(4)
            .allSatisfy(page -> {
                assertThat(page.getReferenceId()).isEqualTo(OTHER_ENVIRONMENT);
                assertThat(page.getContent()).isEqualTo("Tenant B content");
            });
        List<Page> tenantAPages = store
            .values()
            .stream()
            .filter(page -> ENVIRONMENT.equals(page.getReferenceId()))
            .toList();
        assertThat(tenantAPages).extracting(Page::getName).containsExactlyInAnyOrder(null, "docs", "readme", "intro");
        assertThat(tenantAPages)
            .filteredOn(page -> page.getParentId() != null)
            .allSatisfy(page -> assertThat(store.get(page.getParentId()).getReferenceId()).isEqualTo(ENVIRONMENT));
    }

    @Test
    void should_refuse_an_environment_import_without_environment_id() {
        Throwable thrown = catchThrowable(() -> pageService.importFiles(new ExecutionContext(ORGANIZATION, ""), anImport()));

        assertThat(thrown).isInstanceOf(TechnicalManagementException.class);
        assertThat(store).isEmpty();
    }

    // Imported pages are also auto-fetched one by one; only a run through the ROOT page creates the source's new files.
    @Test
    void should_auto_fetch_an_environment_import_in_place_in_its_own_environment() {
        pageService.importFiles(TENANT_A_CONTEXT, anImport());
        Set<String> idsAfterImport = Set.copyOf(store.keySet());
        PageService_AutoFetchFilesMockFetcher.forceFiles("/docs/readme.md", "/intro.md", "/docs/added.md");
        makeEveryPageDueForAutoFetch();

        pageService.execAutoFetch();
        makeEveryPageDueForAutoFetch();
        pageService.execAutoFetch();

        assertThat(store.keySet()).containsAll(idsAfterImport);
        assertThat(importedPages())
            .hasSize(4)
            .allSatisfy(page -> assertOwnedByTenantA(page));
        assertThat(pagesNamed("added")).hasSize(1);
    }

    @Test
    void should_refetch_an_environment_import_in_place() {
        pageService.importFiles(TENANT_A_CONTEXT, anImport());
        Set<String> idsAfterImport = Set.copyOf(store.keySet());
        PageService_AutoFetchFilesMockFetcher.forceFiles("/docs/readme.md", "/intro.md", "/docs/added.md");

        pageService.fetchAll(TENANT_A_CONTEXT, new PageQuery.Builder().build(), "user");

        assertThat(store.keySet()).containsAll(idsAfterImport);
        assertThat(importedPages())
            .hasSize(4)
            .allSatisfy(page -> assertOwnedByTenantA(page));
        assertThat(pagesNamed("added")).hasSize(1);
    }

    @Test
    void should_skip_auto_fetch_of_a_root_page_without_owner() throws Exception {
        Page orphanRoot = anApiPage("orphan-root", "ROOT", null, autoFetchSourceConfiguration());
        orphanRoot.setReferenceId(null);
        orphanRoot.setUseAutoFetch(true);
        store.put(orphanRoot.getId(), orphanRoot);
        makeEveryPageDueForAutoFetch();

        pageService.execAutoFetch();

        assertThat(store.keySet()).containsExactly("orphan-root");
        verify(apiRepository, never()).findById(any());
        verify(environmentRepository, never()).findById(any());
        verify(pageRepository, never()).update(any());
    }

    @Test
    void should_update_api_import_in_place_on_auto_fetch() {
        pageService.importFiles(TENANT_A_CONTEXT, API_ID, anImport());
        Set<String> idsAfterImport = Set.copyOf(store.keySet());
        PageService_AutoFetchFilesMockFetcher.forceFiles("/docs/readme.md", "/intro.md", "/docs/added.md");
        makeEveryPageDueForAutoFetch();

        pageService.execAutoFetch();

        assertThat(store.keySet()).containsAll(idsAfterImport);
        assertThat(importedPages()).hasSize(4);
        assertThat(store.values()).allSatisfy(page -> {
            assertThat(page.getReferenceType()).isEqualTo(PageReferenceType.API);
            assertThat(page.getReferenceId()).isEqualTo(API_ID);
        });
        assertThat(pagesNamed("added")).hasSize(1);
    }

    @Test
    void should_load_the_api_of_an_api_import_once_per_auto_fetch_run() throws Exception {
        pageService.importFiles(TENANT_A_CONTEXT, API_ID, anImport());
        makeEveryPageDueForAutoFetch();

        pageService.execAutoFetch();

        verify(apiRepository, times(1)).findById(API_ID);
    }

    private List<Page> pagesNamed(String name) {
        return store
            .values()
            .stream()
            .filter(page -> name.equals(page.getName()))
            .toList();
    }

    private void assertOwnedByTenantA(Page page) {
        assertThat(page.getReferenceType()).as("owner type of page %s", page.getName()).isEqualTo(PageReferenceType.ENVIRONMENT);
        assertThat(page.getReferenceId()).as("owner of page %s", page.getName()).isEqualTo(ENVIRONMENT);
    }

    private List<Page> rootPages() {
        return store
            .values()
            .stream()
            .filter(page -> "ROOT".equals(page.getType()))
            .toList();
    }

    private List<Page> importedPages() {
        return store
            .values()
            .stream()
            .filter(page -> !"ROOT".equals(page.getType()))
            .toList();
    }

    private void makeEveryPageDueForAutoFetch() {
        Date past = Date.from(Instant.now().minus(10, ChronoUnit.SECONDS));
        store.values().forEach(page -> page.setUpdatedAt(past));
    }

    private ImportPageEntity anImport() {
        PageSourceEntity source = new PageSourceEntity();
        source.setType(SOURCE_TYPE);
        try {
            source.setConfiguration(mapper.readTree(autoFetchSourceConfiguration()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        ImportPageEntity importPage = new ImportPageEntity();
        importPage.setType(PageType.ROOT);
        importPage.setSource(source);
        importPage.setPublished(true);
        importPage.setVisibility(Visibility.PUBLIC);
        importPage.setLastContributor("user");
        return importPage;
    }

    private static String autoFetchSourceConfiguration() {
        return "{\"filepath\":\"/\",\"autoFetch\":true,\"fetchCron\":\"* * * * * *\"}";
    }

    private void storeTenantBPage(String id, String type, String name, String parentId) {
        Page page = anApiPage(id, type, name, autoFetchSourceConfiguration());
        page.setReferenceType(PageReferenceType.ENVIRONMENT);
        page.setReferenceId(OTHER_ENVIRONMENT);
        page.setParentId(parentId);
        page.setContent("Tenant B content");
        store.put(id, page);
    }

    private static Page anApiPage(String id, String type, String name, String sourceConfiguration) {
        PageSource source = new PageSource();
        source.setType(SOURCE_TYPE);
        source.setConfiguration(sourceConfiguration);
        Page page = new Page();
        page.setId(id);
        page.setType(type);
        page.setName(name);
        page.setReferenceType(PageReferenceType.API);
        page.setReferenceId(API_ID);
        page.setSource(source);
        page.setPublished(true);
        page.setVisibility("PUBLIC");
        page.setCreatedAt(new Date());
        page.setUpdatedAt(new Date());
        return page;
    }

    private void givenFilesFetcher() throws Exception {
        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        lenient().when(fetcherPlugin.clazz()).thenReturn(PageService_AutoFetchFilesMockFetcher.class.getName());
        lenient().when(fetcherPlugin.configuration()).thenReturn((Class) PageService_AutoFetchFilesFetcherConfiguration.class);
        lenient().when(fetcherPlugin.fetcher()).thenReturn((Class) PageService_AutoFetchFilesMockFetcher.class);
        lenient().when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        lenient()
            .when(fetcherConfigurationFactory.create(any(), anyString()))
            .thenAnswer(invocation ->
                mapper.readValue((String) invocation.getArgument(1), PageService_AutoFetchFilesFetcherConfiguration.class)
            );
        lenient().when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mock(AutowireCapableBeanFactory.class));
        lenient().when(graviteeDescriptorService.descriptorName()).thenReturn(".gravitee.json");
    }

    private void givenPageStore() throws Exception {
        lenient()
            .when(pageRepository.create(any()))
            .thenAnswer(invocation -> {
                Page page = invocation.getArgument(0);
                store.put(page.getId(), page);
                return page;
            });
        lenient()
            .when(pageRepository.update(any()))
            .thenAnswer(invocation -> {
                Page page = invocation.getArgument(0);
                store.put(page.getId(), page);
                return page;
            });
        lenient()
            .when(pageRepository.findById(any()))
            .thenAnswer(invocation -> Optional.ofNullable(store.get(invocation.getArgument(0))));
        lenient()
            .when(pageRepository.search(any()))
            .thenAnswer(invocation -> {
                PageCriteria criteria = invocation.getArgument(0);
                return store
                    .values()
                    .stream()
                    .filter(page -> matches(criteria, page))
                    .collect(Collectors.toList());
            });
    }

    private static boolean matches(PageCriteria criteria, Page page) {
        return (
            matchesIfSet(criteria.getReferenceId(), page.getReferenceId()) &&
            matchesIfSet(criteria.getReferenceType(), page.getReferenceType() == null ? null : page.getReferenceType().name()) &&
            matchesIfSet(criteria.getName(), page.getName()) &&
            matchesIfSet(criteria.getType(), page.getType()) &&
            matchesIfSet(criteria.getParent(), page.getParentId()) &&
            matchesIfSet(criteria.getVisibility(), page.getVisibility()) &&
            matchesIfSet(criteria.getHomepage(), page.isHomepage()) &&
            matchesIfSet(criteria.getPublished(), page.isPublished()) &&
            (!Boolean.TRUE.equals(criteria.getRootParent()) || page.getParentId() == null) &&
            (criteria.getUseAutoFetch() == null || criteria.getUseAutoFetch().equals(Boolean.TRUE.equals(page.getUseAutoFetch())))
        );
    }

    private static boolean matchesIfSet(Object criterion, Object value) {
        return criterion == null || Objects.equals(criterion, value);
    }
}
