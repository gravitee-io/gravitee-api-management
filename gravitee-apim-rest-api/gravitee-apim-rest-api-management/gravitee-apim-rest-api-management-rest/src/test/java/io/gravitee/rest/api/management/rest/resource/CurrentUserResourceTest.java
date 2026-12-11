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
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.Group;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.UpdateUserEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.rest.security.StoredImageResponse;
import io.gravitee.rest.api.service.common.JWTHelper;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * Unit tests for <code>CurrentUserResource</code> class.
 * @author Raphaël CALABRO (ddaeke-github [at] yahoo [dot] fr)
 * @author GraviteeSource Team
 */
public class CurrentUserResourceTest extends AbstractResourceTest {

    private static final String ID = "040f6a20-9fc2-429f-8f6a-209fc2629f8d";
    private static final String ROLE_ID = "role_id";
    private static final String ORG = "MY-ORG";
    private static final String ENV = "environment";
    private static final String GROUP_ID = "group-id";
    private static final String GROUP_NAME = "group-name";

    @AfterAll
    public static void afterClass() {
        // Clean up Spring security context.
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_THREADLOCAL);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected String contextPath() {
        return "user";
    }

    @Test
    public void shouldBeAbleToGetCurrentUser() {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        assertThat(userDetails.getPassword()).isNotNull();

        Date now = new Date();
        setCurrentUserDetails(now, userDetails);

        final Response response = orgTarget().request().get();

        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);

