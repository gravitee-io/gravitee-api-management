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
package io.gravitee.gamma.module.platform.rest.resource.custom_plugin;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

// PermissionsFilter reads the annotation off the matched resource method; a method without it is open to every
// authenticated user, and an upload makes the plugin usable in every API of the organization.
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CustomPluginResourcesPermissionsTest {

    static Stream<Method> httpMethods() {
        return Stream.of(CustomPluginsResource.class, CustomPluginResource.class)
            .flatMap(c -> Stream.of(c.getDeclaredMethods()))
            .filter(m -> m.isAnnotationPresent(GET.class) || m.isAnnotationPresent(POST.class) || m.isAnnotationPresent(DELETE.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("httpMethods")
    void every_endpoint_requires_the_organization_policies_permission(Method method) {
        var permissions = method.getDeclaredAnnotation(Permissions.class);

        assertThat(permissions).as("@Permissions on %s", method).isNotNull();
        assertThat(permissions.value()).extracting(Permission::value).containsOnly(RolePermission.ORGANIZATION_POLICIES);
    }

    @Test
    void reading_needs_read_uploading_needs_create_and_update_deleting_needs_delete() throws Exception {
        assertThat(acls(CustomPluginsResource.class.getMethod("list", String.class, String.class))).containsExactly(
            RolePermissionAction.READ
        );
        assertThat(acls(CustomPluginResource.class.getMethod("get", String.class, String.class))).containsExactly(
            RolePermissionAction.READ
        );
        assertThat(acls(CustomPluginsResource.class.getMethod("install", String.class, InputStream.class))).containsExactly(
            RolePermissionAction.CREATE,
            RolePermissionAction.UPDATE
        );
        assertThat(acls(CustomPluginResource.class.getMethod("delete", String.class, String.class))).containsExactly(
            RolePermissionAction.DELETE
        );
    }

    private static List<RolePermissionAction> acls(Method method) {
        return Arrays.stream(method.getDeclaredAnnotation(Permissions.class).value())
            .flatMap(p -> Arrays.stream(p.acls()))
            .toList();
    }
}
