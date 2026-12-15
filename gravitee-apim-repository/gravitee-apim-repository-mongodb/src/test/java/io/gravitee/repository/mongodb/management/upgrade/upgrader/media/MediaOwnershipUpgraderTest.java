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
package io.gravitee.repository.mongodb.management.upgrade.upgrader.media;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mongodb.client.model.Updates;
import io.gravitee.repository.management.AbstractManagementRepositoryTest;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;

public class MediaOwnershipUpgraderTest extends AbstractManagementRepositoryTest {

    private static final String MEDIA_FILES = "media.files";

    @Inject
    private MongoTemplate mongoTemplate;

    @Inject
    private Environment environment;

    private MediaOwnershipUpgrader upgrader;
    private String apisCollection;
    private String environmentsCollection;

    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    private final Logger upgraderLogger = (Logger) LoggerFactory.getLogger(MediaOwnershipUpgrader.class);

    @Override
    protected String getTestCasesPath() {
        // No fixtures: the upgrader manipulates the collections directly.
        return null;
    }

    @BeforeEach
    public void initUpgrader() {
        upgrader = new MediaOwnershipUpgrader();
        upgrader.setMongoTemplate(mongoTemplate);
        upgrader.setEnvironment(environment);
        var prefix = environment.getProperty("management.mongodb.prefix", "");
        apisCollection = prefix + "apis";
        environmentsCollection = prefix + "environments";
        cleanUp();
        mongoTemplate.getCollection(environmentsCollection).insertOne(new Document("_id", "env-1").append("organizationId", "org-1"));
        mongoTemplate.getCollection(apisCollection).insertOne(new Document("_id", "api-1").append("environmentId", "env-1"));
        logAppender.list.clear();
        logAppender.start();
        upgraderLogger.addAppender(logAppender);
    }

    @AfterEach
    public void detachAppender() {
        upgraderLogger.detachAppender(logAppender);
        logAppender.stop();
        cleanUp();
    }

    private void cleanUp() {
        // deleteMany, not drop: drop() also removes the indexes created once at context bootstrap, which the
        // notablescan-guarded queries then have no plan to use.
        mongoTemplate.getCollection(MEDIA_FILES).deleteMany(new Document());
        mongoTemplate.getCollection(apisCollection).deleteMany(new Document());
        mongoTemplate.getCollection(environmentsCollection).deleteMany(new Document());
    }

    private void givenMedia(String id, Document metadata) {
        var file = new Document("_id", id).append("metadata", metadata.append("hash", "hash-" + id));
        mongoTemplate.getCollection(MEDIA_FILES).insertOne(file);
    }

    private List<String> warnings() {
        return logAppender.list
            .stream()
            .filter(event -> event.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    private Document mediaFile(String id) {
        return mongoTemplate.getCollection(MEDIA_FILES).find(new Document("_id", id)).first();
    }

    private List<String> ownerOf(String id) {
        var metadata = mongoTemplate.getCollection(MEDIA_FILES).find(new Document("_id", id)).first().get("metadata", Document.class);
        return Arrays.asList(metadata.getString("environment"), metadata.getString("organization"));
    }

    @Test
    public void should_recover_the_tenant_of_api_media_from_its_api() throws Exception {
        givenMedia("missing", new Document("api", "api-1"));
        givenMedia("null", new Document("api", "api-1").append("environment", null).append("organization", null));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("missing")).containsExactly("env-1", "org-1");
        assertThat(ownerOf("null")).containsExactly("env-1", "org-1");
    }

    @Test
    public void should_recover_the_organization_of_media_from_its_environment() throws Exception {
        givenMedia("portal-media", new Document("environment", "env-1").append("organization", null));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("portal-media")).containsExactly("env-1", "org-1");
    }

