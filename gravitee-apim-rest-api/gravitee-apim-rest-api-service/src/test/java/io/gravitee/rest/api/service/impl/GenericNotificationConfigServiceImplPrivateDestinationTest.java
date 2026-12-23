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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.gravitee.repository.management.api.GenericNotificationConfigRepository;
import io.gravitee.rest.api.model.notification.GenericNotificationConfigEntity;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;

@ExtendWith(MockitoExtension.class)
class GenericNotificationConfigServiceImplPrivateDestinationTest {

    @InjectMocks
    private GenericNotificationConfigServiceImpl service;

    @Mock
    private GenericNotificationConfigRepository genericNotificationConfigRepository;

    @Mock
    private ImportConfiguration importConfiguration;

    @BeforeEach
    void setUp() throws Exception {
        service.webhookNotifierPolicy = new WebhookNotifierPolicy(new MockEnvironment());
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
        lenient()
            .when(genericNotificationConfigRepository.create(any()))
            .thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void should_reject_a_webhook_url_that_resolves_to_a_private_address() {
        assertThatThrownBy(() -> service.create(webhook("http://127.0.0.1:18083/hooks"))).isInstanceOf(UrlForbiddenException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void should_reject_a_null_or_blank_webhook_config(String config) {
        assertThatThrownBy(() -> service.create(webhook(config))).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_accept_a_private_webhook_url_when_private_destinations_are_allowed() {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(true);

        assertThat(service.create(webhook("http://127.0.0.1:18083/hooks")).getConfig()).isEqualTo("http://127.0.0.1:18083/hooks");
    }

    @Test
    void should_accept_a_private_webhook_url_that_matches_the_webhook_whitelist() {
        service.webhookNotifierPolicy = new WebhookNotifierPolicy(
            new MockEnvironment().withProperty("notifiers.webhook.whitelist[0]", "http://127.0.0.1:18083")
        );

        assertThat(service.create(webhook("http://127.0.0.1:18083/hooks")).getConfig()).isEqualTo("http://127.0.0.1:18083/hooks");
    }

    private static GenericNotificationConfigEntity webhook(String url) {
        return GenericNotificationConfigEntity.builder()
            .name("webhook")
            .referenceType("API")
            .referenceId("api-id")
            .notifier("default-webhook")
            .config(url)
            .hooks(List.of("API_STARTED"))
            .organizationId("DEFAULT")
            .build();
    }
}
