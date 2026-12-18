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

import static io.gravitee.rest.api.model.alert.AlertReferenceType.APPLICATION;
import static io.gravitee.rest.api.model.permissions.RolePermission.APPLICATION_ALERT;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;

import io.gravitee.common.http.MediaType;
import io.gravitee.notifier.api.Notification;
import io.gravitee.rest.api.model.alert.AlertStatusEntity;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.alert.UpdateAlertTriggerEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.AlertNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationAlertNotificationNotAllowedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@Tag(name = "Application Alerts")
public class ApplicationAlertsResource extends AbstractResource {

    @Inject
    private AlertService alertService;

    @SuppressWarnings("UnresolvedRestParam")
    @PathParam("application")
    @Parameter(name = "application", hidden = true)
    private String application;

    @GET
    @Operation(
        summary = "List configured alerts of an application",
        description = "User must have the APPLICATION_ALERT[READ] permission to use this service"
    )
    @ApiResponse(
        responseCode = "200",
        description = "List of alerts",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON,
            array = @ArraySchema(schema = @Schema(implementation = AlertTriggerEntity.class))
        )
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = APPLICATION_ALERT, acls = READ) })
    public List<AlertTriggerEntity> getApplicationAlerts(@QueryParam("event_counts") @DefaultValue("true") Boolean withEventCounts) {
        return withEventCounts
            ? alertService.findByReferenceWithEventCounts(APPLICATION, application)
            : alertService.findByReference(APPLICATION, application);
    }

    @GET
    @Path("status")
    @Operation(summary = "Get alerting status", description = "User must have the MANAGEMENT_ALERT[READ] permission to use this service")
    @ApiResponse(
        responseCode = "200",
        description = "Alerting status",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AlertStatusEntity.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_ALERT, acls = READ) })
    public AlertStatusEntity getApplicationAlertsStatus() {
        return alertService.getStatus(GraviteeContext.getExecutionContext());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Create an alert for an application",
        description = "User must have the APPLICATION_ALERT[CREATE] permission to use this service. Notifications are not accepted."
    )
    @ApiResponse(
        responseCode = "200",
        description = "Alert successfully created",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AlertTriggerEntity.class))
    )
    @ApiResponse(responseCode = "400", description = "The alert contains notifications")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.APPLICATION_ALERT, acls = RolePermissionAction.CREATE) })
    public AlertTriggerEntity createApplicationAlert(@Valid @NotNull final NewAlertTriggerEntity alertEntity) {
        alertEntity.setReferenceType(APPLICATION);
        alertEntity.setReferenceId(application);
        checkNotifications(alertEntity.getNotifications(), List.of());
        return alertService.create(GraviteeContext.getExecutionContext(), alertEntity);
    }

    @Path("{alert}")
    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Update an alert for an application",
        description = "User must have the APPLICATION_ALERT[UPDATE] permission to use this service. " +
            "The notifications of the alert can be kept or removed, not added or changed. " +
            "Only the default email and the webhook of the alert are sent: other kept notifications are not sent."
    )
    @ApiResponse(
        responseCode = "200",
        description = "Alert successfully updated",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AlertTriggerEntity.class))
    )
    @ApiResponse(responseCode = "400", description = "The notifications of the alert are added or changed")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.APPLICATION_ALERT, acls = RolePermissionAction.UPDATE) })
    public AlertTriggerEntity updateApplicationAlert(
        @PathParam("alert") String alert,
        @Valid @NotNull final UpdateAlertTriggerEntity alertEntity
    ) {
        alertEntity.setId(alert);
        alertEntity.setReferenceType(APPLICATION);
        alertEntity.setReferenceId(application);
        checkNotifications(alertEntity.getNotifications(), findNotificationsOfApplicationAlert(alert));
        return alertService.update(GraviteeContext.getExecutionContext(), alertEntity);
    }

    @Path("{alert}")
    @DELETE
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Delete an alert for an application",
        description = "User must have the APPLICATION_ALERT[DELETE] permission to use this service"
    )
    @ApiResponse(
        responseCode = "204",
        description = "Alert successfully deleted",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = AlertTriggerEntity.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.APPLICATION_ALERT, acls = RolePermissionAction.DELETE) })
    public void deleteApplicationAlert(@PathParam("alert") String alert) {
        alertService.delete(alert, application);
    }

    private List<Notification> findNotificationsOfApplicationAlert(String alertId) {
        AlertTriggerEntity stored = alertService.findById(alertId);
        if (stored.getReferenceType() != APPLICATION || !application.equals(stored.getReferenceId())) {
            throw new AlertNotFoundException(alertId);
        }
        return stored.getNotifications() == null ? List.of() : stored.getNotifications();
    }

    private void checkNotifications(List<Notification> requested, List<Notification> stored) {
        if (requested == null) {
            return;
        }
        List<Notification> remaining = new ArrayList<>(stored);
        for (Notification notification : requested) {
            Notification kept = remaining
                .stream()
                .filter(candidate -> isSame(candidate, notification))
                .findFirst()
                .orElseThrow(() -> new ApplicationAlertNotificationNotAllowedException(application));
            remaining.remove(kept);
        }
    }

    private static boolean isSame(Notification stored, Notification requested) {
        return (
            requested != null &&
            Objects.equals(stored.getType(), requested.getType()) &&
            Objects.equals(stored.getConfiguration(), requested.getConfiguration()) &&
            describePeriods(stored).equals(describePeriods(requested))
        );
    }

    // Period does not implement equals
    private static List<List<Object>> describePeriods(Notification notification) {
        return notification.getPeriods() == null
            ? List.of()
            : notification
                .getPeriods()
                .stream()
                .map(period ->
                    period == null
                        ? null
                        : Arrays.<Object>asList(period.getDays(), period.getZoneId(), period.getBeginHour(), period.getEndHour())
                )
                .toList();
    }
}
