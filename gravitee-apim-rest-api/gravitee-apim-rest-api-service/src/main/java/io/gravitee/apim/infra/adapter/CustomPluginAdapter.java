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
package io.gravitee.apim.infra.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Map;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.factory.Mappers;

/**
 * Owns the format of the stored {@code definition}: the manifest properties, schemas and documentation of the plugin.
 */
@Mapper
public interface CustomPluginAdapter {
    CustomPluginAdapter INSTANCE = Mappers.getMapper(CustomPluginAdapter.class);

    ObjectMapper DEFINITION_JSON = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    record Definition(Map<String, String> properties, Map<String, String> schemas, Map<String, String> documentation) {}

    @Mapping(target = "properties", ignore = true)
    @Mapping(target = "schemas", ignore = true)
    @Mapping(target = "documentation", ignore = true)
    CustomPlugin toEntity(io.gravitee.repository.management.model.CustomPlugin source);

    @Mapping(target = "definition", expression = "java(writeDefinition(source))")
    io.gravitee.repository.management.model.CustomPlugin toRepository(CustomPlugin source);

    /** An unreadable definition fails the read: without its schema, configurations could not be validated. */
    @AfterMapping
    default void readDefinition(io.gravitee.repository.management.model.CustomPlugin source, @MappingTarget CustomPlugin target) {
        Definition definition;
        try {
            definition = DEFINITION_JSON.readValue(source.getDefinition(), Definition.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalStateException("Unreadable definition of custom plugin " + source.getId(), e);
        }
        target.setProperties(orEmpty(definition.properties()));
        target.setSchemas(orEmpty(definition.schemas()));
        target.setDocumentation(orEmpty(definition.documentation()));
    }

    default String writeDefinition(CustomPlugin source) {
        try {
            return DEFINITION_JSON.writeValueAsString(
                new Definition(orEmpty(source.getProperties()), orEmpty(source.getSchemas()), orEmpty(source.getDocumentation()))
            );
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to serialize the definition of custom plugin " + source.getId(), e);
        }
    }

    default ZonedDateTime toZonedDateTime(Date date) {
        return date == null ? null : date.toInstant().atZone(ZoneId.systemDefault());
    }

    default Date toDate(ZonedDateTime zonedDateTime) {
        return zonedDateTime == null ? null : Date.from(zonedDateTime.toInstant());
    }

    private static Map<String, String> orEmpty(Map<String, String> map) {
        return map == null ? Map.of() : map;
    }
}
