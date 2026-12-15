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

import io.gravitee.repository.management.AbstractManagementRepositoryTest;
import jakarta.inject.Inject;
import java.util.Arrays;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
    }

    @AfterEach
    public void cleanUp() {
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
}
