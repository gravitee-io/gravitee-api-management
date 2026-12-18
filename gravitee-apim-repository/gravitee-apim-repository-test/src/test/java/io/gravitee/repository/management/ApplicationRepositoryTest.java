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
package io.gravitee.repository.management;

import static io.gravitee.repository.management.model.Application.METADATA_AGENT_ENTITY_ID;
import static io.gravitee.repository.management.model.Application.METADATA_AGENT_IDENTITY_ID;
import static io.gravitee.repository.management.model.Application.METADATA_CLIENT_ID;
import static io.gravitee.repository.utils.DateUtils.compareDate;
import static io.gravitee.repository.utils.DateUtils.parse;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.*;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.ApplicationCriteria;
import io.gravitee.repository.management.api.search.Order;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.Sortable;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.api.search.builder.SortableBuilder;
import io.gravitee.repository.management.model.ApiKeyMode;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApplicationRepositoryTest extends AbstractManagementRepositoryTest {

    public static final String APP_WITH_LONG_NAME =
        "12345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012";

    private static final String AGENTS_ENV = "AGENTS";

    @Override
    protected String getTestCasesPath() {
        return "/data/application-tests/";
    }

    @Test
    public void findAllTest() throws Exception {
        Set<Application> applications = applicationRepository.findAll();

        assertNotNull(applications);
        assertEquals(15, applications.size(), "Fail to resolve application in findAll");
    }

    @Test
    public void findAllByEnvironmentTest() throws Exception {
        Set<Application> applications = applicationRepository.findAllByEnvironment("DEFAULT");

        assertNotNull(applications);
        assertEquals(7, applications.size(), "Fail to resolve application in findAllByEnvironment");
    }

    @Test
    public void findAllArchivedTest() throws Exception {
        Set<Application> applications = applicationRepository.findAll(ApplicationStatus.ARCHIVED);

        assertNotNull(applications);
        assertEquals(3, applications.size(), "Fail to resolve application in findAll with application status");
        assertThat(applications)
            .extracting(Application::getId)
            .containsExactlyInAnyOrder("grouped-app2", "app-with-client-id-archived", "app-with-certificate-archived");
    }

    @Test
    public void createTest() throws Exception {
        String name = "created-app";

        Application application = new Application();

        application.setId(name);
        application.setEnvironmentId("DEFAULT");
        application.setName(name);
        application.setDescription("Application description");
        application.setDomain("Application domain");
        Map<String, String> metadata = new HashMap<>();
        metadata.put("type", "app-type");
        application.setMetadata(metadata);
        application.setType(ApplicationType.SIMPLE);
        application.setStatus(ApplicationStatus.ACTIVE);
        application.setCreatedAt(parse("11/02/2016"));
        application.setUpdatedAt(parse("12/02/2016"));
        application.setDisableMembershipNotifications(true);

        applicationRepository.create(application);

        Optional<Application> optional = applicationRepository.findById(name);

        assertNotNull(optional);
        assertTrue(optional.isPresent(), "Application saved not found");

        Application appSaved = optional.get();

        assertEquals(application.getEnvironmentId(), appSaved.getEnvironmentId(), "Invalid environment id.");
        assertEquals(application.getName(), appSaved.getName(), "Invalid application name.");
        assertEquals(application.getDescription(), appSaved.getDescription(), "Invalid application description.");
        assertEquals(application.getDomain(), appSaved.getDomain(), "Invalid application domain.");
        assertEquals(application.getStatus(), appSaved.getStatus(), "Invalid application status.");
        assertTrue(compareDate(application.getCreatedAt(), appSaved.getCreatedAt()), "Invalid application createdAt.");
        assertTrue(compareDate(application.getUpdatedAt(), appSaved.getUpdatedAt()), "Invalid application updateAt.");
        assertEquals(application.getMetadata().get("type"), appSaved.getMetadata().get("type"), "Invalid application metadata.");
        assertTrue(appSaved.isDisableMembershipNotifications(), "Invalid application disable membership notifications");
    }

    @Test
    public void updateTest() throws Exception {
        String applicationName = "updated-app";

        Application application = new Application();
        application.setId(applicationName);
        application.setEnvironmentId("new_DEFAULT");
        application.setName(applicationName);
        application.setDescription("Updated description");
        application.setDomain("Updated domain");
        Map<String, String> metadata = new HashMap<>();
        metadata.put("type", "update-type");
        metadata.put("client_certificate", null);
        application.setMetadata(metadata);
        application.setPicture("New picture");
        application.setBackground("New background");
        application.setStatus(ApplicationStatus.ARCHIVED);
        application.setType(ApplicationType.SIMPLE);
        application.setCreatedAt(parse("11/02/2016"));
        application.setUpdatedAt(parse("22/02/2016"));
        application.setDisableMembershipNotifications(true);

        applicationRepository.update(application);

        Optional<Application> optional = applicationRepository.findById(applicationName);
        assertTrue(optional.isPresent(), "Application updated not found");

        Application appUpdated = optional.get();

        assertEquals(application.getEnvironmentId(), appUpdated.getEnvironmentId(), "Invalid updated environment id.");
        assertEquals(application.getName(), appUpdated.getName(), "Invalid updated application name.");
        assertEquals(application.getDescription(), appUpdated.getDescription(), "Invalid updated application description.");
        assertEquals(application.getDomain(), appUpdated.getDomain(), "Invalid updated application domain.");
        assertEquals(application.getStatus(), appUpdated.getStatus(), "Invalid updated application status.");
        assertTrue(compareDate(application.getCreatedAt(), appUpdated.getCreatedAt()), "Invalid updated application createdAt.");
        assertTrue(compareDate(application.getUpdatedAt(), appUpdated.getUpdatedAt()), "Invalid updated application updateAt.");
        assertEquals(application.getMetadata().get("type"), appUpdated.getMetadata().get("type"), "Invalid application metadata.");
        assertTrue(appUpdated.isDisableMembershipNotifications(), "Invalid application disable membership notifications");
        assertEquals(application.getPicture(), appUpdated.getPicture(), "Invalid updated application picture.");
        assertEquals(application.getBackground(), appUpdated.getBackground(), "Invalid updated application background.");
    }

    @Test
    public void deleteTest() throws Exception {
        String applicationName = "deleted-app";

        int nbApplicationBefore = applicationRepository.findAll().size();
        applicationRepository.delete(applicationName);

        Optional<Application> optional = applicationRepository.findById(applicationName);
        int nbApplicationAfter = applicationRepository.findAll().size();

        assertFalse(optional.isPresent(), "Deleted application always present");
        assertEquals(nbApplicationBefore - 1, nbApplicationAfter, "Invalid number of applications after deletion");
    }

    @Test
    public void should_create_again_an_application_that_was_deleted() throws Exception {
        Application application = new Application();
        application.setId("deleted-then-created-app");
        application.setEnvironmentId("DEFAULT");
        application.setName("deleted-then-created-app");
        application.setType(ApplicationType.SIMPLE);
        application.setStatus(ApplicationStatus.ACTIVE);
        application.setCreatedAt(parse("11/02/2016"));
        application.setUpdatedAt(parse("12/02/2016"));
        application.setGroups(Set.of("old-group", "kept-group"));
        application.setMetadata(Map.of(METADATA_CLIENT_ID, "old-client-id", "type", "old-type"));
        applicationRepository.create(application);

        applicationRepository.delete(application.getId());
        application.setGroups(Set.of("kept-group"));
        application.setMetadata(Map.of(METADATA_CLIENT_ID, "new-client-id"));
        applicationRepository.create(application);

        Application created = applicationRepository.findById(application.getId()).orElseThrow();
        assertThat(created.getGroups()).containsExactly("kept-group");
        assertThat(created.getMetadata()).containsExactly(Map.entry(METADATA_CLIENT_ID, "new-client-id"));
    }

    @Test
    public void findByIdTest() throws Exception {
        Optional<Application> optional = applicationRepository.findById("application-sample");
        assertTrue(optional.isPresent(), "Find application by name return no result ");
        assertEquals(1, optional.get().getMetadata().size());
    }

    @Test
    public void findByIdsTest() throws Exception {
        Set<Application> apps = applicationRepository.findByIds(Arrays.asList("searched-app1", "searched-app2"));
        assertNotNull(apps);
        assertEquals(2, apps.size());
        assertEquals(Arrays.asList("searched-app1", "searched-app2"), apps.stream().map(Application::getId).toList());
    }

    @Test
    public void findByIdsTestOrderByNameDesc() throws Exception {
        Set<Application> apps = applicationRepository.findByIds(
            Arrays.asList("searched-app1", "searched-app2"),
            new SortableBuilder().field("name").setAsc(false).build()
        );
        assertNotNull(apps);
        assertEquals(2, apps.size());
        assertEquals(Arrays.asList("searched-app2", "searched-app1"), apps.stream().map(Application::getId).toList());
    }

    @Test
    public void shouldFindApplicationWithGroup() throws Exception {
        Optional<Application> application = applicationRepository.findById("grouped-app1");
        assertTrue(application.isPresent());
        assertNotNull(application.get().getGroups());
        assertEquals(Collections.singleton("application-group"), application.get().getGroups());
    }

    @Test
    public void shouldFindApplicationByExactName() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("searched-app1");
        assertNotNull(apps);
        assertEquals(1, apps.size());
        assertEquals("searched-app1", apps.iterator().next().getId());
    }

    @Test
    public void shouldNotFindApplicationByName() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("unknowd-app");
        assertNotNull(apps);
        assertEquals(0, apps.size());
    }

    @Test
    public void shouldFindApplicationByPartialName() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("arched");
        assertNotNull(apps);
        assertEquals(2, apps.size());
    }

    @Test
    public void shouldFindApplicationByPartialNameIgnoreCase() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("aRcHEd");
        assertNotNull(apps);
        assertEquals(2, apps.size());
    }

    @Test
    public void shouldFindApplicationByPartialNameAndActiveStatus() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("aRcHEd", ApplicationStatus.ARCHIVED);
        assertNotNull(apps);
        assertEquals(0, apps.size());
    }

    @Test
    public void shouldNotFindApplicationByPartialNameAndArchivedStatus() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("aRcHEd", ApplicationStatus.ACTIVE);
        assertNotNull(apps);
        assertEquals(2, apps.size());
    }

    @Test
    public void findByName_shouldReadApiKeyMode() throws Exception {
        Set<Application> apps = applicationRepository.findByNameAndStatuses("searched-app1");
        assertEquals(1, apps.size());
        assertEquals(ApiKeyMode.SHARED, apps.iterator().next().getApiKeyMode());
    }

    @Test
    public void shouldFindByGroups() throws Exception {
        Set<Application> apps = applicationRepository.findByGroups(Collections.singletonList("application-group"));

        assertNotNull(apps);
        assertEquals(2, apps.size());
    }

    @Test
    public void shouldFindByGroupsAndStatus() throws Exception {
        Set<Application> apps = applicationRepository.findByGroups(
            Collections.singletonList("application-group"),
            ApplicationStatus.ARCHIVED
        );

        assertNotNull(apps);
        assertEquals(1, apps.size());
        assertEquals("grouped-app2", apps.iterator().next().getId());
    }

    @Test
    public void shouldFindByEmptyGroups() throws Exception {
        Set<Application> apps = applicationRepository.findByGroups(emptyList());

        assertNotNull(apps);
        assertTrue(apps.isEmpty());
    }

    @Test
    public void shouldFindByIds() throws Exception {
        Set<Application> apps = applicationRepository.findByIds(Arrays.asList("application-sample", "updated-app", "unknown"));

        assertNotNull(apps);
        assertFalse(apps.isEmpty());
        assertEquals(2, apps.size());
        assertTrue(apps.stream().map(Application::getId).toList().containsAll(Arrays.asList("application-sample", "updated-app")));
    }

    @Test
    public void shouldNotUpdateUnknownApplication() throws Exception {
        assertThrows(IllegalStateException.class, () -> {
            Application unknownApplication = new Application();
            unknownApplication.setId("unknown");
            applicationRepository.update(unknownApplication);
            fail("An unknown application should not be updated");
        });
    }

    @Test
    public void shouldNotUpdateNull() throws Exception {
        assertThrows(IllegalStateException.class, () -> {
            applicationRepository.update(null);
            fail("A null application should not be updated");
        });
    }

    @Test
    public void shouldSearchByName() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(ApplicationCriteria.builder().name("dElETed-a").build(), null);
        final List<Application> apps = appsPage.getContent();

        assertEquals(1, apps.size());
        assertTrue(apps.stream().map(Application::getId).toList().contains("deleted-app"));
    }

    @Test
    public void shouldSearchByQuery_matchesName() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().query("Application test query").build(),
            null
        );
        final List<Application> apps = appsPage.getContent();

        assertEquals(2, apps.size());
        assertTrue(
            apps
                .stream()
                .map(Application::getId)
                .toList()
                .containsAll(List.of("dbc12b15-e975-4fa1-812b-15e975bfa13c", "74e34cc3-000f-492e-a34c-c3000f192e32"))
        );
    }

    @Test
    public void shouldSearchByQueryAndNameAndRestrictedIds() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder()
                .query("app")
                .name("Application test")
                .restrictedToIds(Set.of("app-with-long-name", "dbc12b15-e975-4fa1-812b-15e975bfa13c"))
                .build(),
            null
        );
        final List<Application> apps = appsPage.getContent();

        assertEquals(1, apps.size());
        assertTrue(apps.stream().map(Application::getId).toList().contains("dbc12b15-e975-4fa1-812b-15e975bfa13c"));
    }

    @Test
    public void should_find_no_application_when_search_is_restricted_to_no_id() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().environmentIds(Set.of("DEV", "TEST", "PROD")).restrictedToIds(Set.of()).build(),
            null
        );

        assertThat(appsPage.getContent()).isEmpty();
        assertThat(appsPage.getTotalElements()).isZero();
    }

    @Test
    public void should_find_no_application_id_when_search_is_restricted_to_no_id() throws Exception {
        final Set<String> appIds = applicationRepository.searchIds(
            ApplicationCriteria.builder().environmentIds(Set.of("DEV", "TEST", "PROD")).restrictedToIds(Set.of()).build(),
            null
        );

        assertThat(appIds).isEmpty();
    }

    @Test
    public void shouldSearchByEnvironmentIds() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().environmentIds(Set.of("DEV", "TEST", "PROD")).build(),
            null
        );

        final List<Application> apps = appsPage.getContent();

        assertThat(apps)
            .map(Application::getName)
            .containsExactlyInAnyOrder(
                APP_WITH_LONG_NAME,
                "Application test query 1",
                "Application test query 2",
                "app-with-client-id",
                "app-with-client-id-archived",
                "app-with-long-client-id",
                "searched-app1",
                "searched-app2"
            );
    }

    @Test
    public void shouldSearchByEnvironmentIdsWithSort() throws Exception {
        Sortable sortable = new SortableBuilder().field("updated_at").order(Order.ASC).build();
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().environmentIds(Set.of("DEV", "TEST", "PROD")).build(),
            null,
            sortable
        );

        final List<Application> apps = appsPage.getContent();

        assertNotNull(apps);
        assertFalse(apps.isEmpty());
        assertEquals(8, apps.size());
        List<String> names = apps.stream().map(Application::getName).toList();

        assertEquals(
            List.of(
                "searched-app1",
                "searched-app2",
                "app-with-client-id",
                "app-with-client-id-archived",
                "app-with-long-client-id",
                APP_WITH_LONG_NAME,
                "Application test query 1",
                "Application test query 2"
            ),
            names
        );
    }

    @Test
    public void shouldSearchWithPagination() throws Exception {
        Pageable pageable = new PageableBuilder().pageSize(1).pageNumber(2).build();
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().environmentIds(Set.of("DEV", "TEST", "PROD")).build(),
            pageable
        );

        final List<Application> apps = appsPage.getContent();

        assertNotNull(apps);
        assertFalse(apps.isEmpty());
        assertEquals(1, apps.size());
        assertEquals(2, appsPage.getPageNumber());
        assertEquals(1, appsPage.getPageElements());
        assertEquals(8, appsPage.getTotalElements());
    }

    @Test
    public void shouldReturnEachApplicationOnceWhenPagingThroughSameNames() throws Exception {
        List<String> ids = List.of("same-name-e", "same-name-b", "same-name-d", "same-name-a", "same-name-c");
        for (String id : ids) {
            Application application = new Application();
            application.setId(id);
            application.setEnvironmentId("SAME-NAME-ENV");
            application.setName("Same name");
            application.setType(ApplicationType.SIMPLE);
            application.setStatus(ApplicationStatus.ACTIVE);
            application.setCreatedAt(parse("11/02/2016"));
            application.setUpdatedAt(parse("11/02/2016"));
            applicationRepository.create(application);
        }

        ApplicationCriteria criteria = ApplicationCriteria.builder().environmentIds(Set.of("SAME-NAME-ENV")).build();
        List<String> pagedIds = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            Pageable pageable = new PageableBuilder().pageSize(2).pageNumber(page).build();
            applicationRepository
                .search(criteria, pageable)
                .getContent()
                .forEach(app -> pagedIds.add(app.getId()));
        }

        assertThat(pagedIds).containsExactly("same-name-a", "same-name-b", "same-name-c", "same-name-d", "same-name-e");
    }

    @Test
    public void shouldSearchByGroups() throws Exception {
        final Page<Application> appsPage = applicationRepository.search(
            ApplicationCriteria.builder().groups(Set.of("application-group")).build(),
            null
        );

        final List<Application> apps = appsPage.getContent();

        assertNotNull(apps);
        assertFalse(apps.isEmpty());
        assertEquals(2, apps.size());
        assertEquals("grouped-app1", apps.get(0).getName());
        assertEquals("grouped-app2", apps.get(1).getName());
    }

    @Test
    public void should_delete_by_environment_id() throws TechnicalException {
        final var beforeDeletion = applicationRepository
            .findAll()
            .stream()
            .filter(app -> "DEFAULT".equals(app.getEnvironmentId()))
            .map(Application::getId)
            .toList();

        final var deleted = applicationRepository.deleteByEnvironmentId("DEFAULT");
        final var nbAfterDeletion = applicationRepository
            .findAll()
            .stream()
            .filter(app -> "DEFAULT".equals(app.getEnvironmentId()))
            .count();

        assertEquals(beforeDeletion.size(), deleted.size());
        assertTrue(beforeDeletion.containsAll(deleted));
        assertEquals(0, nbAfterDeletion);
    }

    @Test
    public void should_return_true_on_existing_client_id_in_env() {
        assertTrue(applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id", "PROD"));
    }

    @Test
    public void should_return_false_on_existing_client_id_with_archived_app_in_env() {
        assertFalse(applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id-old", "PROD"));
    }

    @Test
    public void should_return_false_on_existing_client_id_in_different_env() {
        assertFalse(applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id", "DEFAULT"));
    }

    @Test
    public void should_find_the_application_carrying_a_metadata_entry_in_env() {
        assertThat(applicationRepository.findIdByMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id", "PROD")).isPresent();
    }

    @Test
    public void should_find_no_application_for_a_metadata_entry_of_another_env_or_an_archived_one() {
        assertThat(applicationRepository.findIdByMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id", "DEFAULT")).isEmpty();
        assertThat(applicationRepository.findIdByMetadataEntryForEnv(METADATA_CLIENT_ID, "my-client-id-old", "PROD")).isEmpty();
    }

    @Test
    public void should_find_the_active_applications_carrying_any_of_the_metadata_values_in_env() throws TechnicalException {
        Set<Application> found = applicationRepository.findByMetadataEntriesForEnv(
            METADATA_CLIENT_ID,
            List.of("my-client-id", "unknown-client-id"),
            "PROD"
        );

        assertThat(found).extracting(Application::getId).containsExactly("app-with-client-id");
        assertThat(found.iterator().next().getMetadata()).containsEntry(METADATA_CLIENT_ID, "my-client-id");
    }

    @Test
    public void should_find_every_application_carrying_the_same_metadata_value() throws TechnicalException {
        Set<Application> found = applicationRepository.findByMetadataEntriesForEnv("type", List.of("Web"), "DEV");

        assertThat(found)
            .extracting(Application::getId)
            .containsExactlyInAnyOrder(
                "searched-app1",
                "app-with-long-client-id",
                "app-with-long-name",
                "dbc12b15-e975-4fa1-812b-15e975bfa13c",
                "74e34cc3-000f-492e-a34c-c3000f192e32"
            );
    }

    @Test
    public void should_find_no_application_for_metadata_values_of_another_env_or_an_archived_one() throws TechnicalException {
        assertThat(applicationRepository.findByMetadataEntriesForEnv(METADATA_CLIENT_ID, List.of("my-client-id"), "DEFAULT")).isEmpty();
        assertThat(applicationRepository.findByMetadataEntriesForEnv(METADATA_CLIENT_ID, List.of("my-client-id-old"), "PROD")).isEmpty();
    }

    @Test
    public void should_find_no_application_for_no_metadata_values() throws TechnicalException {
        assertThat(applicationRepository.findByMetadataEntriesForEnv(METADATA_CLIENT_ID, List.of(), "PROD")).isEmpty();
    }

    @Test
    public void should_find_each_application_by_its_own_metadata_value_with_its_other_metadata() throws TechnicalException {
        applicationRepository.create(agentApplication("agent-app-a", "agent.a", "identity-a"));
        applicationRepository.create(agentApplication("agent-app-b", "agent.b", "identity-b"));

        Set<Application> found = applicationRepository.findByMetadataEntriesForEnv(
            METADATA_AGENT_ENTITY_ID,
            List.of("agent.a", "agent.b", "agent.unknown"),
            AGENTS_ENV
        );

        assertThat(found)
            .extracting(Application::getId, application -> application.getMetadata().get(METADATA_AGENT_IDENTITY_ID))
            .containsExactlyInAnyOrder(tuple("agent-app-a", "identity-a"), tuple("agent-app-b", "identity-b"));
    }

    @Test
    public void should_find_applications_by_metadata_values_without_their_picture_and_background() throws TechnicalException {
        Application application = agentApplication("agent-app-with-picture", "agent.pictured", "identity-pictured");
        application.setPicture("data:image/png;base64,picture");
        application.setBackground("data:image/png;base64,background");
        applicationRepository.create(application);

        Set<Application> found = applicationRepository.findByMetadataEntriesForEnv(
            METADATA_AGENT_ENTITY_ID,
            List.of("agent.pictured"),
            AGENTS_ENV
        );

        assertThat(found)
            .singleElement()
            .satisfies(app -> {
                assertThat(app.getPicture()).isNull();
                assertThat(app.getBackground()).isNull();
            });
    }

    @Test
    public void should_ignore_null_metadata_values() throws TechnicalException {
        Set<Application> found = applicationRepository.findByMetadataEntriesForEnv(
            "client_certificate",
            Arrays.asList(null, "ABCDE"),
            "DEFAULT"
        );

        assertThat(found).extracting(Application::getId).containsExactly("app-with-certificate");
    }

    @Test
    public void should_find_the_oldest_application_when_several_carry_the_same_metadata_entry() throws TechnicalException {
        // Nothing in the schema keeps one agent to one application, so the lookup has to answer the same one every
        // time rather than whichever row the store hands back first.
        Application newer = agentApplication("agent-app-newer", "agent.twice", "identity-newer");
        newer.setCreatedAt(new Date(2_000_000_000L));
        Application older = agentApplication("agent-app-older", "agent.twice", "identity-older");
        older.setCreatedAt(new Date(1_000_000_000L));
        applicationRepository.create(newer);
        applicationRepository.create(older);

        assertThat(applicationRepository.findIdByMetadataEntryForEnv(METADATA_AGENT_ENTITY_ID, "agent.twice", AGENTS_ENV)).contains(
            "agent-app-older"
        );
    }

    private static Application agentApplication(String id, String agentEntityId, String agentIdentityId) {
        Application application = new Application();
        application.setId(id);
        application.setEnvironmentId(AGENTS_ENV);
        application.setName(id);
        application.setType(ApplicationType.SIMPLE);
        application.setStatus(ApplicationStatus.ACTIVE);
        application.setCreatedAt(new Date());
        application.setUpdatedAt(new Date());
        application.setMetadata(Map.of(METADATA_AGENT_ENTITY_ID, agentEntityId, METADATA_AGENT_IDENTITY_ID, agentIdentityId));
        return application;
    }
}
