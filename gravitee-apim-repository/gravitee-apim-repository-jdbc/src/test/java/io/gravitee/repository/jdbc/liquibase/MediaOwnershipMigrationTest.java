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
package io.gravitee.repository.jdbc.liquibase;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.repository.management.AbstractManagementRepositoryTest;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.List;
import javax.sql.DataSource;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

public class MediaOwnershipMigrationTest extends AbstractManagementRepositoryTest {

    private static final String CHANGELOG = "liquibase/changelogs/v4_10_54/00_backfill_media_org_env.yml";

    @Inject
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private String prefix = "mown_";

    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    private final Logger reportLogger = (Logger) LoggerFactory.getLogger(UnresolvedMediaReport.class);

    @Override
    protected String getTestCasesPath() {
        return null;
    }

    @Before
    public void createTablesAndCaptureLogs() {
        jdbc = new JdbcTemplate(dataSource);
        createTables();
        logAppender.list.clear();
        logAppender.start();
        reportLogger.addAppender(logAppender);
    }

    private void createTables() {
        cleanUp();
        jdbc.execute(
            "CREATE TABLE " +
                prefix +
                "media (id VARCHAR(64) NOT NULL PRIMARY KEY, api VARCHAR(64), environment VARCHAR(64), organization VARCHAR(64), hash VARCHAR(64))"
        );
        jdbc.execute("CREATE TABLE " + prefix + "apis (id VARCHAR(64) NOT NULL PRIMARY KEY, environment_id VARCHAR(64))");
        jdbc.execute("CREATE TABLE " + prefix + "environments (id VARCHAR(64) NOT NULL PRIMARY KEY, organization_id VARCHAR(64))");
        jdbc.update("INSERT INTO " + prefix + "environments (id, organization_id) VALUES (?, ?)", "env-1", "org-1");
        jdbc.update("INSERT INTO " + prefix + "apis (id, environment_id) VALUES (?, ?)", "api-1", "env-1");
    }

    @After
    public void detachAppender() {
        reportLogger.detachAppender(logAppender);
        logAppender.stop();
        cleanUp();
    }

    private void cleanUp() {
        for (String table : new String[] { "media", "apis", "environments", "databasechangeloglock", "databasechangelog" }) {
            jdbc.execute("DROP TABLE IF EXISTS " + prefix + table);
        }
    }

    @Test
    public void should_recover_the_tenant_of_api_media_from_its_api() throws Exception {
        givenMedia("api-media", "api-1", null, null);

        migrate();

        assertThat(ownerOf("api-media")).containsExactly("env-1", "org-1");
    }

    @Test
    public void should_recover_the_organization_of_media_from_its_environment() throws Exception {
        givenMedia("portal-media", null, "env-1", null);

        migrate();

        assertThat(ownerOf("portal-media")).containsExactly("env-1", "org-1");
    }

    @Test
    public void should_leave_media_without_ownership_evidence_unassigned() throws Exception {
        givenMedia("orphan-portal-media", null, null, null);
        givenMedia("deleted-api-media", "deleted-api", null, null);
        givenMedia("unknown-environment-media", null, "deleted-env", null);

        migrate();

        assertThat(ownerOf("orphan-portal-media")).containsExactly(null, null);
        assertThat(ownerOf("deleted-api-media")).containsExactly(null, null);
        assertThat(ownerOf("unknown-environment-media")).containsExactly("deleted-env", null);
    }

    @Test
    public void should_not_recover_an_environment_that_contradicts_the_stored_organization() throws Exception {
        givenMedia("contradictory-media", "api-1", null, "org-other");

        migrate();

        assertThat(ownerOf("contradictory-media")).containsExactly(null, "org-other");
    }

    @Test
    public void should_not_recover_an_organization_from_an_environment_that_contradicts_the_api() throws Exception {
        jdbc.update("INSERT INTO " + prefix + "environments (id, organization_id) VALUES (?, ?)", "env-2", "org-2");
        givenMedia("contradictory-media", "api-1", "env-2", null);

        migrate();

        assertThat(ownerOf("contradictory-media")).containsExactly("env-2", null);
    }

