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
package io.gravitee.rest.api.service.impl.upgrade.upgrader;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import io.gravitee.node.api.upgrader.Upgrader;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FlowRepository;
import io.gravitee.repository.management.api.OrganizationRepository;
import io.gravitee.repository.management.api.TagRepository;
import io.gravitee.repository.management.model.Organization;
import io.gravitee.repository.management.model.Tag;
import io.gravitee.repository.management.model.TagReferenceType;
import io.gravitee.repository.management.model.flow.Flow;
import io.gravitee.repository.management.model.flow.FlowConsumer;
import io.gravitee.repository.management.model.flow.FlowConsumerType;
import io.gravitee.repository.management.model.flow.FlowReferenceType;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.EventService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Organization flows used to reference sharding tags by id, while gateways match them by key.
 * Rewrites those references to the tag key and republishes the organizations that changed.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class OrganizationFlowTagKeyUpgrader implements Upgrader {

    @Lazy
    @Autowired
    private OrganizationRepository organizationRepository;

    @Lazy
    @Autowired
    private TagRepository tagRepository;

    @Lazy
    @Autowired
    private FlowRepository flowRepository;

    @Lazy
    @Autowired
    private OrganizationService organizationService;

    @Lazy
    @Autowired
    private EnvironmentService environmentService;

    @Lazy
    @Autowired
    private EventService eventService;

    @Override
    public boolean upgrade() {
        try {
            for (Organization organization : organizationRepository.findAll()) {
                if (migrateFlowTags(organization.getId())) {
                    republish(organization.getId());
                }
            }
            return true;
        } catch (Exception e) {
            log.error("OrganizationFlowTagKeyUpgrader failed. Fail to replace sharding tag ids with keys in organization flows", e);
            return false;
        }
    }

    private boolean migrateFlowTags(String organizationId) throws TechnicalException {
        Map<String, String> keysById = tagRepository
            .findByReference(organizationId, TagReferenceType.ORGANIZATION)
            .stream()
            .filter(tag -> tag.getKey() != null && !tag.getKey().equals(tag.getId()))
            .collect(toMap(Tag::getId, Tag::getKey));
        if (keysById.isEmpty()) {
            return false;
        }

        List<Flow> flowsToUpdate = new ArrayList<>();
        for (Flow flow : flowRepository.findByReference(FlowReferenceType.ORGANIZATION, organizationId)) {
            if (replaceTagIds(flow, keysById)) {
                flowsToUpdate.add(flow);
            }
        }
        if (flowsToUpdate.isEmpty()) {
            return false;
        }

        log.info("Replacing sharding tag ids with keys in {} flow(s) of organization {}", flowsToUpdate.size(), organizationId);
        flowRepository.updateAll(flowsToUpdate);
        return true;
    }

    private boolean replaceTagIds(Flow flow, Map<String, String> keysById) {
        if (flow.getConsumers() == null) {
            return false;
        }
        boolean replaced = false;
        // A flow may already list a tag by both its id and its key: keep a single consumer per tag
        Set<FlowConsumer> consumers = new LinkedHashSet<>();
        for (FlowConsumer consumer : flow.getConsumers()) {
            String key = keysById.get(consumer.getConsumerId());
            if (consumer.getConsumerType() == FlowConsumerType.TAG && key != null) {
                consumers.add(new FlowConsumer(FlowConsumerType.TAG, key));
                replaced = true;
            } else {
                consumers.add(consumer);
            }
        }
        if (replaced) {
            flow.setConsumers(new ArrayList<>(consumers));
        }
        return replaced;
    }

    private void republish(String organizationId) {
        var environmentIds = environmentService.findByOrganization(organizationId).stream().map(EnvironmentEntity::getId).collect(toSet());
        eventService.createOrganizationEvent(
            new ExecutionContext(organizationId),
            environmentIds,
            organizationId,
            EventType.PUBLISH_ORGANIZATION,
            organizationService.findById(organizationId)
        );
    }

    @Override
    public int getOrder() {
        return UpgraderOrder.ORGANIZATION_FLOW_TAG_KEY_UPGRADER;
    }
}
