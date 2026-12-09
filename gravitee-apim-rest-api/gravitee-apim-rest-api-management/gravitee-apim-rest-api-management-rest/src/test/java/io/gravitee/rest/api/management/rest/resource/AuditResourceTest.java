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
package io.gravitee.rest.api.management.rest.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import io.gravitee.apim.core.audit.model.event.AiWorkspaceAuditEvent;
import io.gravitee.apim.core.audit.model.event.ApiProductAuditEvent;
import io.gravitee.apim.core.audit.model.event.ApprovalAuditEvent;
import io.gravitee.apim.core.cluster.model.ClusterAuditEvent;
import io.gravitee.common.data.domain.MetadataPage;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.rest.api.model.audit.AuditEntity;
import io.gravitee.rest.api.model.audit.AuditQuery;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.Response;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * @author GraviteeSource Team
 */
public class AuditResourceTest extends AbstractResourceTest {

    @Inject
    private LicenseManager licenseManager;

    private License license;

    @Override
    protected String contextPath() {
        return "audit/";
    }

    @BeforeEach
    public void init() {
        license = mock(License.class);
        when(licenseManager.getPlatformLicense()).thenReturn(license);
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        reset(auditService);
    }

    private static class TestAudit extends AuditEntity {

        protected TestAudit(String id) {
            super();
            this.setId(id);
        }
    }

