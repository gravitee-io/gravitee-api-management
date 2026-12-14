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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.rest.security.StoredImageResponse;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

public class UserResource_AvatarTest extends AbstractResourceTest {

    private static final String USER_ID = "test-user";

    @Override
    protected String contextPath() {
        return "users/" + USER_ID + "/avatar";
    }

    @Test
    public void should_serve_a_stored_avatar_of_another_type_as_an_attachment() {
        InlinePictureEntity avatar = new InlinePictureEntity();
        avatar.setContent("content".getBytes());
        avatar.setType("text/html");
        when(userService.getPicture(any(), eq(USER_ID))).thenReturn(avatar);

        final Response response = orgTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("application/octet-stream");
        assertThat(response.getHeaderString("Content-Disposition")).isEqualTo("attachment");
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo(StoredImageResponse.CONTENT_SECURITY_POLICY);
    }
}
