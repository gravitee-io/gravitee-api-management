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
package io.gravitee.rest.api.management.v2.rest.resource.api_product;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_PRODUCT_OWNER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_PRODUCT_USER;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.SubscriptionFixtures;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.use_case.GetSubscriptionsUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.management.v2.rest.resource.api.AbstractNonAdminApiResourceTest;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A member whose role only reads the API Product (the default USER role) is refused the product's subscriptions and their API keys,
 * although their role grants {@code API_PRODUCT_SUBSCRIPTION[READ]}. A member who manages the API Product still reads them.
 */
class ApiProductSubscriptionsResource_ReadMembershipTest extends AbstractNonAdminApiResourceTest {

    private static final String API_PRODUCT_ID = "my-api-product";
    private static final String SUBSCRIPTION = "my-subscription";

    @Inject
    private SubscriptionService subscriptionService;

    @Inject
    private ApiKeyService apiKeyService;

    @Inject
    private GetSubscriptionsUseCase getSubscriptionsUseCase;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/api-products/" + API_PRODUCT_ID;
    }

    @BeforeEach
    void resetSharedMocks() {
        // The resource mocks are Spring singletons, shared with the test classes run before this one.
        reset(membershipService, subscriptionService, apiKeyService, getSubscriptionsUseCase);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(
        strings = {
            "subscriptions",
            "subscriptions/_export",
            "subscriptions/_canCreate?key=a-custom-api-key&application=my-application",
            "subscriptions/" + SUBSCRIPTION,
            "subscriptions/" + SUBSCRIPTION + "/api-keys",
        }
    )
    void should_refuse_a_member_whose_role_only_reads_the_api_product(String path) {
        givenPermissionsOnTheApiProduct(ROLE_API_PRODUCT_USER.getPermissions());

        var response = rootTarget(path).request().get();

        assertThat(response).hasStatus(FORBIDDEN_403).asError().hasHttpStatus(FORBIDDEN_403);
        verifyNoInteractions(subscriptionService, apiKeyService);
    }

    @Test
    void should_refuse_a_user_who_is_not_a_member_of_the_api_product() {
        givenPermissionsOnTheApiProduct(Map.of());

        var response = rootTarget("subscriptions/" + SUBSCRIPTION + "/api-keys").request().get();

        assertThat(response).hasStatus(FORBIDDEN_403);
        verifyNoInteractions(subscriptionService, apiKeyService);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(
        strings = {
            "subscriptions",
            "subscriptions/_export",
            "subscriptions/_canCreate?key=a-custom-api-key&application=my-application",
            "subscriptions/" + SUBSCRIPTION,
            "subscriptions/" + SUBSCRIPTION + "/api-keys",
        }
    )
    void should_let_a_member_who_manages_the_api_product_read_its_subscriptions(String path) {
        givenPermissionsOnTheApiProduct(ROLE_API_PRODUCT_OWNER.getPermissions());
        givenTheApiProductHasASubscription();

        var response = rootTarget(path).request().get();

        assertThat(response).hasStatus(OK_200);
    }

    private void givenTheApiProductHasASubscription() {
        when(subscriptionService.search(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false), eq(false))).thenReturn(
            new Page<>(List.of(), 0, 0, 0)
        );
        when(subscriptionService.exportAsCsv(any(), any())).thenReturn("");
        when(subscriptionService.findById(SUBSCRIPTION)).thenReturn(
            SubscriptionFixtures.aSubscriptionEntity()
                .toBuilder()
                .id(SUBSCRIPTION)
                .referenceId(API_PRODUCT_ID)
                .referenceType("API_PRODUCT")
                .build()
        );
        when(apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), SUBSCRIPTION)).thenReturn(List.of());
        when(getSubscriptionsUseCase.execute(any())).thenReturn(
            GetSubscriptionsUseCase.Output.single(
                Optional.of(
                    SubscriptionEntity.builder()
                        .id(SUBSCRIPTION)
                        .referenceId(API_PRODUCT_ID)
                        .referenceType(SubscriptionReferenceType.API_PRODUCT)
                        .status(SubscriptionEntity.Status.ACCEPTED)
                        .build()
                )
            )
        );
    }

    private void givenPermissionsOnTheApiProduct(Map<String, char[]> permissions) {
        when(
            membershipService.getUserMemberPermissions(
                GraviteeContext.getExecutionContext(),
                MembershipReferenceType.API_PRODUCT,
                API_PRODUCT_ID,
                USER_NAME
            )
        ).thenReturn(permissions);
    }
}