        JsonNode returnUserDetails = response.readEntity(JsonNode.class);
        assertThat(returnUserDetails).isNotNull();
        assertThat(returnUserDetails.get("created_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("updated_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("last_connection_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("organizationId").asText()).isEqualTo(ORG);
    }

    @Test
    public void shouldGetCurrentUserGroupsByEnvironment() throws TechnicalException {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setId(ID);

        Date now = new Date();
        setCurrentUserDetails(now, userDetails);

        when(
            membershipService.getMembershipsByMemberAndReference(MembershipMemberType.USER, USER_NAME, MembershipReferenceType.GROUP)
        ).thenReturn(
            Set.of(
                MembershipEntity.builder()
                    .id("id")
                    .memberId(ID)
                    .memberType(MembershipMemberType.USER)
                    .referenceId(GROUP_ID)
                    .referenceType(MembershipReferenceType.GROUP)
                    .roleId(ROLE_ID)
                    .build()
            )
        );

        when(environmentService.findByUser(anyString(), anyString())).thenReturn(
            List.of(EnvironmentEntity.builder().id(ENV).organizationId(ORG).build())
        );
        when(groupRepository.findAllByEnvironment(ENV)).thenReturn(Set.of(Group.builder().id(GROUP_ID).name(GROUP_NAME).build()));

        final Response response = orgTarget().request().get();

        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);

        JsonNode returnUserDetails = response.readEntity(JsonNode.class);
        assertThat(returnUserDetails).isNotNull();

        JsonNode groupsByEnvironment = returnUserDetails.get("groupsByEnvironment");
        JsonNode environmentGroupsNode = groupsByEnvironment.get(ENV);
        List<String> environmentGroupsList = new ArrayList<>();
        if (environmentGroupsNode.isArray()) {
            for (JsonNode node : environmentGroupsNode) {
                environmentGroupsList.add(node.asText());
            }
        }
        assertThat(environmentGroupsList).isNotNull().containsExactly("group-name");
    }

    @Test
    public void shouldBeAbleToGetCurrentUserEvenIfItsPasswordIsErased() {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.eraseCredentials();
        assertThat(userDetails.getPassword()).isNull();

        Date now = new Date();
        setCurrentUserDetails(now, userDetails);

        final Response response = orgTarget().request().get();

        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);

        JsonNode returnUserDetails = response.readEntity(JsonNode.class);
        assertThat(returnUserDetails).isNotNull();
        assertThat(returnUserDetails.get("created_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("updated_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("last_connection_at").asLong()).isEqualTo(now.getTime());
        assertThat(returnUserDetails.get("organizationId").asText()).isEqualTo(ORG);
    }

    @Test
    public void shouldBeAbleToDeleteCurrentUser() {
        Mockito.reset(userService);

        final Authentication authentication = mock(Authentication.class);
        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());

        when(authentication.getPrincipal()).thenReturn(userDetails);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        final Response response = orgTarget().request().delete();

        verify(userService, times(1)).delete(any(), eq(USER_NAME));
        assertThat(response).isNotNull();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NO_CONTENT_204);
    }

    @Test
    public void shouldSendACloudSessionToItsLogoutPageWhenItsUserDeletesTheirAccount() {
        Mockito.reset(userService);
        final Authentication authentication = mock(Authentication.class);
        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setLogoutUrl("https://ai-hub.gravitee.io/logout");
        when(authentication.getPrincipal()).thenReturn(userDetails);
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_GLOBAL);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
        // The test container swaps in a plain principal whenever the user is resolved: the Cloud one is back for the deletion
        doAnswer(invocation -> {
            SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
            return null;
        })
            .when(userService)
            .delete(any(), eq(USER_NAME));

        final Response response = orgTarget().request().delete();

        verify(userService, times(1)).delete(any(), eq(USER_NAME));
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(JsonNode.class).get("redirectUrl").asText()).isEqualTo("https://ai-hub.gravitee.io/logout");
    }

    @Test
    public void shouldSendACloudSessionToItsLogoutPageOnLogout() {
        final Authentication authentication = mock(Authentication.class);
        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setLogoutUrl("https://ai-hub.gravitee.io/logout");
        when(authentication.getPrincipal()).thenReturn(userDetails);
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_GLOBAL);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        final Response response = orgTarget().path("/logout").request().post(null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(JsonNode.class).get("redirectUrl").asText()).isEqualTo("https://ai-hub.gravitee.io/logout");
    }

    @Test
    public void shouldNotRedirectASessionThatDoesNotComeFromCloudOnLogout() {
        final Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList()));
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_GLOBAL);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        final Response response = orgTarget().path("/logout").request().post(null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(String.class)).isEmpty();
    }

    @Test
    public void shouldReturn401WithNoAuthAtLogin() {
        Mockito.reset(userService);

        final Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(null);

        SecurityContextHolder.setContext(new SecurityContextImpl(null));

        final Response response = orgTarget().path("/login").request().post(null);
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        assertThat(response.readEntity(Object.class)).isNull();
    }

    @Test
    public void shouldLoginWithBasicAuthentication() {
        Mockito.reset(userService);
        authenticateAtLogin();

        final Response response = orgTarget()
            .path("/login")
            .request()
            .header(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString((USER_NAME + ":any").getBytes()))
            .post(null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(JsonNode.class).get("token").asText()).isNotBlank();
    }

    @Test
    public void should_issue_a_session_token_at_login() {
        Mockito.reset(userService);
        authenticateAtLogin();

        final Response response = orgTarget()
            .path("/login")
            .request()
            .header(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString((USER_NAME + ":any").getBytes()))
            .post(null);

        DecodedJWT token = JWT.decode(response.readEntity(JsonNode.class).get("token").asText());
        assertThat(token.getIssuer()).isEqualTo(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER);
        assertThat(token.getClaim(JWTHelper.Claims.TOKEN_TYPE).asString()).isEqualTo(JWTHelper.TokenType.SESSION);
    }

    @Test
    public void shouldNotExchangeAnExistingBearerTokenForANewOneAtLogin() {
        Mockito.reset(userService);
        authenticateAtLogin();

        final Response response = orgTarget()
            .path("/login")
            .request()
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + UUID.randomUUID())
            .post(null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
    }

    @Test
    public void shouldNotExchangeAnExistingAuthCookieForANewTokenAtLogin() {
        Mockito.reset(userService);
        authenticateAtLogin();

        final Response response = orgTarget()
            .path("/login")
            .request()
            .cookie("Auth-Graviteeio-APIM", "Bearer%20" + UUID.randomUUID())
            .post(null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
    }

    private void authenticateAtLogin() {
        final UserDetails userDetails = new UserDetails(USER_NAME, "", Collections.emptyList());
        userDetails.setOrganizationId(ORG);
        final Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(userDetails);
        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_GLOBAL);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
    }

    @Test
    public void shouldRemovePictureWhenEmptyPictureProvided() {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setId(ID);
        setCurrentUserDetails(new Date(), userDetails);

        final UserEntity existing = new UserEntity();
        existing.setId(ID);
        existing.setPicture("data:image/png;base64,EXISTING");
        when(userService.findById(any(), eq(USER_NAME))).thenReturn(existing);
        when(userService.update(any(), eq(ID), any(UpdateUserEntity.class))).thenReturn(existing);

        final Response response = orgTarget().request().put(Entity.json(Map.of("picture", "")));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);

        final ArgumentCaptor<UpdateUserEntity> captor = ArgumentCaptor.forClass(UpdateUserEntity.class);
        verify(userService).update(any(), eq(ID), captor.capture());
        // An empty picture is forwarded untouched (not "preserved") so the service can clear it.
        assertThat(captor.getValue().getPicture()).isEmpty();
    }

    @Test
    public void shouldPreserveExistingPictureWhenNoPictureProvided() {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setId(ID);
        setCurrentUserDetails(new Date(), userDetails);

        final UserEntity existing = new UserEntity();
        existing.setId(ID);
        existing.setPicture("data:image/png;base64,EXISTING");
        when(userService.findById(any(), eq(USER_NAME))).thenReturn(existing);
        when(userService.update(any(), eq(ID), any(UpdateUserEntity.class))).thenReturn(existing);

        final Response response = orgTarget().request().put(Entity.json(Map.of("firstname", "paula")));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);

        final ArgumentCaptor<UpdateUserEntity> captor = ArgumentCaptor.forClass(UpdateUserEntity.class);
        verify(userService).update(any(), eq(ID), captor.capture());
        assertThat(captor.getValue().getPicture()).isEqualTo("data:image/png;base64,EXISTING");
    }

    @Test
    public void should_not_let_the_current_user_change_their_status() {
        Mockito.reset(userService);

        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setId(ID);
        setCurrentUserDetails(new Date(), userDetails);

        final UserEntity existing = new UserEntity();
        existing.setId(ID);
        when(userService.findById(any(), eq(USER_NAME))).thenReturn(existing);
        when(userService.update(any(), eq(ID), any(UpdateUserEntity.class))).thenReturn(existing);

        final Response response = orgTarget().request().put(Entity.json(Map.of("firstname", "paula", "status", "ARCHIVED")));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        final ArgumentCaptor<UpdateUserEntity> captor = ArgumentCaptor.forClass(UpdateUserEntity.class);
        verify(userService).update(any(), eq(ID), captor.capture());
        assertThat(captor.getValue().getStatus()).isNull();
        assertThat(captor.getValue().getFirstname()).isEqualTo("paula");
    }

    @Test
    public void should_serve_a_stored_avatar_of_another_type_as_an_attachment() {
        Mockito.reset(userService);
        final UserDetails userDetails = new UserDetails(USER_NAME, "PASSWORD", Collections.emptyList());
        userDetails.setId(ID);
        setCurrentUserDetails(new Date(), userDetails);
        final UserEntity existing = new UserEntity();
        existing.setId(ID);
        when(userService.findById(any(), eq(USER_NAME))).thenReturn(existing);
        InlinePictureEntity avatar = new InlinePictureEntity();
        avatar.setContent("content".getBytes());
        avatar.setType("text/html");
        when(userService.getPicture(any(), eq(ID))).thenReturn(avatar);

        final Response response = orgTarget("/avatar").request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.getHeaderString("Content-Type")).isEqualTo("application/octet-stream");
        assertThat(response.getHeaderString("Content-Disposition")).isEqualTo("attachment");
        assertThat(response.getHeaderString("Content-Security-Policy")).isEqualTo(StoredImageResponse.CONTENT_SECURITY_POLICY);
    }

    private void setCurrentUserDetails(Date now, final UserDetails userDetails) {
        final Authentication authentication = mock(Authentication.class);
        final UserEntity userEntity = new UserEntity();
        userEntity.setId(ID);
        userEntity.setRoles(Collections.emptySet());
        userEntity.setFirstConnectionAt(new Date());
        userEntity.setCreatedAt(now);
        userEntity.setUpdatedAt(now);
        userEntity.setLastConnectionAt(now);
        userEntity.setOrganizationId(ORG);

        when(authentication.getPrincipal()).thenReturn(userDetails);
        when(userService.findByIdWithRoles(any(), eq(USER_NAME))).thenReturn(userEntity);

        SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_GLOBAL);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
    }
}
