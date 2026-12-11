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
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * @author GraviteeSource Team
 */
public class PortalResourceTest extends AbstractResourceTest {

    @Override
    protected String contextPath() {
        return "portal";
    }

    @BeforeEach
    public void init() {
        reset(configService);
    }

    @Test
    public void should_save_a_valid_previous_key_expiry() {
        final Response response = envTarget()
            .request()
            .post(Entity.json("{\"plan\": {\"security\": {\"apiKeyRenewal\": {\"previousKeyExpiry\": \"P14D\"}}}}"));

        assertEquals(OK_200, response.getStatus(), response.readEntity(String.class));
        ArgumentCaptor<PortalSettingsEntity> saved = ArgumentCaptor.forClass(PortalSettingsEntity.class);
        verify(configService).save(any(ExecutionContext.class), saved.capture());
        assertEquals("P14D", saved.getValue().getPlan().getSecurity().getApiKeyRenewal().getPreviousKeyExpiry());
    }

    @Test
    public void should_return_400_when_the_previous_key_expiry_is_not_a_duration() {
        final Response response = envTarget()
            .request()
            .post(Entity.json("{\"plan\": {\"security\": {\"apiKeyRenewal\": {\"previousKeyExpiry\": \"banana\"}}}}"));

        assertEquals(BAD_REQUEST_400, response.getStatus(), response.readEntity(String.class));
        verify(configService, never()).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }

    @Test
    public void should_return_400_when_the_previous_key_expiry_exceeds_the_maximum() {
        final Response response = envTarget()
            .request()
            .post(Entity.json("{\"plan\": {\"security\": {\"apiKeyRenewal\": {\"previousKeyExpiry\": \"P31D\"}}}}"));

        assertEquals(BAD_REQUEST_400, response.getStatus(), response.readEntity(String.class));
        verify(configService, never()).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }

    @Test
    public void should_return_400_when_the_api_key_renewal_settings_are_null() {
        final Response response = envTarget().request().post(Entity.json("{\"plan\": {\"security\": {\"apiKeyRenewal\": null}}}"));

        assertEquals(BAD_REQUEST_400, response.getStatus(), response.readEntity(String.class));
        verify(configService, never()).save(any(ExecutionContext.class), any(PortalSettingsEntity.class));
    }
}
