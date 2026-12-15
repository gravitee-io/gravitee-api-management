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
package io.gravitee.rest.api.portal.rest.resource;

import static io.gravitee.rest.api.service.impl.NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID;

import io.gravitee.common.http.MediaType;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.notification.GenericNotificationConfigEntity;
import io.gravitee.rest.api.model.notification.PortalNotificationConfigEntity;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.portal.rest.model.NotificationInput;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Florent CHAMFROY (forent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApplicationNotificationResource extends AbstractResource {

    /**
     * Companion hook stored on the portal notification config to remember that the consumer
     * also wants the selected events delivered by email.
     */
    public static final String EMAIL_NOTIFICATION_CHANNEL_HOOK = "EMAIL_NOTIFICATIONS";

    @Autowired
    private PortalNotificationConfigService portalNotificationConfigService;

    @Autowired
    private GenericNotificationConfigService genericNotificationConfigService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private UserService userService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.APPLICATION_NOTIFICATION, acls = RolePermissionAction.READ) })
    public Response get(@PathParam("applicationId") String applicationId) {
        applicationService.findById(GraviteeContext.getExecutionContext(), applicationId);

        final PortalNotificationConfigEntity portalConfig = portalNotificationConfigService.findById(
            getAuthenticatedUser(),
            NotificationReferenceType.APPLICATION,
            applicationId
        );

        final List<GenericNotificationConfigEntity> emailConfigs = emailNotificationConfigs(applicationId);
        final boolean emailEnabled =
            containsEmailChannel(portalConfig.getHooks()) || emailConfigs.stream().anyMatch(config -> hasHooks(config.getHooks()));

        final Set<String> hooks = new HashSet<>(portalConfig.getHooks() != null ? portalConfig.getHooks() : List.of());
        // Keep classic portal compatibility: surface active email event hooks in the returned set.
        emailConfigs.forEach(genericNotif -> {
            if (genericNotif.getHooks() != null) {
                hooks.addAll(genericNotif.getHooks());
            }
        });
        if (emailEnabled) {
            hooks.add(EMAIL_NOTIFICATION_CHANNEL_HOOK);
        } else {
            hooks.remove(EMAIL_NOTIFICATION_CHANNEL_HOOK);
        }

        return Response.ok(hooks).build();
    }

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.APPLICATION_NOTIFICATION, acls = RolePermissionAction.UPDATE) })
    public Response update(
        @PathParam("applicationId") String applicationId,
        @NotNull(message = "Input must not be null.") NotificationInput notification
    ) {
        applicationService.findById(GraviteeContext.getExecutionContext(), applicationId);

        final List<String> incomingHooks = notification.getHooks() != null ? notification.getHooks() : List.of();
        final boolean emailEnabled = containsEmailChannel(incomingHooks);
        final List<String> portalHooks = withEmailChannel(incomingHooks, emailEnabled);
        final List<String> eventHooks = withoutEmailChannel(portalHooks);

        final PortalNotificationConfigEntity portalConfig = portalNotificationConfigService.findById(
            getAuthenticatedUser(),
            NotificationReferenceType.APPLICATION,
            applicationId
        );
        portalConfig.setHooks(portalHooks);
        portalNotificationConfigService.save(portalConfig);

        final List<GenericNotificationConfigEntity> emailConfigs = emailNotificationConfigs(applicationId);
        if (emailEnabled) {
            if (emailConfigs.isEmpty()) {
                createDefaultEmailConfig(applicationId, eventHooks);
            } else {
                emailConfigs.forEach(genericConfig -> {
                    genericConfig.setHooks(eventHooks);
                    genericNotificationConfigService.update(genericConfig);
                });
            }
        } else {
            emailConfigs.forEach(genericConfig -> {
                genericConfig.setHooks(List.of());
                genericNotificationConfigService.update(genericConfig);
            });
        }

        return Response.ok(portalHooks).build();
    }

    private List<GenericNotificationConfigEntity> emailNotificationConfigs(String applicationId) {
        return genericNotificationConfigService
            .findByReference(NotificationReferenceType.APPLICATION, applicationId)
            .stream()
            .filter(config -> DEFAULT_EMAIL_NOTIFIER_ID.equals(config.getNotifier()))
            .collect(Collectors.toList());
    }

    private void createDefaultEmailConfig(String applicationId, List<String> eventHooks) {
        UserEntity userEntity = userService.findById(GraviteeContext.getExecutionContext(), getAuthenticatedUser());
        if (userEntity.getEmail() == null || userEntity.getEmail().isEmpty()) {
            return;
        }

        GenericNotificationConfigEntity notificationConfigEntity = new GenericNotificationConfigEntity();
        notificationConfigEntity.setName("Default Mail Notifications");
        notificationConfigEntity.setReferenceType(HookScope.APPLICATION.name());
        notificationConfigEntity.setReferenceId(applicationId);
        notificationConfigEntity.setHooks(new ArrayList<>(eventHooks));
        notificationConfigEntity.setNotifier(DEFAULT_EMAIL_NOTIFIER_ID);
        notificationConfigEntity.setConfig(userEntity.getEmail());
        notificationConfigEntity.setOrganizationId(GraviteeContext.getCurrentOrganization());
        genericNotificationConfigService.create(notificationConfigEntity);
    }

    private static boolean containsEmailChannel(List<String> hooks) {
        return hooks != null && hooks.contains(EMAIL_NOTIFICATION_CHANNEL_HOOK);
    }

    private static boolean hasHooks(List<String> hooks) {
        return hooks != null && !hooks.isEmpty();
    }

    private static List<String> withoutEmailChannel(List<String> hooks) {
        return hooks
            .stream()
            .filter(hook -> !EMAIL_NOTIFICATION_CHANNEL_HOOK.equals(hook))
            .collect(Collectors.toCollection(ArrayList::new));
    }

    private static List<String> withEmailChannel(List<String> hooks, boolean emailEnabled) {
        List<String> next = withoutEmailChannel(hooks);
        if (emailEnabled) {
            next.add(EMAIL_NOTIFICATION_CHANNEL_HOOK);
        }
        return next;
    }
}
