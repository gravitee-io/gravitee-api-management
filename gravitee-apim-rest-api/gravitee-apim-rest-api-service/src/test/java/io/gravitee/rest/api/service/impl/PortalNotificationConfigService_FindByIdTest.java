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

import static java.util.Optional.empty;
import static java.util.Optional.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.PortalNotificationConfigRepository;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.PortalNotificationConfig;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.notification.PortalNotificationConfigEntity;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.assertj.core.util.Sets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PortalNotificationConfigService_FindByIdTest {

    @Mock
    private PortalNotificationConfigRepository portalNotificationConfigRepository;

    @Mock
    GroupService groupService;

    @Mock
    MembershipService membershipService;

    private PortalNotificationConfigServiceImpl underTest;

    @BeforeEach
    public void setup() {
        underTest = new PortalNotificationConfigServiceImpl(portalNotificationConfigRepository, membershipService, groupService);
    }

    @Test
    public void shouldFindExistingConfig() throws TechnicalException {
        PortalNotificationConfig cfg = mock(PortalNotificationConfig.class);
        when(cfg.getReferenceType()).thenReturn(NotificationReferenceType.API);
        when(cfg.getReferenceId()).thenReturn("123");
        when(cfg.getUser()).thenReturn("user");
        when(cfg.getHooks()).thenReturn(Arrays.asList("A", "B", "C"));
        when(portalNotificationConfigRepository.findById("user", NotificationReferenceType.API, "123")).thenReturn(of(cfg));

        final PortalNotificationConfigEntity entity = underTest.findById("user", NotificationReferenceType.API, "123");

        assertNotNull(entity);
        assertEquals(cfg.getReferenceId(), entity.getReferenceId(), "referenceId");
        assertEquals(cfg.getReferenceType().name(), entity.getReferenceType(), "referenceType");
        assertEquals(cfg.getUser(), entity.getUser(), "user");
        assertEquals(cfg.getHooks(), entity.getHooks(), "hooks");
        verify(portalNotificationConfigRepository, times(1)).findById("user", NotificationReferenceType.API, "123");
    }

    @Test
    public void shouldAddGroupHooks() throws TechnicalException {
        var cfg = PortalNotificationConfig.builder()
            .referenceType(NotificationReferenceType.API)
            .referenceId("123")
            .user("user")
            .groups(Set.of())
            .build();

        var poCfg = PortalNotificationConfig.builder()
            .referenceType(NotificationReferenceType.API)
            .referenceId("123")
            .user("api-po-id")
            .hooks(List.of("A", "B", "C"))
            .groups(Set.of("group-id"))
            .build();

        when(portalNotificationConfigRepository.findById("user", NotificationReferenceType.API, "123")).thenReturn(of(cfg));

        when(groupService.findByUser("user")).thenReturn(Set.of(GroupEntity.builder().id("group-id").build()));

        when(membershipService.getPrimaryOwnerUserId(anyString(), eq(MembershipReferenceType.API), eq("123"))).thenReturn("api-po-id");

        when(portalNotificationConfigRepository.findById("api-po-id", NotificationReferenceType.API, "123")).thenReturn(of(poCfg));

        var entity = underTest.findById("user", NotificationReferenceType.API, "123");

        assertNotNull(entity);
        assertEquals(cfg.getReferenceId(), entity.getReferenceId(), "referenceId");
        assertEquals(cfg.getReferenceType().name(), entity.getReferenceType(), "referenceType");
        assertEquals(cfg.getUser(), entity.getUser(), "user");
        assertEquals(cfg.getHooks(), entity.getHooks(), "hooks");
        assertNotNull(entity.getGroupHooks(), "groupHooks");
        assertEquals(Set.of("A", "B", "C"), entity.getGroupHooks(), "groupHooks");
        verify(portalNotificationConfigRepository, times(1)).findById("user", NotificationReferenceType.API, "123");
    }

    @Test
    public void shouldNotAddGroupHooksToThePrimaryOwnerWhoseSubscriptionTheyAre() throws TechnicalException {
        var poCfg = PortalNotificationConfig.builder()
            .referenceType(NotificationReferenceType.API)
            .referenceId("123")
            .user("api-po-id")
            .hooks(List.of("A", "B", "C"))
            .groups(Set.of("group-id"))
            .build();
        when(portalNotificationConfigRepository.findById("api-po-id", NotificationReferenceType.API, "123")).thenReturn(of(poCfg));
        when(groupService.findByUser("api-po-id")).thenReturn(Set.of(GroupEntity.builder().id("group-id").build()));
        when(membershipService.getPrimaryOwnerUserId(any(), eq(MembershipReferenceType.API), eq("123"))).thenReturn("api-po-id");

        var entity = underTest.findById("api-po-id", NotificationReferenceType.API, "123");

        assertEquals(Set.of(), entity.getGroupHooks(), "groupHooks");
    }

    @Test
    public void shouldNotAddGroupHooks() throws TechnicalException {
        var cfg = PortalNotificationConfig.builder()
            .referenceType(NotificationReferenceType.APPLICATION)
            .referenceId("123")
            .user("user")
            .groups(Set.of())
            .build();

        when(portalNotificationConfigRepository.findById("user", NotificationReferenceType.APPLICATION, "123")).thenReturn(of(cfg));

        var entity = underTest.findById("user", NotificationReferenceType.APPLICATION, "123");

        assertNotNull(entity);
        assertEquals(cfg.getReferenceId(), entity.getReferenceId(), "referenceId");
        assertEquals(cfg.getReferenceType().name(), entity.getReferenceType(), "referenceType");
        assertEquals(cfg.getUser(), entity.getUser(), "user");
        assertEquals(cfg.getHooks(), entity.getHooks(), "hooks");
        assertNotNull(entity.getGroupHooks(), "groupHooks");
        assertEquals(Set.of(), entity.getGroupHooks(), "groupHooks");

        verify(portalNotificationConfigRepository, times(1)).findById("user", NotificationReferenceType.APPLICATION, "123");
        verify(membershipService, never()).getPrimaryOwnerUserId(anyString(), any(MembershipReferenceType.class), anyString());
        verify(groupService, never()).findByUser(anyString());
    }

    @Test
    public void shouldNotFindConfig() throws TechnicalException {
        when(portalNotificationConfigRepository.findById("user", NotificationReferenceType.API, "123")).thenReturn(empty());

        final PortalNotificationConfigEntity entity = underTest.findById("user", NotificationReferenceType.API, "123");

        assertNotNull(entity);
        assertEquals("123", entity.getReferenceId(), "referenceId");
        assertEquals(NotificationReferenceType.API.name(), entity.getReferenceType(), "referenceType");
        assertEquals("user", entity.getUser(), "user");
        assertEquals(Collections.emptyList(), entity.getHooks(), "hooks");
        verify(portalNotificationConfigRepository, times(1)).findById("user", NotificationReferenceType.API, "123");
    }
}
