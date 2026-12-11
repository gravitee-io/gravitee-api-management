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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.management.rest.model.ErrorEntity;
import io.gravitee.rest.api.model.NewPreRegisterUserEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class UsersResourceTest extends AbstractResourceTest {

    @Override
    protected String contextPath() {
        return "users/";
    }

    @BeforeEach
    public void init() {
        reset(userService);
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
    }

    @Test
    public void shouldCreateServiceAccountWithEmail() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setEmail("mail@fake.fake");
        newPreRegisterUserEntity.setService(true);

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    void should_return_the_user_limit_code_when_the_license_limit_is_reached() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setEmail("mail@fake.fake");
        newPreRegisterUserEntity.setLastname("Doe");

        when(userService.create(any(), any())).thenThrow(new UserLimitReachedException(3));

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
        var error = response.readEntity(ErrorEntity.class);
        assertEquals("user.limitReached", error.getTechnicalCode());
        assertEquals(Map.of("limit", "3"), error.getParameters());
        assertEquals("The license allows 3 users in this organization", error.getMessage());
    }

    @Test
    public void shouldNotCreateServiceAccountWithoutEmailLastnameOrSourceId() {
        // sourceId is resolved as sourceId -> lastname -> email; with none of the three set,
        // sourceId cannot be derived, so the request must be rejected (APIM-14832)
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setService(true);

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
        assertTrue(
            response
                .readEntity(String.class)
                .contains("a service account requires a sourceId, lastname or email to derive a unique identifier")
        );
    }

    @Test
    public void shouldNotCreateServiceAccountWithFirstname() {
        // a service account must not have a firstname, even with a usable identifier present (APIM-14832)
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setFirstname("SA");
        newPreRegisterUserEntity.setEmail("mail@fake.fake");
        newPreRegisterUserEntity.setService(true);

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
        assertTrue(response.readEntity(String.class).contains("a service account must not have a firstname"));
    }

    @Test
    public void shouldCreateServiceAccountWithLastnameOnly() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setLastname("SA_LASTNAME");
        newPreRegisterUserEntity.setService(true);

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    public void shouldCreateServiceAccountWithSourceIdOnly() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setSourceId("SA_SOURCE_ID");
        newPreRegisterUserEntity.setService(true);

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    public void shouldCreateUser() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
        newPreRegisterUserEntity.setEmail("mail@fake.fake");

        when(userService.create(any(), any())).thenReturn(new UserEntity());

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.OK_200, response.getStatus());
    }

    @Test
    public void shouldNotCreateUserWhenNoEmailProvided() {
        NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();

        final Response response = orgTarget().request().post(Entity.json(newPreRegisterUserEntity));
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
        assertTrue(response.readEntity(String.class).contains("email is required"));
    }
}
