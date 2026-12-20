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

import static io.gravitee.repository.management.model.Membership.AuditEvent.MEMBERSHIP_DELETED;
import static io.gravitee.rest.api.model.MembershipMemberType.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.event.EventManager;
import io.gravitee.node.api.Node;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.ClusterRepository;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.Cluster;
import io.gravitee.repository.management.model.Integration;
import io.gravitee.repository.management.model.Membership;
import io.gravitee.repository.management.model.MembershipMemberType;
import io.gravitee.repository.management.model.MembershipReferenceType;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MembershipService_RemoveMemberMembershipsTest {

    private static final String ORGANIZATION_ID = "DEFAULT";
    /** The context of a user deletion from the Console: the organization only. */
    private static final ExecutionContext ORGANIZATION_CONTEXT = new ExecutionContext(ORGANIZATION_ID);
    private static final String USER_ID = "user-id";
    private static final String ROLE_ID = "role-id";

    private MembershipService membershipService;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private EventManager eventManager;

    @Mock
    private CommandRepository commandRepository;

    @Mock
    private Node node;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private GroupService groupService;

    @Mock
    private IntegrationRepository integrationRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @BeforeEach
    void setUp() {
        membershipService = new MembershipServiceImpl(
            null,
            null,
            applicationRepository,
            eventManager,
            null,
            null,
            membershipRepository,
            null,
            null,
            null,
            null,
            null,
            apiRepository,
            apiProductsRepository,
            null,
            groupService,
            auditService,
            null,
            integrationRepository,
            node,
            new ObjectMapper(),
            commandRepository,
            null,
            null,
            null,
            clusterRepository
        );
    }

    @Test
    void should_audit_an_organization_membership_on_the_organization() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.ORGANIZATION, ORGANIZATION_ID));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createOrganizationAuditLog(eq(ORGANIZATION_CONTEXT), audit.capture());
        assertRemoved(audit.getValue(), membership, Map.of());
    }

    @Test
    void should_audit_an_environment_membership_on_its_environment() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.ENVIRONMENT, "env-1"));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        assertAuditedIn("env-1", membership, Map.of());
    }

    @Test
    void should_audit_an_application_membership_in_the_environment_of_the_application() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.APPLICATION, "app-1"));
        Application application = new Application();
        application.setEnvironmentId("env-2");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var context = ArgumentCaptor.forClass(ExecutionContext.class);
        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApplicationAuditLog(context.capture(), audit.capture(), eq("app-1"));
        assertThat(context.getValue().getEnvironmentId()).isEqualTo("env-2");
        assertRemoved(audit.getValue(), membership, Map.of());
    }

    @Test
    void should_audit_a_group_membership_in_the_environment_of_the_group() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.GROUP, "group-1"));
        GroupEntity group = new GroupEntity();
        group.setEnvironmentId("env-3");
        when(groupService.findById(any(), eq("group-1"))).thenReturn(group);

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        assertAuditedIn("env-3", membership, Map.of(Audit.AuditProperties.GROUP, "group-1"));
    }

    @Test
    void should_audit_an_integration_membership_in_the_environment_of_the_integration() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.INTEGRATION, "integration-1"));
        when(integrationRepository.findByIntegrationId("integration-1")).thenReturn(
            Optional.of(Integration.builder().environmentId("env-4").build())
        );

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        assertAuditedIn("env-4", membership, Map.of(Audit.AuditProperties.INTEGRATION, "integration-1"));
    }

    @Test
    void should_audit_a_cluster_membership_in_the_environment_of_the_cluster() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.CLUSTER, "cluster-1"));
        when(clusterRepository.findById("cluster-1")).thenReturn(Optional.of(Cluster.builder().environmentId("env-5").build()));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        assertAuditedIn("env-5", membership, Map.of(Audit.AuditProperties.CLUSTER, "cluster-1"));
    }

    @Test
    void should_audit_an_api_membership_in_the_environment_of_the_api() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.API, "api-1"));
        Api api = new Api();
        api.setEnvironmentId("env-6");
        when(apiRepository.findById("api-1")).thenReturn(Optional.of(api));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var context = ArgumentCaptor.forClass(ExecutionContext.class);
        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiAuditLog(context.capture(), audit.capture(), eq("api-1"));
        assertThat(context.getValue().getEnvironmentId()).isEqualTo("env-6");
        assertRemoved(audit.getValue(), membership, Map.of());
    }

    @Test
    void should_audit_an_api_product_membership_in_the_environment_of_the_api_product() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.API_PRODUCT, "api-product-1"));
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setEnvironmentId("env-7");
        when(apiProductsRepository.findById("api-product-1")).thenReturn(Optional.of(apiProduct));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var context = ArgumentCaptor.forClass(ExecutionContext.class);
        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createApiProductAuditLog(context.capture(), audit.capture(), eq("api-product-1"));
        assertThat(context.getValue().getEnvironmentId()).isEqualTo("env-7");
        assertRemoved(audit.getValue(), membership, Map.of());
    }

    @Test
    void should_audit_a_membership_of_any_other_type_on_the_given_context() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.PLATFORM, "platform-1"));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createAuditLog(eq(ORGANIZATION_CONTEXT), audit.capture());
        assertRemoved(audit.getValue(), membership, Map.of());
    }

    @Test
    void should_audit_on_the_given_context_when_the_environment_lookup_fails() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.CLUSTER, "cluster-1"));
        when(clusterRepository.findById("cluster-1")).thenThrow(new RuntimeException("unavailable"));

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createAuditLog(eq(ORGANIZATION_CONTEXT), audit.capture());
        assertRemoved(audit.getValue(), membership, Map.of(Audit.AuditProperties.CLUSTER, "cluster-1"));
    }

    @Test
    void should_audit_on_the_given_context_when_the_resource_no_longer_exists() throws TechnicalException {
        Membership membership = givenMemberships(membership(MembershipReferenceType.CLUSTER, "deleted-cluster"));
        when(clusterRepository.findById("deleted-cluster")).thenReturn(Optional.empty());

        membershipService.removeMemberMemberships(ORGANIZATION_CONTEXT, USER, USER_ID);

        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createAuditLog(eq(ORGANIZATION_CONTEXT), audit.capture());
        assertRemoved(audit.getValue(), membership, Map.of(Audit.AuditProperties.CLUSTER, "deleted-cluster"));
    }

    private void assertAuditedIn(String environmentId, Membership membership, Map<Audit.AuditProperties, String> properties) {
        var context = ArgumentCaptor.forClass(ExecutionContext.class);
        var audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createAuditLog(context.capture(), audit.capture());
        assertThat(context.getValue().getOrganizationId()).isEqualTo(ORGANIZATION_ID);
        assertThat(context.getValue().getEnvironmentId()).isEqualTo(environmentId);
        assertRemoved(audit.getValue(), membership, properties);
    }

    private static void assertRemoved(
        AuditService.AuditLogData audit,
        Membership membership,
        Map<Audit.AuditProperties, String> referenceProperties
    ) {
        assertThat(audit.getEvent()).isEqualTo(MEMBERSHIP_DELETED);
        assertThat(audit.getOldValue()).isSameAs(membership);
        assertThat(audit.getNewValue()).isNull();
        assertThat(audit.getProperties())
            .containsEntry(Audit.AuditProperties.USER, USER_ID)
            .containsEntry(Audit.AuditProperties.ROLE, ROLE_ID)
            .containsAllEntriesOf(referenceProperties);
    }

    private Membership givenMemberships(Membership membership) throws TechnicalException {
        when(membershipRepository.findByMemberIdAndMemberType(USER_ID, MembershipMemberType.USER)).thenReturn(Set.of(membership));
        return membership;
    }

    private static Membership membership(MembershipReferenceType referenceType, String referenceId) {
        Membership membership = new Membership();
        membership.setId(referenceType + "-membership");
        membership.setMemberId(USER_ID);
        membership.setMemberType(MembershipMemberType.USER);
        membership.setReferenceType(referenceType);
        membership.setReferenceId(referenceId);
        membership.setRoleId(ROLE_ID);
        return membership;
    }
}
