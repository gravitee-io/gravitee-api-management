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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.plugin.core.api.PluginManager;
import io.gravitee.plugin.fetcher.FetcherPlugin;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.EnvironmentRepository;
import io.gravitee.repository.management.api.PageRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Environment;
import io.gravitee.repository.management.model.Page;
import io.gravitee.repository.management.model.PageReferenceType;
import io.gravitee.repository.management.model.PageSource;
import io.gravitee.rest.api.fetcher.FetcherConfigurationFactory;
import io.gravitee.rest.api.model.PageSourceEntity;
import io.gravitee.rest.api.model.PageType;
import io.gravitee.rest.api.model.UpdatePageEntity;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Date;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;

/**
 * @author Eric LELEU (eric.leleu at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
public class PageService_AutoFetchTest {

    private static final String PAGE_ID = "ba01aef0-e3da-4499-81ae-f0e3daa4995a";

    @InjectMocks
    private PageServiceImpl pageService = new PageServiceImpl();

    @Mock
    private PageRepository pageRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private PluginManager<FetcherPlugin> fetcherPluginManager;

    @Mock
    private FetcherConfigurationFactory fetcherConfigurationFactory;

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private GraviteeDescriptorServiceImpl graviteeDescriptorService;

    @Mock
    private ImportConfiguration importConfiguration;

    @Mock
    private Page mockPage;

    @Mock
    private Page mockRootPage;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    public void setUp() throws Exception {
        pageService.setObjectMapper(mapper);
        lenient().when(mockPage.toBuilder()).thenCallRealMethod();
        lenient()
            .when(environmentRepository.findById("envId"))
            .thenReturn(Optional.of(Environment.builder().id("envId").organizationId("DEFAULT").build()));
        lenient().when(apiRepository.findById("apiid")).thenReturn(Optional.of(Api.builder().id("apiid").environmentId("envId").build()));
    }

    // A page's audit records a copy of it, made with its builder
    private static Page pageMock() {
        Page page = mock(Page.class);
        lenient().when(page.toBuilder()).thenCallRealMethod();
        return page;
    }

    @Test
    public void shouldNotFetch_NoSourcePage() throws Exception {
        when(mockPage.getSource()).thenReturn(null);
        when(pageRepository.search(any())).thenReturn(Arrays.asList(mockPage));

        long pages = pageService.execAutoFetch();
        assertEquals(0, pages);

        verify(pageRepository, times(0)).update(any());
        verify(pageRepository, times(0)).create(any());
    }

    @Test
    public void shouldNotFetch_SourcePage_NoAutoFetch() throws Exception {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{}");
        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getReferenceId()).thenReturn("envId");
        when(pageRepository.search(any())).thenReturn(Arrays.asList(mockPage));

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportDescriptorMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockDescriptorFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportDescriptorMockFetcher> mockFetcherClass = PageService_ImportDescriptorMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockDescriptorFetcherConfiguration fetcherConfiguration = new PageService_MockDescriptorFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockDescriptorFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);

        long pages = pageService.execAutoFetch();
        assertEquals(0, pages);

        verify(pageRepository, times(0)).update(any());
        verify(pageRepository, times(0)).create(any());
    }

    @Test
    public void shouldFetch_SourcePage_AutoFetch() throws Exception {
        PageSource pageSource = new PageSource();

        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* * * * * *\"}");
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getReferenceId()).thenReturn("envId");
        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getUpdatedAt()).thenReturn(new Date(Instant.now().minus(2, ChronoUnit.SECONDS).toEpochMilli()));
        when(mockPage.getVisibility()).thenReturn("PUBLIC");
        when(pageRepository.search(any())).thenReturn(Arrays.asList(mockPage));
        when(pageRepository.update(any())).thenReturn(mockPage);

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportSimplePageMockFetcher> mockFetcherClass = PageService_ImportSimplePageMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceCronValue("* * * * * *");
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(true);

        long pages = pageService.execAutoFetch();
        assertEquals(1, pages);

        verify(pageRepository, times(1)).update(any());
        verify(pageRepository, times(0)).create(any());
    }

    @Test
    public void shouldNotFetch_SourcePage_AutoFetch_NotRequiredYet() throws Exception {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* 10 * * * *\"}");
        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getReferenceId()).thenReturn("envId");
        when(mockPage.getUpdatedAt()).thenReturn(new Date(Instant.now().toEpochMilli()));
        when(pageRepository.search(any())).thenReturn(Arrays.asList(mockPage));

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportSimplePageMockFetcher> mockFetcherClass = PageService_ImportSimplePageMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceCronValue("* 10 * * * *");
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(true);

        long pages = pageService.execAutoFetch();
        assertEquals(0, pages);

        verify(pageRepository, times(0)).update(any());
        verify(pageRepository, times(0)).create(any());
    }

    @Test
    public void shouldNotFetch_Descriptor_AutoFetch() throws Exception {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* * * * * *\"}");

        when(mockRootPage.getSource()).thenReturn(pageSource);
        when(mockRootPage.getReferenceId()).thenReturn("apiid");
        when(mockRootPage.getReferenceType()).thenReturn(PageReferenceType.API);
        when(mockRootPage.getType()).thenReturn(PageType.ROOT.name());
        when(mockRootPage.getUpdatedAt()).thenReturn(new Date(Instant.now().minus(2, ChronoUnit.SECONDS).toEpochMilli()));
        when(mockRootPage.getVisibility()).thenReturn("PUBLIC");

        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getId()).thenReturn("someid");
        when(mockPage.getReferenceId()).thenReturn("apiid");
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.API);
        when(mockPage.getType()).thenReturn(PageType.MARKDOWN.name());
        when(mockPage.getUpdatedAt()).thenReturn(new Date(Instant.now().minus(2, ChronoUnit.SECONDS).toEpochMilli()));
        when(mockPage.getVisibility()).thenReturn("PUBLIC");

        when(pageRepository.findById(any())).thenReturn(Optional.of(mockPage));
        when(pageRepository.update(any())).thenReturn(mockPage);
        when(pageRepository.search(any())).thenReturn(Arrays.asList(mockRootPage)).thenReturn(Arrays.asList(mockPage));

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportAutFetchDescriptorMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockAutoFetchDescriptorFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportAutFetchDescriptorMockFetcher> mockFetcherClass = PageService_ImportAutFetchDescriptorMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockAutoFetchDescriptorFetcherConfiguration fetcherConfiguration =
            new PageService_MockAutoFetchDescriptorFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockAutoFetchDescriptorFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);
        when(pageRepository.update(any())).thenReturn(mockPage);
        when(graviteeDescriptorService.descriptorName()).thenReturn(".gravitee.json");
        when(graviteeDescriptorService.read(anyString())).thenCallRealMethod();

        pageService.execAutoFetch();
        verify(pageRepository, times(11)).update(any());
    }

    @Test
    public void shouldSetUseAutoFetch_True() throws TechnicalException {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* 10 * * * *\"}");
        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getOrder()).thenReturn(1);
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());
        when(pageRepository.findById(PAGE_ID)).thenReturn(Optional.of(mockPage));
        when(pageRepository.update(any())).thenAnswer(returnsFirstArg());

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportSimplePageMockFetcher> mockFetcherClass = PageService_ImportSimplePageMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(true);

        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("autoFetch", true);
        node.put("fetchCron", "* 5 * * * *");

        PageSourceEntity pageSourceEntity = new PageSourceEntity();
        pageSourceEntity.setConfiguration(node);
        pageSourceEntity.setType("type");
        UpdatePageEntity updatePageEntity = new UpdatePageEntity();
        updatePageEntity.setSource(pageSourceEntity);
        updatePageEntity.setContent("existing content");
        updatePageEntity.setOrder(1);

        pageService.update(GraviteeContext.getExecutionContext(), PAGE_ID, updatePageEntity);

        verify(pageRepository).update(argThat(page -> page.getUseAutoFetch() != null && page.getUseAutoFetch() == true));
    }

    @Test
    public void shouldSetUseAutoFetch_Null() throws TechnicalException {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* 10 * * * *\"}");
        when(mockPage.getSource()).thenReturn(pageSource);
        when(mockPage.getOrder()).thenReturn(1);
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());
        when(pageRepository.findById(PAGE_ID)).thenReturn(Optional.of(mockPage));
        when(pageRepository.update(any())).thenAnswer(returnsFirstArg());

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        Class<PageService_ImportSimplePageMockFetcher> mockFetcherClass = PageService_ImportSimplePageMockFetcher.class;
        when(fetcherPlugin.fetcher()).thenReturn(mockFetcherClass);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory mockAutowireCapableBeanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mockAutowireCapableBeanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(false);

        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("autoFetch", false);

        PageSourceEntity pageSourceEntity = new PageSourceEntity();
        pageSourceEntity.setConfiguration(node);
        pageSourceEntity.setType("type");
        UpdatePageEntity updatePageEntity = new UpdatePageEntity();
        updatePageEntity.setSource(pageSourceEntity);
        updatePageEntity.setContent("existing content");
        updatePageEntity.setOrder(1);

        pageService.update(GraviteeContext.getExecutionContext(), PAGE_ID, updatePageEntity);

        verify(pageRepository).update(argThat(page -> page.getUseAutoFetch() == null));
    }

    @Test
    public void shouldNotSetUseAutoFetch() throws TechnicalException {
        when(mockPage.getOrder()).thenReturn(1);
        when(mockPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(mockPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());
        when(pageRepository.findById(PAGE_ID)).thenReturn(Optional.of(mockPage));
        when(pageRepository.update(any())).thenAnswer(returnsFirstArg());

        UpdatePageEntity updatePageEntity = new UpdatePageEntity();
        updatePageEntity.setSource(null);
        updatePageEntity.setContent("existing content");
        updatePageEntity.setOrder(1);

        pageService.update(GraviteeContext.getExecutionContext(), PAGE_ID, updatePageEntity);
        verify(pageRepository).update(argThat(page -> page.getUseAutoFetch() == null));
    }

    @Test
    public void should_continue_auto_fetch_when_one_page_fails() throws Exception {
        PageSource pageSource = new PageSource();
        pageSource.setType("type");
        pageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* * * * * *\"}");
        Date updatedAt = new Date(Instant.now().minus(2, ChronoUnit.SECONDS).toEpochMilli());

        Page firstPage = pageMock();
        when(firstPage.getSource()).thenReturn(pageSource);
        when(firstPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(firstPage.getReferenceId()).thenReturn("envId");
        when(firstPage.getUpdatedAt()).thenReturn(updatedAt);
        when(firstPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());

        Page failingPage = pageMock();
        when(failingPage.getSource()).thenReturn(pageSource);
        when(failingPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(failingPage.getReferenceId()).thenReturn("envId");
        when(failingPage.getUpdatedAt()).thenReturn(updatedAt);
        when(failingPage.getId()).thenReturn("failing-page-id");
        when(failingPage.getType()).thenThrow(new TechnicalManagementException("Unable to update fetched page"));

        Page lastPage = pageMock();
        when(lastPage.getSource()).thenReturn(pageSource);
        when(lastPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(lastPage.getReferenceId()).thenReturn("envId");
        when(lastPage.getUpdatedAt()).thenReturn(updatedAt);
        when(lastPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());

        when(pageRepository.search(any())).thenReturn(Arrays.asList(firstPage, failingPage, lastPage));
        when(pageRepository.update(any())).thenAnswer(returnsFirstArg());

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        when(fetcherPlugin.fetcher()).thenReturn(PageService_ImportSimplePageMockFetcher.class);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(beanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceCronValue("* * * * * *");
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(true);

        long fetchedPages = pageService.execAutoFetch();

        assertEquals(2, fetchedPages);
        verify(pageRepository).update(firstPage);
        verify(pageRepository).update(lastPage);
    }

    @ParameterizedTest
    @NullAndEmptySource
    public void should_continue_auto_fetch_when_page_source_configuration_is_invalid(String sourceConfiguration) throws Exception {
        PageSource invalidPageSource = new PageSource();
        invalidPageSource.setType("type");
        invalidPageSource.setConfiguration(sourceConfiguration);

        Page invalidPage = pageMock();
        when(invalidPage.getSource()).thenReturn(invalidPageSource);
        when(invalidPage.getId()).thenReturn("invalid-page-id");

        PageSource validPageSource = new PageSource();
        validPageSource.setType("type");
        validPageSource.setConfiguration("{\"autoFetch\": true, \"fetchCron\" : \"* * * * * *\"}");

        Page validPage = pageMock();
        when(validPage.getSource()).thenReturn(validPageSource);
        when(validPage.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(validPage.getReferenceId()).thenReturn("envId");
        when(validPage.getUpdatedAt()).thenReturn(new Date(Instant.now().minus(2, ChronoUnit.SECONDS).toEpochMilli()));
        when(validPage.getVisibility()).thenReturn(Visibility.PUBLIC.name());

        when(pageRepository.search(any())).thenReturn(Arrays.asList(invalidPage, validPage));
        when(pageRepository.update(any())).thenAnswer(returnsFirstArg());

        FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
        when(fetcherPlugin.clazz()).thenReturn("io.gravitee.rest.api.service.impl.PageService_ImportSimplePageMockFetcher");
        when(fetcherPlugin.configuration()).thenReturn(PageService_MockSinglePageFetcherConfiguration.class);
        when(fetcherPluginManager.get(any())).thenReturn(fetcherPlugin);
        when(fetcherPlugin.fetcher()).thenReturn(PageService_ImportSimplePageMockFetcher.class);
        PageService_MockSinglePageFetcherConfiguration fetcherConfiguration = new PageService_MockSinglePageFetcherConfiguration();
        when(fetcherConfigurationFactory.create(eq(PageService_MockSinglePageFetcherConfiguration.class), anyString())).thenReturn(
            fetcherConfiguration
        );
        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(beanFactory);
        PageService_MockSinglePageFetcherConfiguration.forceCronValue("* * * * * *");
        PageService_MockSinglePageFetcherConfiguration.forceAutoFetchValue(true);

        long fetchedPages = pageService.execAutoFetch();

        assertEquals(1, fetchedPages);
        verify(pageRepository).update(validPage);
    }
}
