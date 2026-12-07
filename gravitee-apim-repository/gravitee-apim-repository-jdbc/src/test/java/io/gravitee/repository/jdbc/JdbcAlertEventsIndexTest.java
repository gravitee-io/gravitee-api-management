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
package io.gravitee.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.management.AbstractManagementRepositoryTest;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.TreeMap;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * The alerts list reads the latest event and counts the recent events of each alert: without an index led by the alert,
 * each of these reads scans the whole event history.
 */
public class JdbcAlertEventsIndexTest extends AbstractManagementRepositoryTest {

    @Inject
    private DataSource dataSource;

    @Inject
    private Properties graviteeProperties;

    @Test
    public void should_index_alert_events_by_alert_then_created_at() throws Exception {
        String prefix = graviteeProperties.getProperty("management.jdbc.prefix", "");

        assertThat(indexedColumns(prefix + "alert_events")).contains(List.of("alert", "created_at"));
    }

    @Override
    protected String getTestCasesPath() {
        return null;
    }

    private List<List<String>> indexedColumns(String table) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            var metaData = connection.getMetaData();
            var columnsByIndex = new TreeMap<String, TreeMap<Short, String>>();
            for (String name : List.of(table, table.toUpperCase(Locale.ROOT), table.toLowerCase(Locale.ROOT))) {
                try (ResultSet indexes = metaData.getIndexInfo(connection.getCatalog(), connection.getSchema(), name, false, false)) {
                    while (indexes.next()) {
                        if (indexes.getString("INDEX_NAME") != null) {
                            columnsByIndex
                                .computeIfAbsent(indexes.getString("INDEX_NAME"), index -> new TreeMap<>())
                                .put(indexes.getShort("ORDINAL_POSITION"), indexes.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            return new ArrayList<>(
                columnsByIndex
                    .values()
                    .stream()
                    .map(columns -> List.copyOf(columns.values()))
                    .toList()
            );
        }
    }
}