    @Test
    public void should_not_list_env_audit_without_license() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(false);
        final Response response = envTarget().request().get();
        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
    }

    @Test
    public void should_list_the_authorization_audit_events() {
        final Response response = envTarget().path("events").request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        List<String> events = response.readEntity(new GenericType<>() {});
        assertTrue(events.containsAll(Arrays.stream(Audit.AuthorizationAuditEvent.values()).map(Enum::name).toList()), events.toString());
        assertEquals(31, Audit.AuthorizationAuditEvent.values().length);
        assertEquals(events.size(), new HashSet<>(events).size(), events.toString());
        assertEquals(events.stream().sorted().toList(), events);
    }

    @Test
    public void should_list_the_events_of_the_core_audit_model_so_that_they_can_be_filtered() {
        final Response response = envTarget().path("events").request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        List<String> events = response.readEntity(new GenericType<>() {});
        assertTrue(events.containsAll(namesOf(ApprovalAuditEvent.values())), events.toString());
        assertTrue(events.containsAll(namesOf(AiWorkspaceAuditEvent.values())), events.toString());
        assertTrue(events.containsAll(namesOf(ApiProductAuditEvent.values())), events.toString());
        assertTrue(events.containsAll(namesOf(ClusterAuditEvent.values())), events.toString());
        assertEquals(events.size(), new HashSet<>(events).size(), events.toString());
        assertEquals(events.stream().sorted().toList(), events);
    }

    private static List<String> namesOf(Enum<?>[] constants) {
        return Arrays.stream(constants).map(Enum::name).toList();
    }

    @Test
    public void should_list_env_audit() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);
        List<AuditEntity> audits = List.of(new TestAudit("audit-1"));
        Map<String, String> metadata = new HashMap<>();
        when(auditService.search(any(), argThat(Objects::nonNull))).thenReturn(new MetadataPage<>(audits, 1, 1, 1, metadata));

        final Response response = envTarget().request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    public void should_list_env_audit_with_event() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);
        List<AuditEntity> audits = List.of(new TestAudit("audit-1"));
        Map<String, String> metadata = new HashMap<>();
        when(auditService.search(any(), argThat(o -> o != null && o.getEvents().equals(Collections.singletonList("eventId"))))).thenReturn(
            new MetadataPage<>(audits, 1, 1, 1, metadata)
        );

        final Response response = envTarget().queryParam("event", "eventId").request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    public void should_filter_audits_by_encrypted() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);
        when(auditService.search(any(), argThat(Objects::nonNull))).thenReturn(new MetadataPage<>(List.of(), 1, 0, 0, new HashMap<>()));

        final Response response = envTarget().queryParam("encrypted", true).request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        ArgumentCaptor<AuditQuery> query = ArgumentCaptor.forClass(AuditQuery.class);
        verify(auditService).search(any(), query.capture());
        assertEquals("true", query.getValue().getProperties().get("ENCRYPTED"));
    }

    @Test
    public void should_not_filter_audits_when_encrypted_is_absent() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);
        when(auditService.search(any(), argThat(Objects::nonNull))).thenReturn(new MetadataPage<>(List.of(), 1, 0, 0, new HashMap<>()));

        final Response response = envTarget().request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        ArgumentCaptor<AuditQuery> query = ArgumentCaptor.forClass(AuditQuery.class);
        verify(auditService).search(any(), query.capture());
        assertNull(query.getValue().getProperties());
    }

    @Test
    public void should_reject_encrypted_false() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);

        final Response response = envTarget().queryParam("encrypted", false).request().get();

        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void should_list_the_encrypted_properties_accessed_and_refreshed_events() {
        final Response response = envTarget().path("events").request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        String events = response.readEntity(String.class);
        assertTrue(events.contains("\"API_ENCRYPTED_PROPERTIES_ACCESSED\""));
        assertTrue(events.contains("\"DICTIONARY_ENCRYPTED_PROPERTIES_ACCESSED\""));
        assertTrue(events.contains("\"API_ENCRYPTED_PROPERTIES_REFRESHED\""));
        assertTrue(events.contains("\"DICTIONARY_ENCRYPTED_PROPERTIES_REFRESHED\""));
    }

    @Test
    public void should_list_the_guardrail_events() {
        final Response response = envTarget().path("events").request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class))
            .as("listed audit events")
            .contains(
                "\"GUARDRAIL_CREATED\"",
                "\"GUARDRAIL_UPDATED\"",
                "\"GUARDRAIL_DEPLOYED\"",
                "\"GUARDRAIL_UNDEPLOYED\"",
                "\"GUARDRAIL_ROLLED_BACK\"",
                "\"GUARDRAIL_DELETED\""
            );
    }

    @Test
    public void should_list_the_logs_export_page_read_event() {
        // When
        final Response response = envTarget().path("events").request().get();

        // Then
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class)).as("listed audit events").contains("\"LOGS_EXPORT_PAGE_READ\"");
    }

    @Test
    public void should_list_the_live_session_created_event() {
        // When
        final Response response = envTarget().path("events").request().get();

        // Then
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class)).as("listed audit events").contains("\"LIVE_SESSION_CREATED\"");
    }

    @Test
    public void should_list_the_live_session_stopped_event() {
        // When
        final Response response = envTarget().path("events").request().get();

        // Then
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class)).as("listed audit events").contains("\"LIVE_SESSION_STOPPED\"");
    }

    @Test
    public void should_list_the_live_session_updated_event() {
        // When
        final Response response = envTarget().path("events").request().get();

        // Then
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class)).as("listed audit events").contains("\"LIVE_SESSION_UPDATED\"");
    }

    @Test
    public void should_list_the_live_session_deleted_event() {
        // When
        final Response response = envTarget().path("events").request().get();

        // Then
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        assertThat(response.readEntity(String.class)).as("listed audit events").contains("\"LIVE_SESSION_DELETED\"");
    }

    @Test
    public void should_not_list_org_audit_without_license() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(false);
        final Response response = orgTarget().request().get();
        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
    }

    @Test
    public void should_list_org_audit() {
        when(license.isFeatureEnabled("apim-audit-trail")).thenReturn(true);
        List<AuditEntity> audits = List.of(new TestAudit("audit-1"));
        Map<String, String> metadata = new HashMap<>();

        when(auditService.search(any(), argThat(Objects::nonNull))).thenReturn(new MetadataPage<>(audits, 1, 1, 1, metadata));

        final Response response = orgTarget().request().get();

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }
}
