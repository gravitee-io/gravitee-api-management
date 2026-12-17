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

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.notifier.api.Notification;
import io.gravitee.rest.api.model.alert.AlertTriggerEntity;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.alert.UpdateAlertTriggerEntity;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApplicationAlertsResourceTest extends AbstractResourceTest {

    private static final String APPLICATION = "my-application";
    private static final String ALERT = "my-alert";
    private static final String STORED_NOTIFICATION = notification("webhook-notifier", "https://example.com/stored");

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION + "/alerts/";
    }

    @BeforeEach
    void init() {
        reset(alertService);
    }

    @Nested
    class Create {

        @Test
        void should_create_an_alert_without_notifications() {
            assertThat(post("[]").getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(post("null").getStatus()).isEqualTo(NO_CONTENT_204);
            verify(alertService, times(2)).create(any(), any(NewAlertTriggerEntity.class));
        }

        @Test
        void should_refuse_a_notification() {
            Response response = post("[" + STORED_NOTIFICATION + "]");

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            assertThat(response.readEntity(String.class)).contains("alert.application.notification.notAllowed");
            verify(alertService, never()).create(any(), any(NewAlertTriggerEntity.class));
        }

        private Response post(String notifications) {
            return envTarget().request().post(Entity.json(alert(notifications)));
        }
    }

    @Nested
    class Update {

        @BeforeEach
        void init() {
            givenStoredAlert(APPLICATION);
        }

        @Test
        void should_update_an_alert_when_notifications_are_unchanged() {
            assertThat(put("[" + STORED_NOTIFICATION + "]").getStatus()).isEqualTo(NO_CONTENT_204);
            verify(alertService).update(any(), any(UpdateAlertTriggerEntity.class));
        }

        @Test
        void should_update_an_alert_when_notifications_are_removed() {
            assertThat(put("[]").getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(put("null").getStatus()).isEqualTo(NO_CONTENT_204);
            verify(alertService, times(2)).update(any(), any(UpdateAlertTriggerEntity.class));
        }

        @Test
        void should_refuse_a_changed_configuration() {
            assertRefused("[" + notification("webhook-notifier", "https://example.com/other") + "]");
        }

        @Test
        void should_refuse_a_changed_type() {
            assertRefused("[" + notification("slack-notifier", "https://example.com/stored") + "]");
        }

        @Test
        void should_refuse_an_additional_notification() {
            assertRefused("[" + STORED_NOTIFICATION + "," + notification("slack-notifier", "https://example.com/other") + "]");
        }

        @Test
        void should_refuse_a_null_notification() {
            assertRefused("[null]");
        }

        @Test
        void should_refuse_notifications_when_none_is_stored() {
            AlertTriggerEntity stored = mock(AlertTriggerEntity.class);
            when(stored.getReferenceId()).thenReturn(APPLICATION);
            when(alertService.findById(ALERT)).thenReturn(stored);

            assertRefused("[" + STORED_NOTIFICATION + "]");
        }

        @Test
        void should_not_find_the_alert_of_another_application() {
            givenStoredAlert("another-application");

            assertThat(put("[" + STORED_NOTIFICATION + "]").getStatus()).isEqualTo(NOT_FOUND_404);
            verify(alertService, never()).update(any(), any(UpdateAlertTriggerEntity.class));
        }

        @Test
        void should_not_find_an_unreadable_alert() {
            when(alertService.findById(ALERT)).thenReturn(null);

            assertThat(put("[" + STORED_NOTIFICATION + "]").getStatus()).isEqualTo(NOT_FOUND_404);
            verify(alertService, never()).update(any(), any(UpdateAlertTriggerEntity.class));
        }

        private void assertRefused(String notifications) {
            assertThat(put(notifications).getStatus()).isEqualTo(BAD_REQUEST_400);
            verify(alertService, never()).update(any(), any(UpdateAlertTriggerEntity.class));
        }

        private Response put(String notifications) {
            return envTarget(ALERT).request().put(Entity.json(alert(notifications)));
        }

        private void givenStoredAlert(String applicationId) {
            Notification notification = new Notification();
            notification.setType("webhook-notifier");
            notification.setConfiguration("{\"url\":\"https://example.com/stored\"}");
            AlertTriggerEntity stored = mock(AlertTriggerEntity.class);
            when(stored.getReferenceId()).thenReturn(applicationId);
            when(stored.getNotifications()).thenReturn(List.of(notification));
            when(alertService.findById(ALERT)).thenReturn(stored);
        }
    }

    private static String notification(String type, String url) {
        return "{\"type\":\"%s\",\"configuration\":{\"url\":\"%s\"}}".formatted(type, url);
    }

    private static String alert(String notifications) {
        return "{\"name\":\"alert\",\"type\":\"METRICS_RATE\",\"source\":\"REQUEST\",\"severity\":\"INFO\",\"notifications\":%s}".formatted(
            notifications
        );
    }
}
