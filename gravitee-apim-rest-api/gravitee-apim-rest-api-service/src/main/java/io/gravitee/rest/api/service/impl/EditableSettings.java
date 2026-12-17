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

import io.gravitee.rest.api.model.parameters.Key;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.stereotype.Component;

/**
 * The settings keys listed in {@code settings.editable}: their value set in {@code gravitee.yml} or by an environment
 * variable is only a fallback instead of a lock, so organization and environment values win over it and the console
 * lets admins edit them. Accepts a yaml list or a comma-separated string, so {@code gravitee_settings_editable=key1,key2}
 * works too.
 *
 * <p>Read once at startup: the system configuration does not change while the Management API runs.</p>
 *
 * @author GraviteeSource Team
 */
@Component
@CustomLog
public class EditableSettings {

    static final String PROPERTY = "settings.editable";

    private final Set<Key> keys = EnumSet.noneOf(Key.class);

    @Autowired
    public EditableSettings(ConfigurableEnvironment environment) {
        for (String name : read(environment)) {
            try {
                keys.add(Key.findByKey(name));
            } catch (IllegalArgumentException e) {
                log.warn(
                    "Ignoring unknown settings key '{}' listed in '{}': it stays locked if set in the system configuration",
                    name,
                    PROPERTY
                );
            }
        }
    }

    public boolean contains(Key key) {
        return keys.contains(key);
    }

    private static List<String> read(ConfigurableEnvironment environment) {
        List<String> names = new ArrayList<>();
        String flat = environment.getProperty(PROPERTY);
        if (flat != null) {
            names.addAll(Arrays.asList(flat.split(",")));
        }
        // A yaml list is flattened by Spring into indexed properties.
        int index = 0;
        String entry;
        while ((entry = environment.getProperty(PROPERTY + "[" + index + "]")) != null) {
            names.add(entry);
            index++;
        }
        return names
            .stream()
            .map(String::trim)
            .filter(name -> !name.isEmpty())
            .toList();
    }
}