    @Test
    public void should_leave_media_without_ownership_evidence_unassigned() throws Exception {
        givenMedia("orphan-portal-media", new Document("environment", null).append("organization", null));
        givenMedia("deleted-api-media", new Document("api", "deleted-api"));
        givenMedia("unknown-environment-media", new Document("environment", "deleted-env"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("orphan-portal-media")).containsExactly(null, null);
        assertThat(ownerOf("deleted-api-media")).containsExactly(null, null);
        assertThat(ownerOf("unknown-environment-media")).containsExactly("deleted-env", null);
    }

    @Test
    public void should_not_recover_an_environment_that_contradicts_the_stored_organization() throws Exception {
        givenMedia("contradictory-media", new Document("api", "api-1").append("organization", "org-other"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("contradictory-media")).containsExactly(null, "org-other");
    }

    @Test
    public void should_keep_existing_ownership_and_be_repeatable() throws Exception {
        givenMedia("scoped-media", new Document("api", "api-1").append("environment", "env-x").append("organization", "org-x"));
        givenMedia("api-media", new Document("api", "api-1"));

        assertThat(upgrader.upgrade()).isTrue();
        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("scoped-media")).containsExactly("env-x", "org-x");
        assertThat(ownerOf("api-media")).containsExactly("env-1", "org-1");
        assertThat(mongoTemplate.getCollection(MEDIA_FILES).estimatedDocumentCount()).isEqualTo(2);
    }

    @Test
    public void should_not_recover_an_organization_from_an_environment_that_contradicts_the_api() throws Exception {
        mongoTemplate.getCollection(environmentsCollection).insertOne(new Document("_id", "env-2").append("organizationId", "org-2"));
        givenMedia("contradictory-media", new Document("api", "api-1").append("environment", "env-2"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("contradictory-media")).containsExactly("env-2", null);
    }

    @Test
    public void should_report_a_media_file_without_metadata_and_backfill_the_others() throws Exception {
        mongoTemplate.getCollection(MEDIA_FILES).insertOne(new Document("_id", "no-metadata"));
        givenMedia("api-media", new Document("api", "api-1"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(ownerOf("api-media")).containsExactly("env-1", "org-1");
        assertThat(warnings()).contains("1 media without a tenant owner (neither an environment nor an owning API): [no-metadata]");
    }

    @Test
    public void should_report_each_unresolved_media_with_its_reason() throws Exception {
        mongoTemplate.getCollection(environmentsCollection).insertOne(new Document("_id", "env-2").append("organizationId", "org-2"));
        givenMedia("orphan-portal-media", new Document("environment", null).append("organization", null));
        givenMedia("deleted-api-media", new Document("api", "deleted-api"));
        givenMedia("unknown-environment-media", new Document("environment", "deleted-env"));
        givenMedia("contradicted-organization-media", new Document("api", "api-1").append("organization", "org-other"));
        givenMedia("contradicted-environment-media", new Document("api", "api-1").append("environment", "env-2"));
        givenMedia("api-media", new Document("api", "api-1"));
        givenMedia("scoped-media", new Document("environment", "env-1").append("organization", "org-1"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(warnings()).containsExactlyInAnyOrder(
            MediaOwnershipUpgrader.GUIDANCE,
            "1 media without a tenant owner (neither an environment nor an owning API): [orphan-portal-media]",
            "1 media without a tenant owner (owning API no longer exists): [deleted-api-media]",
            "1 media without a tenant owner (environment no longer exists): [unknown-environment-media]",
            "2 media without a tenant owner (stored owner contradicts their API or environment): [contradicted-environment-media, contradicted-organization-media]"
        );
    }

    @Test
    public void should_report_a_stored_environment_that_contradicts_the_api_even_when_it_no_longer_exists() throws Exception {
        givenMedia("unknown-environment-of-another-api-media", new Document("api", "api-1").append("environment", "deleted-env"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(warnings()).contains(
            "1 media without a tenant owner (stored owner contradicts their API or environment): [unknown-environment-of-another-api-media]"
        );
    }

    @Test
    public void should_report_the_media_of_an_api_without_environment_as_having_no_known_api() throws Exception {
        mongoTemplate.getCollection(apisCollection).insertOne(new Document("_id", "api-without-environment"));
        givenMedia("api-without-environment-media", new Document("api", "api-without-environment"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(warnings()).contains("1 media without a tenant owner (owning API no longer exists): [api-without-environment-media]");
    }

    @Test
    public void should_report_nothing_when_every_media_is_resolved() throws Exception {
        givenMedia("api-media", new Document("api", "api-1"));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(warnings()).isEmpty();
    }

    @Test
    public void should_not_overwrite_an_environment_set_alone_after_the_media_was_read() {
        givenMedia("api-media", new Document("api", "api-1"));
        var resolution = upgrader.resolve(mediaFile("api-media"));
        mongoTemplate.getCollection(MEDIA_FILES).updateOne(new Document("_id", "api-media"), Updates.set("metadata.environment", "env-x"));

        mongoTemplate.getCollection(MEDIA_FILES).bulkWrite(List.of(resolution.update()));

        assertThat(ownerOf("api-media")).containsExactly("env-x", null);
    }

    @Test
    public void should_not_overwrite_an_organization_set_alone_after_the_media_was_read() {
        givenMedia("api-media", new Document("api", "api-1"));
        var resolution = upgrader.resolve(mediaFile("api-media"));
        mongoTemplate.getCollection(MEDIA_FILES).updateOne(new Document("_id", "api-media"), Updates.set("metadata.organization", "org-x"));

        mongoTemplate.getCollection(MEDIA_FILES).bulkWrite(List.of(resolution.update()));

        assertThat(ownerOf("api-media")).containsExactly(null, "org-x");
    }

    @Test
    public void should_not_overwrite_an_owner_set_after_the_media_was_read() {
        givenMedia("api-media", new Document("api", "api-1"));
        var resolution = upgrader.resolve(mediaFile("api-media"));
        mongoTemplate
            .getCollection(MEDIA_FILES)
            .updateOne(
                new Document("_id", "api-media"),
                Updates.combine(Updates.set("metadata.environment", "env-x"), Updates.set("metadata.organization", "org-x"))
            );

        mongoTemplate.getCollection(MEDIA_FILES).bulkWrite(List.of(resolution.update()));

        assertThat(ownerOf("api-media")).containsExactly("env-x", "org-x");
    }
}
