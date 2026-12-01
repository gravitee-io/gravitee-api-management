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
package io.gravitee.rest.api.management.v2.rest.mapper;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

import io.gravitee.rest.api.management.v2.rest.model.DefinitionContext;
import io.gravitee.rest.api.model.context.OriginContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mapstruct.factory.Mappers;

public class DefinitionContextMapperTest {

    private final DefinitionContextMapper definitionContextMapper = Mappers.getMapper(DefinitionContextMapper.class);

    @Test
    void shouldMapDefinitionContextWithManagementOriginString() {
        var context = new OriginContext.Management();

        io.gravitee.rest.api.management.v2.rest.model.DefinitionContext result = definitionContextMapper.map(context);

        assertThat(result).isNotNull();
        assertThat(result.getOrigin()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.DefinitionContext.OriginEnum.MANAGEMENT);
        assertThat(result.getMode()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.DefinitionContext.ModeEnum.FULLY_MANAGED);
    }

    @Test
    void shouldMapDefinitionContextWithKubernetesOriginString() {
        var context = new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, OriginContext.Origin.KUBERNETES.name());

        io.gravitee.rest.api.management.v2.rest.model.DefinitionContext result = definitionContextMapper.map(context);

        assertThat(result).isNotNull();
        assertThat(result.getOrigin()).isEqualTo(DefinitionContext.OriginEnum.KUBERNETES);
        assertThat(result.getMode()).isEqualTo(DefinitionContext.ModeEnum.FULLY_MANAGED);
    }

    @ParameterizedTest
    @EnumSource(value = OriginContext.Origin.class, names = { "KUBERNETES", "MANAGEMENT" })
    void shouldMapTheSyncFromOfAKubernetesOrigin(OriginContext.Origin syncFrom) {
        var context = new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, syncFrom.name());

        DefinitionContext result = definitionContextMapper.map(context);

        assertThat(result.getSyncFrom()).isEqualTo(DefinitionContext.SyncFromEnum.fromValue(syncFrom.name()));
    }

    @ParameterizedTest
    @CsvSource(
        value = { "kubernetes, KUBERNETES", "management, MANAGEMENT", "unexpected, MANAGEMENT", "NULL, MANAGEMENT" },
        nullValues = "NULL"
    )
    void shouldMapAnyOtherStoredSyncFromOfAKubernetesOriginAsTheDeleteReadsIt(String stored, DefinitionContext.SyncFromEnum expected) {
        var context = new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, stored);

        DefinitionContext result = definitionContextMapper.map(context);

        assertThat(result.getSyncFrom()).isEqualTo(expected);
    }
}
