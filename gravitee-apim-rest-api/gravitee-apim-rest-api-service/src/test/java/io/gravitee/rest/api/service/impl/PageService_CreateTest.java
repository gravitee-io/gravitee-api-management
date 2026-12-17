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

import static io.gravitee.rest.api.service.impl.PageServiceImplTests.executionContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.google.common.base.Charsets;
import com.google.common.io.Resources;
import freemarker.template.TemplateException;
import io.gravitee.common.http.MediaType;
import io.gravitee.plugin.core.api.PluginManager;
import io.gravitee.plugin.fetcher.FetcherPlugin;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.PageRepository;
import io.gravitee.repository.management.model.Page;
import io.gravitee.repository.management.model.PageReferenceType;
import io.gravitee.rest.api.fetcher.FetcherConfigurationFactory;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.settings.OpenAPIDocViewer;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.MetadataService;
import io.gravitee.rest.api.service.PageRevisionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.*;
import io.gravitee.rest.api.service.notification.NotificationTemplateService;
import io.gravitee.rest.api.service.sanitizer.HtmlSanitizer;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.v4.ApiTemplateService;
import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PageService_CreateTest {

    private static final String API_ID = "myAPI";
    private static final String PAGE_ID = "ba01aef0-e3da-4499-81ae-f0e3daa4995a";

    @InjectMocks
    private PageServiceImpl pageService = new PageServiceImpl();

    @Mock
    private PageRepository pageRepository;

    @Mock
    private NewPageEntity newPage;

    @Mock
    private Page page1;

    @Mock
    private ApiService apiService;

    @Mock
    private AuditService auditService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private PageRevisionService pageRevisionService;

    @Mock
    private MetadataService metadataService;

    @Mock
    private ImportConfiguration importConfiguration;

    @Mock
    private PluginManager<FetcherPlugin> fetcherPluginManager;

    @Mock
    private FetcherConfigurationFactory fetcherConfigurationFactory;

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private NotificationTemplateService notificationTemplateService;

    @Mock
    private ApiTemplateService apiTemplateService;

    @Mock
    private ConfigService configService;

    @Mock
    private PortalSettingsEntity portalSettings;

    @Mock
    private OpenAPIDocViewer openAPIDocViewer;

    @Mock
    private OpenAPIDocViewer.OpenAPIDocType openAPIDocType;

    @Mock
    private HtmlSanitizer htmlSanitizer;

    private PageEntity getPage(String resource, String contentType) throws IOException {
        URL url = Resources.getResource(resource);
        String descriptor = Resources.toString(url, Charsets.UTF_8);
        PageEntity pageEntity = new PageEntity();
        pageEntity.setContent(descriptor);
        pageEntity.setContentType(contentType);
        return pageEntity;
    }

    private Page environmentPage() {
        Page page = new Page();
        page.setReferenceType(PageReferenceType.ENVIRONMENT);
        page.setReferenceId("DEFAULT");
        return page;
    }

    private void mockEnvironmentParent(String id, PageType type) throws TechnicalException {
        Page parent = environmentPage();
        parent.setId(id);
        parent.setType(type.name());
        doReturn(Optional.of(parent)).when(pageRepository).findById(id);
    }

    @Test
    public void shouldCreatePage() throws TechnicalException, IOException {
        final String name = "MARKDOWN";
        final String contrib = "contrib";
        final String content = getPage("io/gravitee/rest/api/management/service/swagger-v1.json", MediaType.APPLICATION_JSON).getContent();
        final String type = "MARKDOWN";

        when(page1.getId()).thenReturn(PAGE_ID);
        when(page1.getName()).thenReturn(name);
        when(page1.getReferenceId()).thenReturn(API_ID);
        when(page1.getType()).thenReturn(type);
        when(page1.getLastContributor()).thenReturn(contrib);
        when(page1.getOrder()).thenReturn(1);
        when(page1.getContent()).thenReturn(content);
        when(page1.getReferenceType()).thenReturn(PageReferenceType.ENVIRONMENT);
        when(page1.getReferenceId()).thenReturn("envId");
        when(page1.getVisibility()).thenReturn("PUBLIC");
        when(page1.toBuilder()).thenReturn(new Page().toBuilder());

        when(pageRepository.create(any())).thenReturn(page1);

        when(newPage.getName()).thenReturn(name);
        when(newPage.getOrder()).thenReturn(1);
        when(newPage.getContent()).thenReturn(content);
        when(newPage.getLastContributor()).thenReturn(contrib);
        when(newPage.getType()).thenReturn(PageType.SWAGGER);
        when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);
        when(newPage.getAttachedMedia()).thenReturn(List.of(new PageMediaEntity()));

        final PageEntity createdPage = pageService.createPage(new ExecutionContext("DEFAULT", "envId"), API_ID, newPage);

        verify(pageRepository).create(
            argThat(
                pageToCreate ->
                    pageToCreate.getId().split("-").length == 5 &&
                    API_ID.equals(pageToCreate.getReferenceId()) &&
                    PageReferenceType.API.equals(pageToCreate.getReferenceType()) &&
                    pageToCreate.getAttachedMedia().size() == 1 &&
                    name.equals(pageToCreate.getName()) &&
                    contrib.equals(pageToCreate.getLastContributor()) &&
                    content.equals(pageToCreate.getContent()) &&
                    PageType.SWAGGER.name().equals(pageToCreate.getType()) &&
                    pageToCreate.getCreatedAt() != null &&
                    pageToCreate.getUpdatedAt() != null &&
                    pageToCreate.getCreatedAt().equals(pageToCreate.getUpdatedAt())
            )
        );
        assertNotNull(createdPage);
        assertEquals(5, createdPage.getId().split("-").length);
        assertEquals(1, createdPage.getOrder());
        assertEquals(content, createdPage.getContent());
        assertEquals(contrib, createdPage.getLastContributor());
        assertEquals(type, createdPage.getType());
        // create revision for MD page
        verify(pageRevisionService).create(page1);
    }

    @Test
    public void shouldNotCreateBecauseTechnicalException() throws TechnicalException, IOException {
        assertThrows(TechnicalManagementException.class, () -> {
            final String name = "PAGE_NAME";
            when(newPage.getName()).thenReturn(name);
            when(newPage.getType()).thenReturn(PageType.SWAGGER);
            when(newPage.getContent()).thenReturn(
                getPage("io/gravitee/rest/api/management/service/swagger-v1.json", MediaType.APPLICATION_JSON).getContent()
            );
            when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);

            when(pageRepository.create(any(Page.class))).thenThrow(TechnicalException.class);

            pageService.createPage(GraviteeContext.getExecutionContext(), API_ID, newPage);

            verify(pageRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateFolderinFolderOfSystemFolderPage() throws TechnicalException {
        assertThrows(PageFolderActionException.class, () -> {
            Page systemFolder = environmentPage();
            systemFolder.setId("SYS");
            systemFolder.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

            Page folderInSystemFolder = environmentPage();
            folderInSystemFolder.setId("FOLD_IN_SYS");
            folderInSystemFolder.setType("FOLDER");
            folderInSystemFolder.setParentId("SYS");
            doReturn(Optional.of(folderInSystemFolder)).when(pageRepository).findById("FOLD_IN_SYS");

            NewPageEntity newFolder = new NewPageEntity();
            newFolder.setType(PageType.FOLDER);
            newFolder.setParentId("FOLD_IN_SYS");

            pageService.createPage(GraviteeContext.getExecutionContext(), newFolder);
        });
    }

    @Test
    public void shouldCreateFolderInSystemFolderPage() throws TechnicalException {
        Page systemFolder = environmentPage();
        systemFolder.setId("SYS");
        systemFolder.setType("SYSTEM_FOLDER");
        doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

        NewPageEntity newFolder = new NewPageEntity();
        newFolder.setType(PageType.FOLDER);
        newFolder.setParentId("SYS");
        newFolder.setVisibility(Visibility.PUBLIC);

        Page createdPage = new Page();
        createdPage.setId("NEW_FOLD");
        createdPage.setReferenceId("DEFAULT");
        createdPage.setReferenceType(PageReferenceType.ENVIRONMENT);
        createdPage.setVisibility("PUBLIC");
        createdPage.setType(PageType.FOLDER.toString());
        doReturn(createdPage).when(pageRepository).create(any());

        final PageEntity createdFolder = pageService.createPage(new ExecutionContext("DEFAULT", "DEFAULT"), newFolder);
        assertNotNull(createdFolder);

        verify(pageRevisionService, times(0)).create(any());
    }

    @Test
    public void shouldNotCreateSwaggerInSystemFolderPage() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page systemFolder = environmentPage();
            systemFolder.setId("SYS");
            systemFolder.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

            NewPageEntity newFolder = new NewPageEntity();
            newFolder.setType(PageType.SWAGGER);
            newFolder.setParentId("SYS");

            pageService.createPage(GraviteeContext.getExecutionContext(), newFolder);
        });
    }

    @Test
    public void shouldNotCreateMarkdownInSystemFolderPage() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page systemFolder = environmentPage();
            systemFolder.setId("SYS");
            systemFolder.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

            NewPageEntity newFolder = new NewPageEntity();
            newFolder.setType(PageType.MARKDOWN);
            newFolder.setParentId("SYS");

            pageService.createPage(GraviteeContext.getExecutionContext(), newFolder);
        });
    }

    @Test
    public void shouldNotCreateLinkOfSystemFolder() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page systemFolder = environmentPage();
            systemFolder.setId("SYS");
            systemFolder.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.LINK_RESOURCE_TYPE, PageConfigurationKeys.LINK_RESOURCE_TYPE_PAGE);

            NewPageEntity newLink = new NewPageEntity();
            newLink.setType(PageType.LINK);
            newLink.setParentId("SYS");
            newLink.setConfiguration(conf);
            newLink.setContent("SYS");

            pageService.createPage(GraviteeContext.getExecutionContext(), newLink);
        });
    }

    @Test
    public void shouldNotCreateLinkOfFolderInSystemFolder() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page systemFolder = environmentPage();
            systemFolder.setId("SYS");
            systemFolder.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(systemFolder)).when(pageRepository).findById("SYS");

            Page folderInSystemFolder = environmentPage();
            folderInSystemFolder.setId("FOLD_IN_SYS");
            folderInSystemFolder.setType("FOLDER");
            folderInSystemFolder.setParentId("SYS");
            doReturn(Optional.of(folderInSystemFolder)).when(pageRepository).findById("FOLD_IN_SYS");

            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.LINK_RESOURCE_TYPE, PageConfigurationKeys.LINK_RESOURCE_TYPE_PAGE);

            NewPageEntity newLink = new NewPageEntity();
            newLink.setType(PageType.LINK);
            newLink.setParentId("SYS");
            newLink.setConfiguration(conf);
            newLink.setContent("FOLD_IN_SYS");

            pageService.createPage(GraviteeContext.getExecutionContext(), newLink);
        });
    }

    @Test
    public void shouldCreatePublishedLinkForRoot() throws TechnicalException {
        mockEnvironmentParent("SYS", PageType.SYSTEM_FOLDER);
        Map<String, String> conf = new HashMap<>();
        conf.put(PageConfigurationKeys.LINK_RESOURCE_TYPE, PageConfigurationKeys.LINK_RESOURCE_TYPE_EXTERNAL);

        NewPageEntity newFolder = new NewPageEntity();
        newFolder.setType(PageType.LINK);
        newFolder.setParentId("SYS");
        newFolder.setConfiguration(conf);
        newFolder.setContent("root");
        newFolder.setVisibility(Visibility.PUBLIC);

        Page createdPage = new Page();
        createdPage.setId("NEW_LINK");
        createdPage.setReferenceId("DEFAULT");
        createdPage.setReferenceType(PageReferenceType.ENVIRONMENT);
        createdPage.setVisibility("PUBLIC");
        createdPage.setType(PageType.LINK.toString());
        doReturn(createdPage).when(pageRepository).create(any());

        pageService.createPage(new ExecutionContext("DEFAULT", "DEFAULT"), newFolder);
        verify(pageRepository).create(argThat(p -> p.isPublished() == true));
        // do not create revision for Link
        verify(pageRevisionService, times(0)).create(any());
    }

    @Test
    public void shouldCopyPublishedStateWhenCreateLink() throws TechnicalException {
        mockEnvironmentParent("SYS", PageType.SYSTEM_FOLDER);
        Page page = environmentPage();
        page.setId("PAGE");
        page.setType("MARKDOWN");
        page.setPublished(true);
        page.setVisibility("PUBLIC");
        doReturn(Optional.of(page)).when(pageRepository).findById(PAGE_ID);

        Map<String, String> conf = new HashMap<>();
        conf.put(PageConfigurationKeys.LINK_RESOURCE_TYPE, PageConfigurationKeys.LINK_RESOURCE_TYPE_PAGE);

        NewPageEntity newLink = new NewPageEntity();
        newLink.setType(PageType.LINK);
        newLink.setParentId("SYS");
        newLink.setConfiguration(conf);
        newLink.setContent(PAGE_ID);
        newLink.setVisibility(Visibility.PUBLIC);

        Page createdPage = new Page();
        createdPage.setId("NEW_LINK");
        createdPage.setReferenceId("DEFAULT");
        createdPage.setReferenceType(PageReferenceType.ENVIRONMENT);
        createdPage.setVisibility("PUBLIC");
        createdPage.setType(PageType.LINK.toString());
        doReturn(createdPage).when(pageRepository).create(any());

        pageService.createPage(new ExecutionContext("DEFAULT", "DEFAULT"), newLink);
        verify(pageRepository).create(argThat(p -> p.isPublished() == true));
        // do not create revision for Link
        verify(pageRevisionService, times(0)).create(any());
    }

    @Test
    public void shouldNotCreateTranslationPageIfNoParent() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldNotCreateTranslationPageWithoutConfiguration() throws TechnicalException {
        mockEnvironmentParent("FOLDER", PageType.FOLDER);
        assertThrows(PageActionException.class, () -> {
            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId("FOLDER");

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldNotCreateTranslationPageWithoutLang() throws TechnicalException {
        mockEnvironmentParent("FOLDER", PageType.FOLDER);
        assertThrows(PageActionException.class, () -> {
            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId("FOLDER");

            Map<String, String> conf = new HashMap<>();
            newTranslation.setConfiguration(conf);

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldNotCreateTranslationPageIfParentIsSystemFolder() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page parentPage = environmentPage();
            parentPage.setType("SYSTEM_FOLDER");
            doReturn(Optional.of(parentPage)).when(pageRepository).findById("SYS_FOLDER");

            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId("SYS_FOLDER");
            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.TRANSLATION_LANG, "fr");
            newTranslation.setConfiguration(conf);

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldNotCreateTranslationPageIfParentIsRoot() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page parentPage = environmentPage();
            parentPage.setType("ROOT");
            doReturn(Optional.of(parentPage)).when(pageRepository).findById("ROOT");

            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId("ROOT");
            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.TRANSLATION_LANG, "fr");
            newTranslation.setConfiguration(conf);

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldNotCreateTranslationPageIfParentIsTranslation() throws TechnicalException {
        assertThrows(PageActionException.class, () -> {
            Page parentPage = environmentPage();
            parentPage.setType("TRANSLATION");
            doReturn(Optional.of(parentPage)).when(pageRepository).findById("TRANSLATION");

            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId("TRANSLATION");

            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.TRANSLATION_LANG, "fr");
            newTranslation.setConfiguration(conf);

            pageService.createPage(GraviteeContext.getExecutionContext(), newTranslation);
        });
    }

    @Test
    public void shouldCopyPublishedStateWhenCreateTranslation() throws TechnicalException {
        Page page = environmentPage();
        page.setId(PAGE_ID);
        page.setType("MARKDOWN");
        page.setPublished(true);
        doReturn(Optional.of(page)).when(pageRepository).findById(PAGE_ID);

        NewPageEntity newTranslation = new NewPageEntity();
        newTranslation.setType(PageType.TRANSLATION);
        newTranslation.setParentId(PAGE_ID);
        Map<String, String> conf = new HashMap<>();
        conf.put(PageConfigurationKeys.TRANSLATION_LANG, "fr");
        newTranslation.setConfiguration(conf);
        newTranslation.setPublished(false);
        newTranslation.setVisibility(Visibility.PUBLIC);

        Page createdPage = new Page();
        createdPage.setId("NEW_TRANSLATION");
        createdPage.setType("TRANSLATION");
        createdPage.setReferenceId("DEFAULT");
        createdPage.setReferenceType(PageReferenceType.ENVIRONMENT);
        createdPage.setVisibility("PUBLIC");
        doReturn(createdPage).when(pageRepository).create(any());

        pageService.createPage(new ExecutionContext("DEFAULT", "DEFAULT"), newTranslation);
        verify(pageRepository).create(argThat(p -> p.isPublished() == true));
        // create revision for translate if the parent page is a Markdown or Swagger
        verify(pageRevisionService, times(1)).create(any());
    }

    @Test
    public void shouldNotCreateTranslationBecausePageContentUnsafeException() throws TechnicalException {
        assertThrows(PageContentUnsafeException.class, () -> {
            setField(pageService, "markdownSanitize", true);
            Page page = environmentPage();
            page.setId(PAGE_ID);
            page.setType("MARKDOWN");
            page.setPublished(true);
            doReturn(Optional.of(page)).when(pageRepository).findById(PAGE_ID);

            NewPageEntity newTranslation = new NewPageEntity();
            newTranslation.setType(PageType.TRANSLATION);
            newTranslation.setParentId(PAGE_ID);
            Map<String, String> conf = new HashMap<>();
            conf.put(PageConfigurationKeys.TRANSLATION_LANG, "fr");
            newTranslation.setConfiguration(conf);
            newTranslation.setPublished(false);
            newTranslation.setVisibility(Visibility.PUBLIC);
            newTranslation.setContent("[Click me](javascript:alert(\"XSS\"))");

            when(htmlSanitizer.isSafe(anyString())).thenReturn(new HtmlSanitizer.SanitizeInfos(false, "Tag not allowed: script"));

            when(
                this.notificationTemplateService.resolveInlineTemplateWithParam(
                    anyString(),
                    anyString(),
                    eq(newTranslation.getContent()),
                    any(),
                    anyBoolean()
                )
            ).thenReturn(newTranslation.getContent());

            pageService.createPage(new ExecutionContext("DEFAULT", "DEFAULT"), newTranslation);
            verify(pageRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateBecauseUrlForbiddenException() throws TechnicalException {
        assertThrows(UrlForbiddenException.class, () -> {
            PageSourceEntity pageSource = new PageSourceEntity();
            pageSource.setType("HTTP");
            pageSource.setConfiguration(JsonNodeFactory.instance.objectNode().put("url", "http://localhost"));

            final String name = "PAGE_NAME";

            when(newPage.getSource()).thenReturn(pageSource);
            when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);

            when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
            when(importConfiguration.getImportWhitelist()).thenReturn(Collections.emptyList());
            FetcherPlugin fetcherPlugin = mock(FetcherPlugin.class);
            when(fetcherPlugin.clazz()).thenReturn(PageService_UrlSourceMockFetcher.class.getName());
            when(fetcherPlugin.configuration()).thenReturn(PageService_UrlSourceFetcherConfiguration.class);
            when(fetcherPlugin.fetcher()).thenReturn(PageService_UrlSourceMockFetcher.class);
            when(fetcherPluginManager.get("HTTP")).thenReturn(fetcherPlugin);
            when(fetcherConfigurationFactory.create(eq(PageService_UrlSourceFetcherConfiguration.class), anyString())).thenReturn(
                new PageService_UrlSourceFetcherConfiguration("http://localhost")
            );
            when(applicationContext.getAutowireCapableBeanFactory()).thenReturn(mock(AutowireCapableBeanFactory.class));

            pageService.createPage(GraviteeContext.getExecutionContext(), API_ID, newPage);

            verify(pageRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateBecausePageContentUnsafeException() throws TechnicalException {
        assertThrows(PageContentUnsafeException.class, () -> {
            setField(pageService, "markdownSanitize", true);

            final String name = "MARKDOWN";
            final String contrib = "contrib";
            final String content = "<script />";

            when(newPage.getName()).thenReturn(name);
            when(newPage.getOrder()).thenReturn(1);
            when(newPage.getContent()).thenReturn(content);
            when(newPage.getLastContributor()).thenReturn(contrib);
            when(newPage.getType()).thenReturn(PageType.MARKDOWN);
            when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);
            when(
                this.notificationTemplateService.resolveInlineTemplateWithParam(anyString(), anyString(), eq(content), any(), anyBoolean())
            ).thenReturn(content);
            when(htmlSanitizer.isSafe(anyString())).thenReturn(new HtmlSanitizer.SanitizeInfos(false, "Tag not allowed: script"));

            this.pageService.createPage(GraviteeContext.getExecutionContext(), API_ID, newPage);

            verify(pageRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateBecausePageContentTemplatingException() throws TechnicalException, TemplateException {
        setField(pageService, "markdownSanitize", true);

        final String name = "MARKDOWN";
        final String contrib = "contrib";
        final String content = "${api.metadata['my_metadata']}";

        when(newPage.getName()).thenReturn(name);
        when(newPage.getOrder()).thenReturn(1);
        when(newPage.getContent()).thenReturn(content);
        when(newPage.getLastContributor()).thenReturn(contrib);
        when(newPage.getType()).thenReturn(PageType.MARKDOWN);
        when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);
        when(page1.getId()).thenReturn(PAGE_ID);
        when(page1.getName()).thenReturn(name);
        when(page1.getReferenceId()).thenReturn(API_ID);
        when(page1.getReferenceType()).thenReturn(PageReferenceType.API);
        when(page1.getType()).thenReturn("MARKDOWN");
        when(page1.getVisibility()).thenReturn("PUBLIC");
        when(page1.getLastContributor()).thenReturn(contrib);
        when(page1.getOrder()).thenReturn(1);
        when(page1.getContent()).thenReturn(content);
        when(page1.toBuilder()).thenReturn(new Page().toBuilder());

        when(pageRepository.create(any())).thenReturn(page1);

        when(
            this.notificationTemplateService.resolveInlineTemplateWithParam(anyString(), anyString(), eq(content), any(), anyBoolean())
        ).thenThrow(new TemplateProcessingException(new TemplateException(null)));
        when(htmlSanitizer.isSafe(anyString())).thenReturn(new HtmlSanitizer.SanitizeInfos(true, null));
        this.pageService.createPage(GraviteeContext.getExecutionContext(), API_ID, newPage);

        verify(pageRepository).create(any());
    }

    @Test
    public void shouldFailToCreatePageWithInvalidFetchCron() {
        assertThrows(TechnicalManagementException.class, () -> {
            PageSourceEntity source = new PageSourceEntity();
            source.setType("github-fetcher");
            source.setConfiguration(JsonNodeFactory.instance.objectNode().put("autoFetch", true).put("fetchCron", "15 8,13 * * MON-FRI")); // Invalid cron
            when(newPage.getSource()).thenReturn(source);
            when(newPage.getVisibility()).thenReturn(Visibility.PUBLIC);
            pageService.createPage(GraviteeContext.getExecutionContext(), API_ID, newPage);
        });
    }

    @Test
    public void shouldApplySelectedDefaultViewerToNewSwaggerPage() throws TechnicalException {
        when(configService.getPortalSettings(any())).thenReturn(portalSettings);
        when(portalSettings.getOpenAPIDocViewer()).thenReturn(openAPIDocViewer);
        when(openAPIDocViewer.getOpenAPIDocType()).thenReturn(openAPIDocType);
        when(openAPIDocType.getDefaultType()).thenReturn("redoc");

        NewPageEntity newPage = new NewPageEntity();
        newPage.setType(PageType.SWAGGER);
        newPage.setConfiguration(new HashMap<>());

        Page repoPage = new Page();
        repoPage.setId("ID");
        repoPage.setType(PageType.SWAGGER.name());
        repoPage.setReferenceType(PageReferenceType.API);
        repoPage.setReferenceId(API_ID);
        repoPage.setVisibility(Visibility.PUBLIC.name());
        repoPage.setContent("test");
        repoPage.setName("Swagger Page");
        repoPage.setOrder(1);
        when(pageRepository.create(any())).thenReturn(repoPage);
        pageService.createPage(executionContext, API_ID, newPage);

        verify(pageRepository).create(argThat(page -> "redoc".equals(page.getConfiguration().get(PageConfigurationKeys.SWAGGER_VIEWER))));
    }
}
