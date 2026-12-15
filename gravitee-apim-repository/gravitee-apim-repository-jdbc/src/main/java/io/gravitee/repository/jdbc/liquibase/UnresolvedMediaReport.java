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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import lombok.CustomLog;
import lombok.Getter;
import lombok.Setter;

/**
 * Logs, by reason, the media the ownership backfill could not resolve, so that administrators can repair them: they
 * are no longer returned by tenant-scoped lookups. Reads only.
 */
@CustomLog
public class UnresolvedMediaReport implements CustomTaskChange {

    static final String GUIDANCE =
        "Media without a tenant owner are no longer served in the portal (API media still are). " +
        "Set their organization and environment, or upload them again in their environment.";

    // Liquibase only sets a customChange parameter that has both a getter and a setter.
    @Getter
    @Setter
    private String prefix = "";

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

    @Override
    public void execute(Database database) throws CustomChangeException {
        var sql =
            "SELECT m.id, m.api, m.environment, a.environment_id, e.id, e.organization_id FROM " +
            prefix +
            "media m LEFT JOIN " +
            prefix +
            "apis a ON a.id = m.api LEFT JOIN " +
            prefix +
            "environments e ON e.id = COALESCE(m.environment, a.environment_id) " +
            "WHERE m.environment IS NULL OR m.organization IS NULL ORDER BY m.id";
        var unresolved = new EnumMap<Reason, List<String>>(Reason.class);
        var connection = (JdbcConnection) database.getConnection();
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                unresolved.computeIfAbsent(reasonOf(rows), reason -> new ArrayList<>()).add(rows.getString(1));
            }
        } catch (Exception e) {
            throw new CustomChangeException("Unable to list the media left without a tenant owner", e);
        }
        report(unresolved);
    }

    private static Reason reasonOf(ResultSet row) throws SQLException {
        var api = row.getString(2);
        var storedEnvironment = row.getString(3);
        var apiEnvironment = row.getString(4);
        var foundEnvironment = row.getString(5);
        var organization = row.getString(6);
        // Same order as the Mongo MediaOwnershipUpgrader, so that both stores give a media the same reason.
        if (api == null && storedEnvironment == null) {
            return Reason.NO_OWNER_EVIDENCE;
        }
        if (storedEnvironment == null && apiEnvironment == null) {
            return Reason.UNKNOWN_API;
        }
        if (storedEnvironment != null && apiEnvironment != null && !storedEnvironment.equals(apiEnvironment)) {
            return Reason.CONTRADICTED;
        }
        if (foundEnvironment == null || organization == null) {
            return Reason.UNKNOWN_ENVIRONMENT;
        }
        return Reason.CONTRADICTED;
    }

    private static void report(Map<Reason, List<String>> unresolved) {
        if (unresolved.isEmpty()) {
            return;
        }
        log.warn(GUIDANCE);
        unresolved.forEach((reason, ids) -> log.warn("{} media without a tenant owner ({}): {}", ids.size(), reason.label, ids));
    }

    @Override
    public String getConfirmationMessage() {
        return "Listed the media left without a tenant owner";
    }

    @Override
    public void setUp() {}

    @Override
    public void setFileOpener(ResourceAccessor resourceAccessor) {}

    @Override
    public ValidationErrors validate(Database database) {
        return new ValidationErrors();
    }
}
