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
package io.gravitee.repository.mongodb.management;

import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CustomPluginRepository;
import io.gravitee.repository.management.model.CustomPlugin;
import io.gravitee.repository.mongodb.management.internal.CustomPluginMongoRepository;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Component
@RequiredArgsConstructor
public class MongoCustomPluginRepository implements CustomPluginRepository {

    private final CustomPluginMongoRepository internalRepository;
    private final GraviteeMapper mapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Set<CustomPlugin> findAll() throws TechnicalException {
        return mapper.mapCustomPlugins(internalRepository.findAll());
    }

    @Override
    public Optional<CustomPlugin> findById(String id) throws TechnicalException {
        return internalRepository.findById(id).map(mapper::map);
    }

    @Override
    public CustomPlugin create(CustomPlugin item) throws TechnicalException {
        log.debug("Create custom plugin [{}]", item.getPluginId());
        try {
            return mapper.map(internalRepository.insert(mapper.map(item)));
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new DuplicateKeyException(
                "Custom plugin [" +
                    item.getType() +
                    "/" +
                    item.getPluginId() +
                    "] already exists in organization [" +
                    item.getOrganizationId() +
                    "]",
                e
            );
        } catch (Exception e) {
            throw new TechnicalException("An error occurred when creating custom plugin " + item.getPluginId(), e);
        }
    }

    /**
     * A conditional replace on {@code _id} rather than {@code save()}, which would upsert: a plugin deleted meanwhile
     * is reported, as the JDBC implementation does, instead of being re-inserted.
     */
    @Override
    public CustomPlugin update(CustomPlugin item) throws TechnicalException {
        if (item == null) {
            throw new IllegalStateException("Unable to update a null custom plugin");
        }
        CustomPlugin replaced;
        try {
            replaced = Optional.ofNullable(
                mongoTemplate.findAndReplace(
                    Query.query(Criteria.where("_id").is(item.getId())),
                    mapper.map(item),
                    FindAndReplaceOptions.options().returnNew()
                )
            )
                .map(mapper::map)
                .orElse(null);
        } catch (Exception e) {
            throw new TechnicalException("An error occurred when updating custom plugin " + item.getId(), e);
        }
        if (replaced == null) {
            throw new IllegalStateException(String.format("No custom plugin found with id [%s]", item.getId()));
        }
        return replaced;
    }

    @Override
    public void delete(String id) throws TechnicalException {
        try {
            internalRepository.deleteById(id);
        } catch (Exception e) {
            throw new TechnicalException("An error occurred when deleting custom plugin " + id, e);
        }
    }

    @Override
    public List<CustomPlugin> findByOrganizationIdAndType(String organizationId, CustomPlugin.Type type) throws TechnicalException {
        return internalRepository
            .findByOrganizationIdAndTypeOrderByPluginIdAsc(organizationId, type.name())
            .stream()
            .map(mapper::map)
            .toList();
    }

    @Override
    public Optional<CustomPlugin> findByOrganizationIdAndTypeAndPluginId(String organizationId, CustomPlugin.Type type, String pluginId)
        throws TechnicalException {
        return internalRepository.findByOrganizationIdAndTypeAndPluginId(organizationId, type.name(), pluginId).map(mapper::map);
    }

    @Override
    public void deleteByOrganizationId(String organizationId) throws TechnicalException {
        try {
            internalRepository.deleteByOrganizationId(organizationId);
        } catch (Exception e) {
            throw new TechnicalException("An error occurred when deleting custom plugins of organization " + organizationId, e);
        }
    }
}
