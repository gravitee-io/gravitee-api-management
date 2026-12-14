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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.UpdateApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.UserGroup;
import io.gravitee.rest.api.rest.security.StoredImageResponse;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

public class ApplicationResourceTest extends AbstractResourceTest {

    @Override
    protected String contextPath() {
        return "applications/123";
    }

    @Test
    public void should_not_update_application_having_unsupported_picture() {
        var entity = UpdateApplicationEntity.builder()
            .name("My beautiful application")
            .description("my description")
            .settings(new ApplicationSettings())
            .picture("data:image/svg+xml;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
            .build();

        final Response response = envTarget().request().put(Entity.json(entity));
        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            soft
                .assertThat(response.readEntity(String.class))
                .contains("Invalid image format : Image mime-type image/svg+xml is not allowed");
        });
    }

    @Test
    public void should_not_update_application_having_unsupported_background() {
        var entity = UpdateApplicationEntity.builder()
            .name("My beautiful application")
            .description("my description")
            .settings(new ApplicationSettings())
            .background("data:image/svg+xml;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
            .build();

        final Response response = envTarget().request().put(Entity.json(entity));
        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            soft
                .assertThat(response.readEntity(String.class))
                .contains("Invalid image format : Image mime-type image/svg+xml is not allowed");
        });
    }

    @Test
    public void should_update_application() {
        var entity = UpdateApplicationEntity.builder()
            .name("My beautiful application")
            .description("my description")
            .settings(new ApplicationSettings())
            .picture("data:image/png;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
            .background("data:image/png;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
            .build();
        ConsoleConfigEntity config = getConsoleConfigEntity(false);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(applicationService.update(any(), eq("123"), eq(entity))).thenReturn(ApplicationEntity.builder().id("123").build());

        final Response response = envTarget().request().put(Entity.json(entity));
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
    }

    @Test
    public void should_refuse_archiving_while_a_federated_close_cannot_be_confirmed() {
        doThrow(new ValidationDomainException("The provider could not remove the access: the subscription is still active"))
            .when(applicationService)
            .archive(any(), eq("123"));

        final Response response = envTarget().request().delete();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
        assertThat(response.readEntity(String.class)).contains(
            "The provider could not remove the access: the subscription is still active"
        );
    }

    private static ConsoleConfigEntity getConsoleConfigEntity(boolean userGroupRequired) {
        ConsoleConfigEntity config = new ConsoleConfigEntity();
        UserGroup userGroup = new UserGroup();
        userGroup.setRequired(new Enabled(userGroupRequired));
        config.setUserGroup(userGroup);
        return config;
    }

    @Test
    public void should_serve_a_stored_png_picture_inline() {
        givenStoredPicture("image/png");

        final Response response = envTarget("/picture").request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("image/png");
        assertThat(response.getHeaderString("Content-Disposition")).isNull();
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo(StoredImageResponse.CONTENT_SECURITY_POLICY);
    }

    @Test
    public void should_serve_a_stored_picture_of_another_type_as_an_attachment() {
        givenStoredPicture("text/html");

        final Response response = envTarget("/picture").request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("application/octet-stream");
        assertThat(response.getHeaderString("Content-Disposition")).isEqualTo("attachment");
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo(StoredImageResponse.CONTENT_SECURITY_POLICY);
    }

    private void givenStoredPicture(String type) {
        InlinePictureEntity picture = new InlinePictureEntity();
        picture.setContent("content".getBytes());
        picture.setType(type);
        when(applicationService.getPicture(any(), eq("123"))).thenReturn(picture);
    }
}
