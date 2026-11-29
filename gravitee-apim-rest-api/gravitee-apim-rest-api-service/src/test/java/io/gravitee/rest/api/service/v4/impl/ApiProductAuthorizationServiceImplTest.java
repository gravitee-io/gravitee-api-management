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
package io.gravitee.rest.api.service.v4.impl;

import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_PRODUCT_OWNER;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.ROLE_API_PRODUCT_USER;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.rest.api.model.permissions.ApiProductPermission;
import io.gravitee.rest.api.service.v4.ApiProductAuthorizationService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ApiProductAuthorizationServiceImplTest {

    private final ApiProductAuthorizationService service = new ApiProductAuthorizationServiceImpl();

    @Test
    void should_not_let_a_member_whose_role_only_reads_the_api_product_manage_it() {
        assertThat(service.canManage(ROLE_API_PRODUCT_USER.getPermissions())).isFalse();
    }

    @Test
    void should_let_an_owner_manage_the_api_product() {
        assertThat(service.canManage(ROLE_API_PRODUCT_OWNER.getPermissions())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(chars = { 'C', 'U', 'D' })
    void should_let_a_member_with_a_write_right_on_any_api_product_permission_manage_it(char right) {
        // As for an API, where any write right counts, NOTIFICATION included.
        assertThat(service.canManage(Map.of(ApiProductPermission.NOTIFICATION.getName(), new char[] { 'R', right }))).isTrue();
    }

    @Test
    void should_ignore_write_rights_on_a_permission_that_is_not_an_api_product_permission() {
        assertThat(service.canManage(Map.of("RATING", new char[] { 'C', 'R', 'U', 'D' }))).isFalse();
    }

    @Test
    void should_not_let_a_user_without_permissions_manage_the_api_product() {
        assertThat(service.canManage(Map.of())).isFalse();
        assertThat(service.canManage(null)).isFalse();
    }
}
