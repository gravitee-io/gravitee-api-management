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

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.Updates;
import com.mongodb.client.model.WriteModel;
import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.mongodb.management.upgrade.upgrader.common.MongoUpgrader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.stereotype.Component;

/**
 * Fills the missing organization and environment of legacy media, now that media lookups no longer treat missing
 * ownership as a match for every tenant.
 *
 * <p>Ownership is only recovered from evidence the platform controls: the environment of the API owning the media,
 * and the organization of the media's environment. A media whose recovered owner contradicts the ownership it already
 * stores, or which has no such evidence (a portal media without environment), is left untouched and only reported:
 * it is never assigned to a default tenant nor deleted.
 */
@Component
@CustomLog
public class MediaOwnershipUpgrader extends MongoUpgrader {

    public static final int MEDIA_OWNERSHIP_UPGRADER_ORDER = 0;

    private static final String MEDIA_FILES = "media.files";
    private static final String APIS = "apis";
    private static final String ENVIRONMENTS = "environments";

    private static final String ID = "_id";
    private static final String METADATA_API = "metadata.api";
    private static final String METADATA_ENVIRONMENT = "metadata.environment";
    private static final String METADATA_ORGANIZATION = "metadata.organization";

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public boolean upgrade() throws UpgraderException {
        return this.wrapException(() -> {
            var media = template.getCollection(MEDIA_FILES);
            var environmentOrganizations = new HashMap<String, Optional<String>>();
            var apiEnvironments = new HashMap<String, Optional<String>>();
            List<WriteModel<Document>> updates = new ArrayList<>();
            List<Object> unresolved = new ArrayList<>();

            media
                .find(Filters.or(Filters.eq(METADATA_ENVIRONMENT, null), Filters.eq(METADATA_ORGANIZATION, null)))
                .projection(Projections.include(METADATA_API, METADATA_ENVIRONMENT, METADATA_ORGANIZATION))
                .forEach(file -> {
                    var metadata = file.get("metadata", Document.class);
                    var api = metadata.getString("api");
                    var storedEnvironment = metadata.getString("environment");
                    var storedOrganization = metadata.getString("organization");

                    var environment = storedEnvironment != null
                        ? storedEnvironment
                        : api == null
                            ? null
                            : apiEnvironments.computeIfAbsent(api, this::environmentOfApi).orElse(null);
                    var organization = environment == null
                        ? null
                        : environmentOrganizations.computeIfAbsent(environment, this::organizationOfEnvironment).orElse(null);

                    boolean contradicted = storedOrganization != null && !storedOrganization.equals(organization);
                    if (environment == null || organization == null || contradicted) {
                        unresolved.add(file.get(ID));
                        return;
                    }

                    var update = ownershipUpdate(storedEnvironment, environment, storedOrganization, organization);
                    if (update != null) {
                        // Re-check the missing fields on the write: an ownership set by another node meanwhile is not overwritten.
                        var stillMissing = Filters.and(
                            Filters.eq(ID, file.get(ID)),
                            missingOwnership(storedEnvironment, storedOrganization)
                        );
                        updates.add(new UpdateOneModel<>(stillMissing, update));
                    }
                });

            boolean acknowledged = updates.isEmpty() || media.bulkWrite(updates).wasAcknowledged();
            if (!unresolved.isEmpty()) {
                log.warn(
                    "{} media have no recoverable organization or environment and are no longer served to any tenant. " +
                        "Set their owner or upload them again in their tenant. Media ids: {}",
                    unresolved.size(),
                    unresolved
                );
            }
            return acknowledged;
        });
    }

    private static Bson ownershipUpdate(String storedEnvironment, String environment, String storedOrganization, String organization) {
        List<Bson> sets = new ArrayList<>();
        if (storedEnvironment == null) {
            sets.add(Updates.set(METADATA_ENVIRONMENT, environment));
        }
        if (storedOrganization == null) {
            sets.add(Updates.set(METADATA_ORGANIZATION, organization));
        }
        return sets.isEmpty() ? null : Updates.combine(sets);
    }

    private static Bson missingOwnership(String storedEnvironment, String storedOrganization) {
        return Filters.and(
            storedEnvironment == null ? Filters.eq(METADATA_ENVIRONMENT, null) : Filters.eq(METADATA_ENVIRONMENT, storedEnvironment),
            storedOrganization == null ? Filters.eq(METADATA_ORGANIZATION, null) : Filters.eq(METADATA_ORGANIZATION, storedOrganization)
        );
    }

    private Optional<String> environmentOfApi(String apiId) {
        return field(APIS, apiId, "environmentId");
    }

    private Optional<String> organizationOfEnvironment(String environmentId) {
        return field(ENVIRONMENTS, environmentId, "organizationId");
    }

    private Optional<String> field(String collection, String id, String field) {
        var document = getCollection(collection).find(Filters.eq(ID, id)).projection(Projections.include(field)).first();
        return Optional.ofNullable(document).map(d -> d.getString(field));
    }

    @Override
    public int getOrder() {
        return MEDIA_OWNERSHIP_UPGRADER_ORDER;
    }
}
