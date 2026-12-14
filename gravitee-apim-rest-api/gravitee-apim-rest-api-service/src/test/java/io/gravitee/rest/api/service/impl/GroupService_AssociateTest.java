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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import io.gravitee.common.event.EventManager;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.GroupRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiFieldFilter;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Application;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.alert.ApplicationAlertEventType;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.ApiModel;
import io.gravitee.rest.api.model.v4.api.GenericApiModel;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.exceptions.GroupNotFoundException;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApiProductHook;
import io.gravitee.rest.api.service.v4.ApiTemplateService;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class GroupService_AssociateTest {

    private static final String GROUP_ID = "my-group-id";

    @InjectMocks
    private final GroupService groupService = new GroupServiceImpl();

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private UserService userService;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private NotifierService notifierService;

    @Mock
    private ApiConverter apiConverter;

    @Mock
    private EventManager eventManager;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private ApiTemplateService apiTemplateService;

    @Test
    public void shouldThrowGroupNotFoundException() throws TechnicalException {
        assertThrows(GroupNotFoundException.class, () -> {
            when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.empty());
            groupService.findById(null, GROUP_ID);
        });
    }

    @Test
    public void shouldAssociateAllApi() throws TechnicalException {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        Api api1 = new Api();
        api1.setId("api1");
        Api api2 = new Api();
        api2.setId("api2");
        api2.setGroups(Set.of(GROUP_ID));

        when(
            apiRepository.search(
                new ApiCriteria.Builder().environmentId(executionContext.getEnvironmentId()).build(),
                null,
                ApiFieldFilter.allFields()
            )
        ).thenReturn(Stream.of(api1, api2));
        GenericApiModel apiModel = ApiModel.builder().id("api1").build();
        when(apiTemplateService.findByIdForTemplates(executionContext, api1.getId(), true)).thenReturn(apiModel);

        UserEntity fakeUserEntity = new UserEntity();
        fakeUserEntity.setFirstname("firstName");
        fakeUserEntity.setLastname("lastName");
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(fakeUserEntity);

        groupService.associate(executionContext, GROUP_ID, "api");

        verify(apiRepository, times(1)).update(api1);
        verify(notifierService, times(1)).trigger(eq(executionContext), eq(ApiHook.API_UPDATED), eq(api1.getId()), any());
    }

    @Test
    public void shouldAssociateAllApplication() throws TechnicalException {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        Application app1 = new Application();
        app1.setId("api1");
        Application app2 = new Application();
        app2.setId("api2");
        app2.setGroups(Set.of(GROUP_ID));

        when(applicationRepository.findAllByEnvironment(executionContext.getEnvironmentId())).thenReturn(Set.of(app1, app2));
        when(applicationRepository.findById("api1")).thenReturn(
            Optional.of(
                Application.builder().id("api1").domain("https://app.example.com").picture("picture").background("background").build()
            )
        );

        groupService.associate(executionContext, GROUP_ID, "application");

        var updated = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository, times(1)).update(updated.capture());
        assertThat(updated.getValue())
            .extracting(
                Application::getId,
                Application::getGroups,
                Application::getDomain,
                Application::getPicture,
                Application::getBackground
            )
            .containsExactly("api1", Set.of(GROUP_ID), "https://app.example.com", "picture", "background");
        verify(eventManager, times(1)).publishEvent(eq(ApplicationAlertEventType.APPLICATION_MEMBERSHIP_UPDATE), any());
    }

    @Test
    public void shouldAssociateAllApiProducts() throws TechnicalException {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        ApiProduct product1 = new ApiProduct();
        product1.setId("product-1");

        ApiProduct product2 = new ApiProduct();
        product2.setId("product-2");
        product2.setGroups(new java.util.HashSet<>(java.util.Set.of(GROUP_ID)));

        when(apiProductsRepository.findByEnvironmentId(executionContext.getEnvironmentId())).thenReturn(Set.of(product1, product2));

        UserEntity fakeUser = new UserEntity();
        fakeUser.setFirstname("firstName");
        fakeUser.setLastname("lastName");
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(fakeUser);
        when(membershipService.getPrimaryOwnerUserId(any(), eq(MembershipReferenceType.API_PRODUCT), eq(product1.getId()))).thenReturn(
            null
        );

        groupService.associate(executionContext, GROUP_ID, "api_product");

        verify(apiProductsRepository, times(1)).update(product1);
        verify(apiProductsRepository, never()).update(product2);
        verify(notifierService, times(1)).trigger(
            eq(executionContext),
            eq(ApiProductHook.API_PRODUCT_UPDATED),
            eq(product1.getId()),
            any()
        );
    }

    @Test
    public void shouldSkipApiProductAlreadyHavingGroup() throws TechnicalException {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        ApiProduct product = new ApiProduct();
        product.setId("product-1");
        product.setGroups(new java.util.HashSet<>(java.util.Set.of(GROUP_ID)));

        when(apiProductsRepository.findByEnvironmentId(executionContext.getEnvironmentId())).thenReturn(Set.of(product));

        groupService.associate(executionContext, GROUP_ID, "api_product");

        verify(apiProductsRepository, never()).update(any());
    }
}
