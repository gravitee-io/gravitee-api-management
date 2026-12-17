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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.plugin.core.api.PluginManager;
import io.gravitee.plugin.fetcher.FetcherPlugin;
import io.gravitee.repository.management.api.EnvironmentRepository;
import io.gravitee.repository.management.api.PageRepository;
import io.gravitee.repository.management.model.Environment;
import io.gravitee.repository.management.model.Page;
import io.gravitee.repository.management.model.PageReferenceType;
import io.gravitee.repository.management.model.PageSource;
import io.gravitee.rest.api.fetcher.FetcherConfigurationFactory;
import io.gravitee.rest.api.model.ImportPageEntity;
import io.gravitee.rest.api.model.PageEntity;
import io.gravitee.rest.api.model.PageSourceEntity;
import io.gravitee.rest.api.model.PageType;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.GraviteeDescriptorService;
import io.gravitee.rest.api.service.PageRevisionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;

/**
 * Every documentation fetch goes through the destination check, while reading a page whose stored source is no longer
 * allowed keeps working.
 */
@ExtendWith(MockitoExtension.class)
class PageService_FetcherDestinationTest {

    private static final String FORBIDDEN_SOURCE = "{\"url\":\"http://127.0.0.1:18083/docs\"}";
    private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "envId");

    @InjectMocks
    private PageServiceImpl pageService;

    @Mock
    private PageRepository pageRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private PageRevisionService pageRevisionService;

    @Mock
    private PluginManager<FetcherPlugin> fetcherPluginManager;

    @Mock
    private FetcherConfigurationFactory fetcherConfigurationFactory;

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private ImportConfiguration importConfiguration;

    @Mock
    private GraviteeDescriptorService graviteeDescriptorService;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        pageService.setObjectMapper(mapper);
        PageService_UrlSourceMockFetcher.CALLS.set(0);

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn(PageService_UrlSourceMockFetcher.class.getName());
        when(fetcherPlugin.configuration()).thenReturn(PageService_UrlSourceFetcherConfiguration.class);
        when(fetcherPlugin.fetcher()).thenReturn(PageService_UrlSourceMockFetcher.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        when(fetcherConfigurationFactory.create(eq(PageService_UrlSourceFetcherConfiguration.class), anyString())).thenAnswer(invocation ->
            new PageService_UrlSourceFetcherConfiguration(mapper.readTree((String) invocation.getArgument(1)).get("url").asText())
        );
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mock(AutowireCapableBeanFactory.class));
        lenient().when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
    }

    @Test
    void should_refuse_a_directory_import_whose_source_is_private() throws Exception {
        assertThatThrownBy(() -> pageService.importFiles(EXECUTION_CONTEXT, anImportFrom(FORBIDDEN_SOURCE))).isInstanceOf(
            UrlForbiddenException.class
        );

        assertThat(PageService_UrlSourceMockFetcher.CALLS).hasValue(0);
        verify(pageRepository, never()).create(any());
        verify(pageRepository, never()).update(any());
    }

    @Test
    void should_keep_the_stored_root_page_when_a_directory_import_is_refused() throws Exception {
        Page storedRoot = aPageWithStoredSource("{\"url\":\"https://203.0.113.10/docs\"}");
        storedRoot.setType(PageType.ROOT.name());
        lenient().when(pageRepository.search(any())).thenReturn(List.of(storedRoot));

        assertThatThrownBy(() -> pageService.importFiles(EXECUTION_CONTEXT, anImportFrom(FORBIDDEN_SOURCE))).isInstanceOf(
            UrlForbiddenException.class
        );

        verify(pageRepository, never()).update(any());
        verify(pageRepository, never()).create(any());
    }

    @Test
    void should_refuse_an_auto_fetch_whose_source_became_forbidden() throws Exception {
        Page page = aPageWithStoredSource(FORBIDDEN_SOURCE);
        page.setType(PageType.ROOT.name());
        when(pageRepository.search(any())).thenReturn(List.of(page));
        when(environmentRepository.findById("envId")).thenReturn(
            Optional.of(Environment.builder().id("envId").organizationId("DEFAULT").build())
        );

        long fetchedPages = pageService.execAutoFetch();

        assertThat(fetchedPages).isZero();
        assertThat(PageService_UrlSourceMockFetcher.CALLS).hasValue(0);
        verify(pageRepository, never()).update(any());
        verify(pageRepository, never()).create(any());
    }

    @Test
    void should_still_read_a_page_whose_stored_source_is_now_forbidden() throws Exception {
        when(pageRepository.findById("page-id")).thenReturn(Optional.of(aPageWithStoredSource(FORBIDDEN_SOURCE)));

        PageEntity page = pageService.findById("page-id");

        assertThat(mapper.readTree(page.getSource().getConfiguration()).get("url").asText()).isEqualTo("http://127.0.0.1:18083/docs");
        assertThat(PageService_UrlSourceMockFetcher.CALLS).hasValue(0);
    }

    private ImportPageEntity anImportFrom(String configuration) throws Exception {
        PageSourceEntity source = new PageSourceEntity();
        source.setType("url-fetcher");
        source.setConfiguration(mapper.readTree(configuration));
        ImportPageEntity importPage = new ImportPageEntity();
        importPage.setSource(source);
        importPage.setPublished(true);
        return importPage;
    }

    private static Page aPageWithStoredSource(String configuration) {
        PageSource source = new PageSource();
        source.setType("url-fetcher");
        source.setConfiguration(configuration);
        Page page = new Page();
        page.setId("page-id");
        page.setName("readme");
        page.setType(PageType.MARKDOWN.name());
        page.setReferenceType(PageReferenceType.ENVIRONMENT);
        page.setReferenceId("envId");
        page.setVisibility("PUBLIC");
        page.setUseAutoFetch(true);
        page.setUpdatedAt(new Date(0));
        page.setSource(source);
        return page;
    }
}