    @Test
    public void should_report_each_unresolved_media_with_its_reason() throws Exception {
        jdbc.update("INSERT INTO " + prefix + "environments (id, organization_id) VALUES (?, ?)", "env-2", "org-2");
        givenMedia("orphan-portal-media", null, null, null);
        givenMedia("deleted-api-media", "deleted-api", null, null);
        givenMedia("unknown-environment-media", null, "deleted-env", null);
        givenMedia("contradicted-organization-media", "api-1", null, "org-other");
        givenMedia("contradicted-environment-media", "api-1", "env-2", null);
        givenMedia("api-media", "api-1", null, null);
        givenMedia("scoped-media", null, "env-1", "org-1");

        migrate();

        assertThat(warnings()).containsExactlyInAnyOrder(
            UnresolvedMediaReport.GUIDANCE,
            "1 media without a tenant owner (neither an environment nor an owning API): [orphan-portal-media]",
            "1 media without a tenant owner (owning API no longer exists): [deleted-api-media]",
            "1 media without a tenant owner (environment no longer exists): [unknown-environment-media]",
            "2 media without a tenant owner (stored owner contradicts their API or environment): [contradicted-environment-media, contradicted-organization-media]"
        );
    }

    @Test
    public void should_report_a_stored_environment_that_contradicts_the_api_even_when_it_no_longer_exists() throws Exception {
        givenMedia("unknown-environment-of-another-api-media", "api-1", "deleted-env", null);

        migrate();

        assertThat(warnings()).contains(
            "1 media without a tenant owner (stored owner contradicts their API or environment): [unknown-environment-of-another-api-media]"
        );
    }

    @Test
    public void should_report_the_media_of_an_api_without_environment_as_having_no_known_api() throws Exception {
        jdbc.update("INSERT INTO " + prefix + "apis (id, environment_id) VALUES (?, ?)", "api-without-environment", null);
        givenMedia("api-without-environment-media", "api-without-environment", null, null);

        migrate();

        assertThat(warnings()).contains("1 media without a tenant owner (owning API no longer exists): [api-without-environment-media]");
    }

    @Test
    public void should_backfill_and_report_without_table_prefix() throws Exception {
        cleanUp();
        prefix = "";
        createTables();
        givenMedia("api-media", "api-1", null, null);
        givenMedia("orphan-portal-media", null, null, null);

        migrate();

        assertThat(ownerOf("api-media")).containsExactly("env-1", "org-1");
        assertThat(warnings()).contains("1 media without a tenant owner (neither an environment nor an owning API): [orphan-portal-media]");
    }

    @Test
    public void should_report_nothing_when_every_media_is_resolved() throws Exception {
        givenMedia("api-media", "api-1", null, null);

        migrate();

        assertThat(warnings()).isEmpty();
    }

    @Test
    public void should_keep_existing_ownership_and_be_repeatable() throws Exception {
        givenMedia("scoped-media", "api-1", "env-x", "org-x");
        givenMedia("api-media", "api-1", null, null);

        migrate();
        jdbc.execute("DROP TABLE " + prefix + "databasechangelog");
        migrate();

        assertThat(ownerOf("scoped-media")).containsExactly("env-x", "org-x");
        assertThat(ownerOf("api-media")).containsExactly("env-1", "org-1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + prefix + "media", Integer.class)).isEqualTo(2);
    }

    private void givenMedia(String id, String api, String environment, String organization) {
        jdbc.update(
            "INSERT INTO " + prefix + "media (id, api, environment, organization, hash) VALUES (?, ?, ?, ?, ?)",
            id,
            api,
            environment,
            organization,
            "hash-" + id
        );
    }

    private List<String> warnings() {
        return logAppender.list
            .stream()
            .filter(event -> event.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    private List<String> ownerOf(String id) {
        return jdbc.queryForObject(
            "SELECT environment, organization FROM " + prefix + "media WHERE id = ?",
            (rs, rowNum) -> Arrays.asList(rs.getString(1), rs.getString(2)),
            id
        );
    }

    private void migrate() throws Exception {
        var previousPrefix = System.getProperty("gravitee_prefix");
        System.setProperty("gravitee_prefix", prefix);
        try (var connection = dataSource.getConnection()) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDatabaseChangeLogTableName(prefix + "databasechangelog");
            database.setDatabaseChangeLogLockTableName(prefix + "databasechangeloglock");
            try (var liquibase = new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database)) {
                liquibase.setChangeLogParameter("gravitee_prefix", prefix);
                liquibase.update(new Contexts());
            }
        } finally {
            if (previousPrefix == null) {
                System.clearProperty("gravitee_prefix");
            } else {
                System.setProperty("gravitee_prefix", previousPrefix);
            }
        }
    }
}
