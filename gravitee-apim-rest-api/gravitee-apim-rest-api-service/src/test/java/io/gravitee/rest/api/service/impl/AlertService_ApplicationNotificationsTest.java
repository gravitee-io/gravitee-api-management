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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import freemarker.template.Template;
import io.gravitee.alert.api.trigger.Trigger;
import io.gravitee.alert.api.trigger.TriggerProvider;
import io.gravitee.notifier.api.Notification;
import io.gravitee.notifier.api.freemarker.SecureFreemarkerConfiguration;
import io.gravitee.repository.management.model.AlertTrigger;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.alert.NewAlertTriggerEntity;
import io.gravitee.rest.api.model.notification.NotificationTemplateEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.notification.AlertHook;
import io.gravitee.rest.api.service.notification.HookScope;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AlertService_ApplicationNotificationsTest extends AlertServiceTest {

    private static final String SAVED_EMAIL =
        "{\"from\":\"from@example.com\",\"to\":\"saved@example.com\",\"subject\":\"Saved ${api.name}\",\"body\":\"Saved ${api.primaryOwner.email}\"}";

    @BeforeEach
    void enableAlerting() throws Exception {
        setup();
        lenient()
            .when(parameterService.findAsBoolean(executionContext, Key.ALERT_ENABLED, ParameterReferenceType.ORGANIZATION))
            .thenReturn(true);
        lenient().when(alertTriggerProviderManager.findAll()).thenReturn(List.of(mock(TriggerProvider.class)));
        lenient()
            .when(alertTriggerRepository.create(any()))
            .thenAnswer(invocation -> invocation.getArgument(0));
        lenient()
            .when(
                notificationTemplateService.findByHookAndScope(
                    executionContext.getOrganizationId(),
                    AlertHook.CONSUMER_HTTP_STATUS.name(),
                    HookScope.TEMPLATES_FOR_ALERT.name()
                )
            )
            .thenReturn(Set.of(template("Status of ${alert.name}", "Status body ${application.name}")));
        lenient()
            .when(
                notificationTemplateService.findByHookAndScope(
                    executionContext.getOrganizationId(),
                    AlertHook.CONSUMER_RESPONSE_TIME.name(),
                    HookScope.TEMPLATES_FOR_ALERT.name()
                )
            )
            .thenReturn(Set.of(template("Response time of ${alert.name}", "Response time body ${application.name}")));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "Plain description with \"quotes\", \\ and accents é",
            "${api.primaryOwner.email}",
            "#{1 + 1}",
            "[=api.name]",
            "<#if true>a</#if>",
            "[#if true]a[/#if]",
            "<#-- comment -->",
            "<@macro/>",
            "$\\{api.name}",
        }
    )
    void should_send_the_webhook_body_as_saved(String description) throws Exception {
        String savedBody = objectMapper.writeValueAsString(Map.of("description", description, "statusCode", "500"));

        Notification sent = singleSent(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, webhook(savedBody)));

        assertThat(sent.getType()).isEqualTo("webhook-notifier");
        assertThat(objectMapper.readTree(render(configuration(sent).get("body").asText()))).isEqualTo(objectMapper.readTree(savedBody));
    }

    @Test
    void should_send_the_webhook_url_method_and_headers_as_saved() throws Exception {
        Notification saved = webhook("{\"description\":\"d\"}");
        ObjectNode savedConfiguration = (ObjectNode) objectMapper.readTree(saved.getConfiguration());
        savedConfiguration.put("url", "https://example.com/${api.name}");

        Notification sent = singleSent(
            createApplicationAlert(
                ApplicationAlertServiceImpl.STATUS_ALERT,
                notification("webhook-notifier", savedConfiguration.toString())
            )
        );

        ObjectNode sentConfiguration = configuration(sent);
        sentConfiguration.remove("body");
        savedConfiguration.remove("body");
        assertThat(sentConfiguration).isEqualTo(savedConfiguration);
    }

    @Test
    void should_send_a_webhook_without_body() throws Exception {
        String saved = "{\"method\":\"GET\",\"url\":\"https://example.com/hook\",\"headers\":[]}";

        Notification sent = singleSent(
            createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("webhook-notifier", saved))
        );

        assertThat(configuration(sent)).isEqualTo(objectMapper.readTree(saved));
    }

    @Test
    void should_send_the_numbers_of_a_webhook_body_as_saved() throws Exception {
        String savedBody = "{\"amount\":0.1000000000000000055511151231257827,\"total\":10.0,\"count\":12345678901234567890}";

        Notification sent = singleSent(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, webhook(savedBody)));

        assertThat(render(configuration(sent).get("body").asText())).isEqualTo(savedBody);
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "\"\"", "\"  \"" })
    void should_send_a_webhook_whose_body_is_empty(String body) throws Exception {
        String saved = "{\"method\":\"HEAD\",\"url\":\"https://example.com/hook\",\"headers\":[],\"body\":" + body + "}";

        Notification sent = singleSent(
            createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("webhook-notifier", saved))
        );

        assertThat(configuration(sent)).isEqualTo(objectMapper.readTree(saved));
    }

    @ParameterizedTest
    @ValueSource(strings = { "5", "{}", "[]", "true" })
    void should_not_send_a_webhook_whose_body_is_not_text(String body) throws Exception {
        String saved = "{\"method\":\"POST\",\"url\":\"https://example.com/hook\",\"headers\":[],\"body\":" + body + "}";

        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("webhook-notifier", saved)))
        ).isEmpty();
    }

    @Test
    void should_not_send_a_webhook_without_configuration() throws Exception {
        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("webhook-notifier", null)))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Owner: ${api.primaryOwner.email}", "{\"description\":\"d\"} ${api.primaryOwner.email}", "{\"description\":" })
    void should_not_send_a_webhook_whose_body_is_not_json(String body) throws Exception {
        assertThat(sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, webhook(body)))).isEmpty();
    }

    @Test
    void should_not_send_a_webhook_whose_configuration_is_not_an_object() throws Exception {
        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("webhook-notifier", "[]")))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "slack-notifier", "email-notifier", "Webhook-Notifier" })
    void should_not_send_other_notifiers(String type) throws Exception {
        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification(type, SAVED_EMAIL)))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { ApplicationAlertServiceImpl.STATUS_ALERT, ApplicationAlertServiceImpl.RESPONSE_TIME_ALERT })
    void should_send_the_default_email_with_the_alert_template_to_the_saved_recipients(String alertType) throws Exception {
        Notification sent = singleSent(createApplicationAlert(alertType, notification("default-email", SAVED_EMAIL)));

        String expected = ApplicationAlertServiceImpl.STATUS_ALERT.equals(alertType) ? "Status" : "Response time";
        JsonNode configuration = configuration(sent);
        assertThat(sent.getType()).isEqualTo("email-notifier");
        assertThat(configuration.get("to").asText()).isEqualTo("saved@example.com");
        assertThat(configuration.get("from").asText()).isEqualTo("from@example.com");
        assertThat(configuration.get("subject").asText()).isEqualTo("[Gravitee.io " + expected + " of ${alert.name}]");
        assertThat(configuration.get("body").asText()).isEqualTo(expected + " body ${application.name}");
    }

    @Test
    void should_not_send_the_default_email_without_an_alert_template() throws Exception {
        assertThat(sentNotifications(createApplicationAlert("API", notification("default-email", SAVED_EMAIL)))).isEmpty();
    }

    @Test
    void should_send_the_default_email_only_to_the_saved_recipients_without_template_characters() throws Exception {
        String saved =
            "{\"from\":\"from@example.com\",\"to\":\"one@example.com, ${api.primaryOwner.email};two@example.com #{1} <#if true>a</#if> [=api.name] x$y@example.com\"}";

        Notification sent = singleSent(
            createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("default-email", saved))
        );

        assertThat(configuration(sent).get("to").asText()).isEqualTo("one@example.com,two@example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = { "${api.primaryOwner.email}", "#{1}", "<#if true>a</#if>", "[=api.name]", " ", "" })
    void should_not_send_the_default_email_when_no_saved_recipient_is_left(String to) throws Exception {
        String saved = objectMapper.writeValueAsString(Map.of("from", "from@example.com", "to", to));

        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("default-email", saved)))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "${api.primaryOwner.email}@example.com", "#{1}@example.com", "<#if true>a</#if>", "[=api.name]" })
    void should_not_send_the_default_email_when_the_saved_sender_has_template_characters(String from) throws Exception {
        String saved = objectMapper.writeValueAsString(Map.of("from", from, "to", "saved@example.com"));

        assertThat(
            sentNotifications(createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("default-email", saved)))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "\"saved@example.com\"", "null" })
    void should_not_send_an_unreadable_default_email(String configuration) throws Exception {
        assertThat(
            sentNotifications(
                createApplicationAlert(ApplicationAlertServiceImpl.STATUS_ALERT, notification("default-email", configuration))
            )
        ).isEmpty();
    }

    @Test
    void should_ignore_a_missing_notification() throws Exception {
        List<Notification> notifications = new ArrayList<>();
        notifications.add(null);
        notifications.add(notification("default-email", SAVED_EMAIL));
        NewAlertTriggerEntity alert = createApplicationAlert(
            ApplicationAlertServiceImpl.STATUS_ALERT,
            notification("default-email", SAVED_EMAIL)
        );
        alert.setNotifications(notifications);

        assertThat(sentNotifications(alert)).extracting(Notification::getType).containsExactly("email-notifier");
    }

    @Test
    void should_send_the_notifications_of_an_api_alert_as_saved() throws Exception {
        String body = "{\"description\":\"${api.name}\"}";
        NewAlertTriggerEntity alert = alert(
            AlertReferenceType.API,
            ApplicationAlertServiceImpl.STATUS_ALERT,
            webhook(body),
            notification("slack-notifier", "{}"),
            notification("default-email", SAVED_EMAIL)
        );

        List<Notification> sent = sentNotifications(alert);

        assertThat(sent).extracting(Notification::getType).containsExactly("webhook-notifier", "slack-notifier", "email-notifier");
        assertThat(configuration(sent.get(0)).get("body").asText()).isEqualTo(body);
        assertThat(configuration(sent.get(2)).get("body").asText()).isEqualTo("Saved ${api.primaryOwner.email}");
    }

    @Test
    void should_send_the_same_notifications_when_resyncing() throws Exception {
        when(environmentService.findById(executionContext.getEnvironmentId())).thenReturn(
            EnvironmentEntity.builder().id(executionContext.getEnvironmentId()).organizationId(executionContext.getOrganizationId()).build()
        );
        NewAlertTriggerEntity alert = alert(
            AlertReferenceType.APPLICATION,
            ApplicationAlertServiceImpl.STATUS_ALERT,
            webhook("{\"description\":\"${api.primaryOwner.email}\"}"),
            notification("slack-notifier", "{}"),
            notification("default-email", SAVED_EMAIL)
        );
        when(alertTriggerRepository.findAll()).thenReturn(Set.of(enabled(getAlertTriggerFromNew(alert))));

        connectionListener().doOnConnect();

        var pushed = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider).register(pushed.capture());
        List<Notification> sent = pushed.getValue().getNotifications();
        assertThat(sent).extracting(Notification::getType).containsExactly("webhook-notifier", "email-notifier");
        assertThat(objectMapper.readTree(render(configuration(sent.get(0)).get("body").asText())).get("description").asText()).isEqualTo(
            "${api.primaryOwner.email}"
        );
        assertThat(configuration(sent.get(1)).get("body").asText()).isEqualTo("Status body ${application.name}");
    }

    @Test
    void should_keep_the_saved_notifications() throws Exception {
        NewAlertTriggerEntity alert = alert(
            AlertReferenceType.APPLICATION,
            ApplicationAlertServiceImpl.STATUS_ALERT,
            notification("slack-notifier", "{}"),
            notification("default-email", SAVED_EMAIL)
        );

        var created = alertService.create(executionContext, alert);

        assertThat(created.getNotifications()).extracting(Notification::getType).containsExactly("slack-notifier", "default-email");
        assertThat(objectMapper.readTree(created.getNotifications().get(1).getConfiguration())).isEqualTo(
            objectMapper.readTree(SAVED_EMAIL)
        );
    }

    private NewAlertTriggerEntity createApplicationAlert(String alertType, Notification notification) {
        return alert(AlertReferenceType.APPLICATION, alertType, notification);
    }

    private NewAlertTriggerEntity alert(AlertReferenceType referenceType, String alertType, Notification... notifications) {
        NewAlertTriggerEntity alert = getNewAlertTriggerEntity();
        alert.setReferenceType(referenceType);
        alert.setType(alertType);
        alert.setEnabled(true);
        alert.setNotifications(List.of(notifications));
        return alert;
    }

    private List<Notification> sentNotifications(NewAlertTriggerEntity alert) {
        alertService.create(executionContext, alert);
        var pushed = ArgumentCaptor.forClass(Trigger.class);
        verify(triggerProvider).register(pushed.capture());
        return pushed.getValue().getNotifications();
    }

    private Notification singleSent(NewAlertTriggerEntity alert) {
        List<Notification> sent = sentNotifications(alert);
        assertThat(sent).hasSize(1);
        return sent.get(0);
    }

    private ObjectNode configuration(Notification notification) throws Exception {
        return (ObjectNode) objectMapper.readTree(notification.getConfiguration());
    }

    private Notification webhook(String body) throws Exception {
        ObjectNode configuration = objectMapper.createObjectNode();
        configuration.put("method", "POST");
        configuration.put("url", "https://example.com/hook");
        configuration.putArray("headers").addObject().put("name", "Content-Type").put("value", "application/json");
        configuration.put("body", body);
        return notification("webhook-notifier", objectMapper.writeValueAsString(configuration));
    }

    private static Notification notification(String type, String configuration) {
        Notification notification = new Notification();
        notification.setType(type);
        notification.setConfiguration(configuration);
        notification.setPeriods(List.of());
        return notification;
    }

    private static NotificationTemplateEntity template(String title, String content) {
        NotificationTemplateEntity template = new NotificationTemplateEntity();
        template.setTitle(title);
        template.setContent(content);
        return template;
    }

    private static AlertTrigger enabled(AlertTrigger trigger) {
        trigger.setEnabled(true);
        return trigger;
    }

    private static String render(String body) throws Exception {
        StringWriter rendered = new StringWriter();
        new Template("body", body, SecureFreemarkerConfiguration.create()).process(
            Map.of("api", Map.of("name", "rendered", "primaryOwner", Map.of("email", "owner@example.com"))),
            rendered
        );
        return rendered.toString();
    }

    private TriggerProvider.OnConnectionListener connectionListener() {
        var listeners = ArgumentCaptor.forClass(TriggerProvider.Listener.class);
        verify(triggerProvider, atLeastOnce()).addListener(listeners.capture());
        return listeners
            .getAllValues()
            .stream()
            .filter(TriggerProvider.OnConnectionListener.class::isInstance)
            .map(TriggerProvider.OnConnectionListener.class::cast)
            .reduce((first, second) -> second)
            .orElseThrow();
    }
}
