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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.rest.api.model.MessageChannel;
import io.gravitee.rest.api.model.MessageEntity;
import io.gravitee.rest.api.model.MessageRecipientEntity;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.HttpClientService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MessageService_HttpDestinationTest {

    @InjectMocks
    private MessageServiceImpl messageService;

    @Mock
    private HttpClientService httpClientService;

    @Mock
    private AuditService auditService;

    @Mock
    private WebhookNotifierPolicy webhookNotifierPolicy;

    @Mock
    private ImportConfiguration importConfiguration;

    private final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

    @BeforeEach
    void setUp() {
        GraviteeContext.cleanContext();
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(false);
        when(webhookNotifierPolicy.getWhitelist()).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void should_refuse_an_http_message_with_a_blank_url() {
        assertThatThrownBy(() -> messageService.create(executionContext, httpMessage("   "))).isInstanceOf(InvalidDataException.class);

        verify(httpClientService, never()).request(any(), any(), anyString(), anyMap(), anyString(), anyBoolean());
    }

    @Test
    void should_refuse_an_http_message_whose_url_resolves_to_a_private_address() {
        assertThatThrownBy(() -> messageService.create(executionContext, httpMessage("http://127.0.0.1:18083/hook"))).isInstanceOf(
            UrlForbiddenException.class
        );

        verify(httpClientService, never()).request(any(), any(), anyString(), anyMap(), anyString(), anyBoolean());
    }

    @Test
    void should_send_an_http_message_to_a_public_url() {
        messageService.create(executionContext, httpMessage("https://203.0.113.10/hook"));

        verify(httpClientService).request(any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void should_send_an_http_message_to_a_private_url_when_private_destinations_are_allowed() {
        when(importConfiguration.isAllowImportFromPrivate()).thenReturn(true);

        messageService.create(executionContext, httpMessage("http://127.0.0.1:18083/hook"));

        verify(httpClientService).request(any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void should_send_an_http_message_to_a_private_url_that_matches_the_webhook_whitelist() {
        when(webhookNotifierPolicy.getWhitelist()).thenReturn(List.of("http://127.0.0.1:18083"));

        messageService.create(executionContext, httpMessage("http://127.0.0.1:18083/hook"));

        verify(httpClientService).request(any(), any(), anyString(), any(), any(), any());
    }

    private static MessageEntity httpMessage(String url) {
        MessageRecipientEntity recipient = new MessageRecipientEntity();
        recipient.setUrl(url);
        MessageEntity message = new MessageEntity();
        message.setChannel(MessageChannel.HTTP);
        message.setText("hello");
        message.setRecipient(recipient);
        return message;
    }
}
