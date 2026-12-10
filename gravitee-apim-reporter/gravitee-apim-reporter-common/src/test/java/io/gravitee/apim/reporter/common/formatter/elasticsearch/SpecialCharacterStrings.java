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
final class SpecialCharacterStrings {

    /** Holds a quote, a backslash and an apostrophe, followed by what reads as an {@code "extra"} field if left unencoded. */
    static final String MARK = "a\"b\\c'\",\"extra\":\"x";

    private static final String MODEL_PACKAGE = "io.gravitee.";

    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());

    private SpecialCharacterStrings() {}

    static <T> T appendTo(T reportable) {
        new SpecialCharacterStrings().appendToFields(reportable);
        return reportable;
    }

    static String appendTo(String value) {
        return (value == null ? "" : value) + MARK;
    }

    private void appendToFields(Object bean) {
        if (!visited.add(bean)) {
            return;
        }
        for (Class<?> type = bean.getClass(); type != null && isModel(type); type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    appendToField(bean, field);
                }
            }
        }
    }

    private void appendToField(Object bean, Field field) {
        try {
            field.setAccessible(true);
            Object value = field.get(bean);
            if (field.getType() == String.class) {
                field.set(bean, appendTo((String) value));
            } else if (value != null) {
                field.set(bean, appendToValue(value));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Unable to append to " + field, e);
        }
    }

    @SuppressWarnings("unchecked")
    private Object appendToValue(Object value) {
        if (value instanceof String string) {
            return appendTo(string);
        }
        if (value instanceof HttpHeaders headers) {
            return appendToHeaders(headers);
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> appended = new LinkedHashMap<>();
            map.forEach((key, entry) -> appended.put(appendToValue(key), entry == null ? null : appendToValue(entry)));
            return appended;
        }
        if (value instanceof Collection<?> collection) {
            Collection<Object> appended = value instanceof Set ? new LinkedHashSet<>() : new ArrayList<>();
            collection.forEach(element -> appended.add(element == null ? null : appendToValue(element)));
            return appended;
        }
        if (value instanceof Record record) {
            return appendToRecord(record);
        }
        if (isModel(value.getClass()) && !value.getClass().isEnum()) {
            appendToFields(value);
        }
        return value;
    }

    private static HttpHeaders appendToHeaders(HttpHeaders headers) {
        HttpHeaders appended = HttpHeaders.create();
        headers.names().forEach(name -> headers.getAll(name).forEach(value -> appended.add(appendTo(name), appendTo(value))));
        return appended;
    }

    private Object appendToRecord(Record record) {
        try {
            RecordComponent[] components = record.getClass().getRecordComponents();
            Object[] values = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                components[i].getAccessor().setAccessible(true);
                Object value = components[i].getAccessor().invoke(record);
                values[i] = value == null ? null : appendToValue(value);
            }
            var constructor = record.getClass().getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to append to " + record.getClass(), e);
        }
    }

    private static boolean isModel(Class<?> type) {
        return type.getName().startsWith(MODEL_PACKAGE);
    }
}
