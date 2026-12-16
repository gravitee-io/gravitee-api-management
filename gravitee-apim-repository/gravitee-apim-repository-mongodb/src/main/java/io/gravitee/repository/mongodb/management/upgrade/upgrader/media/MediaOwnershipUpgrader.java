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
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.Updates;
import com.mongodb.client.model.WriteModel;
import io.gravitee.node.api.upgrader.UpgraderException;
import io.gravitee.repository.mongodb.management.upgrade.upgrader.common.MongoUpgrader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.CustomLog;
import org.bson.Document;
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

    static final String GUIDANCE =
        "Media without a tenant owner are no longer served in the portal (API media still are). " +
        "Set their organization and environment, or upload them again in their environment.";

    private static final String MEDIA_FILES = "media.files";
    private static final String APIS = "apis";
    private static final String ENVIRONMENTS = "environments";

    private static final String ID = "_id";
    private static final String METADATA = "metadata";
    private static final String METADATA_API = "metadata.api";
    private static final String METADATA_ENVIRONMENT = "metadata.environment";
    private static final String METADATA_ORGANIZATION = "metadata.organization";

    enum Reason {
        NO_OWNER_EVIDENCE("neither an environment nor an owning API"),
        UNKNOWN_API("owning API no longer exists"),
        UNKNOWN_ENVIRONMENT("environment no longer exists"),
        CONTRADICTED("stored owner contradicts their API or environment");

        private final String label;

        Reason(String label) {
            this.label = label;
        }
    }

    /** Either the update that fills the missing ownership of a media, or the reason it cannot be recovered. */
    record Resolution(UpdateOneModel<Document> update, Reason unresolved) {
        static Resolution of(Reason reason) {
            return new Resolution(null, reason);
        }
    }

    private final Map<String, Optional<String>> apiEnvironments = new HashMap<>();
    private final Map<String, Optional<String>> environmentOrganizations = new HashMap<>();

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public boolean upgrade() throws UpgraderException {
        return this.wrapException(() -> {
            apiEnvironments.clear();
            environmentOrganizations.clear();
            var media = template.getCollection(MEDIA_FILES);
            List<WriteModel<Document>> updates = new ArrayList<>();
            Map<Reason, List<Object>> unresolved = new EnumMap<>(Reason.class);

            media
                .find(Filters.or(Filters.eq(METADATA_ENVIRONMENT, null), Filters.eq(METADATA_ORGANIZATION, null)))
                .projection(Projections.include(METADATA_API, METADATA_ENVIRONMENT, METADATA_ORGANIZATION))
                .sort(Sorts.ascending(ID))
                .forEach(file -> {
                    var resolution = resolve(file);
                    if (resolution.unresolved() != null) {
                        unresolved.computeIfAbsent(resolution.unresolved(), reason -> new ArrayList<>()).add(file.get(ID));
                    } else {
                        updates.add(resolution.update());
                    }
                });

            boolean acknowledged = updates.isEmpty() || media.bulkWrite(updates).wasAcknowledged();
            report(unresolved);
            return acknowledged;
        });
    }

    Resolution resolve(Document file) {
        var metadata = Optional.ofNullable(file.get(METADATA, Document.class)).orElseGet(Document::new);
        var api = metadata.getString("api");
        var storedEnvironment = metadata.getString("environment");
        var storedOrganization = metadata.getString("organization");

        if (api == null && storedEnvironment == null) {
            return Resolution.of(Reason.NO_OWNER_EVIDENCE);
        }
        var apiEnvironment = api == null ? null : apiEnvironments.computeIfAbsent(api, this::environmentOfApi).orElse(null);
        if (storedEnvironment == null && apiEnvironment == null) {
            return Resolution.of(Reason.UNKNOWN_API);
        }
        if (storedEnvironment != null && apiEnvironment != null && !storedEnvironment.equals(apiEnvironment)) {
            return Resolution.of(Reason.CONTRADICTED);
        }
        var environment = storedEnvironment != null ? storedEnvironment : apiEnvironment;
        var organization = environmentOrganizations.computeIfAbsent(environment, this::organizationOfEnvironment).orElse(null);
        if (organization == null) {
            return Resolution.of(Reason.UNKNOWN_ENVIRONMENT);
        }
        if (storedOrganization != null && !storedOrganization.equals(organization)) {
            return Resolution.of(Reason.CONTRADICTED);
        }

        // Matching the stored values again on the write keeps an owner set by another node meanwhile.
        var stillMissing = Filters.and(
            Filters.eq(ID, file.get(ID)),
            Filters.eq(METADATA_ENVIRONMENT, storedEnvironment),
            Filters.eq(METADATA_ORGANIZATION, storedOrganization)
        );
        var update = Updates.combine(Updates.set(METADATA_ENVIRONMENT, environment), Updates.set(METADATA_ORGANIZATION, organization));
        return new Resolution(new UpdateOneModel<>(stillMissing, update), null);
    }

    private static void report(Map<Reason, List<Object>> unresolved) {
        if (unresolved.isEmpty()) {
            return;
        }
        log.warn(GUIDANCE);
        unresolved.forEach((reason, ids) -> log.warn("{} media without a tenant owner ({}): {}", ids.size(), reason.label, ids));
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
