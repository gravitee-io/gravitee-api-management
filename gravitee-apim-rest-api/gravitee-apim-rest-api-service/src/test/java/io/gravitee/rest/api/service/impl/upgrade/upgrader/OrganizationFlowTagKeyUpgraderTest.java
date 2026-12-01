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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import io.gravitee.rest.api.model.OrganizationEntity;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.EventService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrganizationFlowTagKeyUpgraderTest {

    private static final String ORGANIZATION_ID = "org-1";
    private static final String TAG_ID = "3f1d9c52-7a4b-4e0f-9c1e-2b8d6f0a7e11";
    private static final String TAG_KEY = "internal";
    private static final String LEGACY_TAG = "legacy";
    private static final String OTHER_TAG_ID = "8b2e4f61-0c3d-4a9b-b7e2-5d1f9a6c3b42";
    private static final String OTHER_TAG_KEY = "external";
    private static final String OTHER_ORGANIZATION_ID = "org-2";

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private TagRepository tagRepository;

    @Mock
    private FlowRepository flowRepository;

    @Mock
    private OrganizationService organizationService;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private EventService eventService;

    @InjectMocks
    private OrganizationFlowTagKeyUpgrader upgrader;

    @Test
    void should_replace_tag_ids_with_keys_and_republish_organization() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenTags(
            ORGANIZATION_ID,
            tag(TAG_ID, TAG_KEY),
            tag(OTHER_TAG_ID, OTHER_TAG_KEY),
            tag(LEGACY_TAG, LEGACY_TAG),
            tag("tag-without-key", null)
        );
        var flowWithTagId = flow("flow-1", TAG_ID, LEGACY_TAG, OTHER_TAG_ID);
        when(flowRepository.findByReference(FlowReferenceType.ORGANIZATION, ORGANIZATION_ID)).thenReturn(
            List.of(flowWithTagId, flow("flow-2", LEGACY_TAG), flow("flow-3"), flowWithoutConsumers("flow-4"))
        );
        var environment = new EnvironmentEntity();
        environment.setId("env-1");
        when(environmentService.findByOrganization(ORGANIZATION_ID)).thenReturn(List.of(environment));
        var organizationEntity = new OrganizationEntity();
        organizationEntity.setId(ORGANIZATION_ID);
        when(organizationService.findById(ORGANIZATION_ID)).thenReturn(organizationEntity);

        assertThat(upgrader.upgrade()).isTrue();

        ArgumentCaptor<List<Flow>> updatedFlows = ArgumentCaptor.captor();
        verify(flowRepository).updateAll(updatedFlows.capture());
        assertThat(updatedFlows.getValue())
            .singleElement()
            .satisfies(flow -> {
                assertThat(flow.getId()).isEqualTo("flow-1");
                assertThat(flow.getConsumers()).containsExactly(
                    new FlowConsumer(FlowConsumerType.TAG, TAG_KEY),
                    new FlowConsumer(FlowConsumerType.TAG, LEGACY_TAG),
                    new FlowConsumer(FlowConsumerType.TAG, OTHER_TAG_KEY)
                );
            });
        InOrder inOrder = inOrder(flowRepository, organizationService, eventService);
        inOrder.verify(flowRepository).updateAll(anyList());
        inOrder.verify(organizationService).findById(ORGANIZATION_ID);
        inOrder
            .verify(eventService)
            .createOrganizationEvent(
                any(ExecutionContext.class),
                eq(Set.of("env-1")),
                eq(ORGANIZATION_ID),
                eq(EventType.PUBLISH_ORGANIZATION),
                eq(organizationEntity)
            );
    }

    @Test
    void should_leave_consumers_that_are_not_tags_unchanged() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenTags(ORGANIZATION_ID, tag(TAG_ID, TAG_KEY));
        var untypedConsumer = new FlowConsumer(null, TAG_ID);
        var flowWithUntypedConsumer = flowWithoutConsumers("flow-1");
        var consumers = List.of(untypedConsumer);
        flowWithUntypedConsumer.setConsumers(consumers);
        when(flowRepository.findByReference(FlowReferenceType.ORGANIZATION, ORGANIZATION_ID)).thenReturn(List.of(flowWithUntypedConsumer));

        assertThat(upgrader.upgrade()).isTrue();

        assertThat(flowWithUntypedConsumer.getConsumers()).isSameAs(consumers);
        assertThat(untypedConsumer.getConsumerId()).isEqualTo(TAG_ID);
        verify(flowRepository, never()).updateAll(anyList());
        verify(eventService, never()).createOrganizationEvent(any(), any(), anyString(), any(), any());
    }

    @Test
    void should_not_update_nor_republish_when_flows_already_use_tag_keys() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenTags(ORGANIZATION_ID, tag(TAG_ID, TAG_KEY), tag(LEGACY_TAG, LEGACY_TAG));
        when(flowRepository.findByReference(FlowReferenceType.ORGANIZATION, ORGANIZATION_ID)).thenReturn(
            List.of(flow("flow-1", TAG_KEY), flow("flow-2", LEGACY_TAG))
        );

        assertThat(upgrader.upgrade()).isTrue();

        verify(flowRepository, never()).updateAll(anyList());
        verify(eventService, never()).createOrganizationEvent(any(), any(), anyString(), any(), any());
    }

    @Test
    void should_not_read_flows_when_every_tag_id_equals_its_key() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenTags(ORGANIZATION_ID, tag(LEGACY_TAG, LEGACY_TAG));

        assertThat(upgrader.upgrade()).isTrue();

        verify(flowRepository, never()).findByReference(any(), anyString());
        verify(eventService, never()).createOrganizationEvent(any(), any(), anyString(), any(), any());
    }

    @Test
    void should_return_false_on_exception() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        when(tagRepository.findByReference(ORGANIZATION_ID, TagReferenceType.ORGANIZATION)).thenThrow(new RuntimeException("error"));

        assertThat(upgrader.upgrade()).isFalse();
    }

    @Test
    void should_keep_a_single_consumer_when_a_flow_lists_a_tag_by_id_and_key() throws Exception {
        givenOrganizations(ORGANIZATION_ID);
        givenTags(ORGANIZATION_ID, tag(TAG_ID, TAG_KEY));
        when(flowRepository.findByReference(FlowReferenceType.ORGANIZATION, ORGANIZATION_ID)).thenReturn(
            List.of(flow("flow-1", TAG_KEY, TAG_ID))
        );
        when(organizationService.findById(ORGANIZATION_ID)).thenReturn(new OrganizationEntity());

        assertThat(upgrader.upgrade()).isTrue();

        ArgumentCaptor<List<Flow>> updatedFlows = ArgumentCaptor.captor();
        verify(flowRepository).updateAll(updatedFlows.capture());
        assertThat(updatedFlows.getValue())
            .singleElement()
            .satisfies(flow -> assertThat(flow.getConsumers()).containsExactly(new FlowConsumer(FlowConsumerType.TAG, TAG_KEY)));
    }

    @Test
    void should_republish_only_the_organizations_whose_flows_changed() throws Exception {
        givenOrganizations(ORGANIZATION_ID, OTHER_ORGANIZATION_ID);
        givenTags(ORGANIZATION_ID, tag(TAG_ID, TAG_KEY));
        givenTags(OTHER_ORGANIZATION_ID, tag(LEGACY_TAG, LEGACY_TAG));
        when(flowRepository.findByReference(FlowReferenceType.ORGANIZATION, ORGANIZATION_ID)).thenReturn(List.of(flow("flow-1", TAG_ID)));
        when(organizationService.findById(ORGANIZATION_ID)).thenReturn(new OrganizationEntity());

        assertThat(upgrader.upgrade()).isTrue();

        verify(flowRepository).updateAll(anyList());
        verify(flowRepository, never()).findByReference(FlowReferenceType.ORGANIZATION, OTHER_ORGANIZATION_ID);
        verify(eventService).createOrganizationEvent(any(), any(), eq(ORGANIZATION_ID), eq(EventType.PUBLISH_ORGANIZATION), any());
        verify(eventService, never()).createOrganizationEvent(any(), any(), eq(OTHER_ORGANIZATION_ID), any(), any());
        verify(organizationService, never()).findById(OTHER_ORGANIZATION_ID);
    }

    private void givenOrganizations(String... organizationIds) throws Exception {
        var organizations = new ArrayList<Organization>();
        for (String organizationId : organizationIds) {
            var organization = new Organization();
            organization.setId(organizationId);
            organizations.add(organization);
        }
        when(organizationRepository.findAll()).thenReturn(Set.copyOf(organizations));
    }

    private void givenTags(String organizationId, Tag... tags) throws Exception {
        when(tagRepository.findByReference(organizationId, TagReferenceType.ORGANIZATION)).thenReturn(Set.of(tags));
    }

    private static Tag tag(String id, String key) {
        return Tag.builder().id(id).key(key).name(key).referenceId(ORGANIZATION_ID).referenceType(TagReferenceType.ORGANIZATION).build();
    }

    private static Flow flow(String id, String... tagConsumers) {
        var flow = new Flow();
        flow.setId(id);
        var consumers = new ArrayList<FlowConsumer>();
        for (String consumer : tagConsumers) {
            consumers.add(new FlowConsumer(FlowConsumerType.TAG, consumer));
        }
        flow.setConsumers(consumers);
        return flow;
    }

    private static Flow flowWithoutConsumers(String id) {
        var flow = new Flow();
        flow.setId(id);
        return flow;
    }
}
