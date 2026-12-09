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
package io.gravitee.apim.reporter.common.formatter.elasticsearch;

import io.gravitee.gateway.api.http.HttpHeaders;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Appends {@link #MARK} to every string a reportable carries — fields, null ones included, collection elements, map
 * keys and values, header names and values — so a test sees every string a template may render, a field added later
 * included, without listing them.
 */
final class HostileStrings {

    /** Closes a JSON string and opens a field of its own when written unescaped; the apostrophe catches a JavaScript escaping. */
    static final String MARK = "a\"b\\c'\",\"forged\":\"x";

    private static final String MODEL_PACKAGE = "io.gravitee.";

    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());

    private HostileStrings() {}

    static <T> T poison(T reportable) {
        new HostileStrings().poisonFields(reportable);
        return reportable;
    }

    static String poison(String value) {
        return (value == null ? "" : value) + MARK;
    }

    private void poisonFields(Object bean) {
        if (!visited.add(bean)) {
            return;
        }
        for (Class<?> type = bean.getClass(); type != null && isModel(type); type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    poisonField(bean, field);
                }
            }
        }
    }

    private void poisonField(Object bean, Field field) {
        try {
            field.setAccessible(true);
            Object value = field.get(bean);
            if (field.getType() == String.class) {
                field.set(bean, poison((String) value));
            } else if (value != null) {
                field.set(bean, poisonValue(value));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Unable to poison " + field, e);
        }
    }

    @SuppressWarnings("unchecked")
    private Object poisonValue(Object value) {
        if (value instanceof String string) {
            return poison(string);
        }
        if (value instanceof HttpHeaders headers) {
            return poisonHeaders(headers);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> poisoned = new LinkedHashMap<>();
            map.forEach((key, entry) -> poisoned.put(poisonValue(key), entry == null ? null : poisonValue(entry)));
            return poisoned;
        }
        if (value instanceof Collection<?> collection) {
            Collection<Object> poisoned = value instanceof Set ? new LinkedHashSet<>() : new ArrayList<>();
            collection.forEach(element -> poisoned.add(element == null ? null : poisonValue(element)));
            return poisoned;
        }
        if (value instanceof Record record) {
            return poisonRecord(record);
        }
        if (isModel(value.getClass()) && !value.getClass().isEnum()) {
            poisonFields(value);
        }
        return value;
    }

    private static HttpHeaders poisonHeaders(HttpHeaders headers) {
        HttpHeaders poisoned = HttpHeaders.create();
        headers.names().forEach(name -> headers.getAll(name).forEach(value -> poisoned.add(poison(name), poison(value))));
        return poisoned;
    }

    private Object poisonRecord(Record record) {
        try {
            RecordComponent[] components = record.getClass().getRecordComponents();
            Object[] values = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                components[i].getAccessor().setAccessible(true);
                Object value = components[i].getAccessor().invoke(record);
                values[i] = value == null ? null : poisonValue(value);
            }
            var constructor = record.getClass().getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to poison " + record.getClass(), e);
        }
    }

    private static boolean isModel(Class<?> type) {
        return type.getName().startsWith(MODEL_PACKAGE);
    }
}
