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
package io.gravitee.gamma.module.platform.core.custom_plugin.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ListCustomPluginsUseCase {

    private final CustomPluginRepository customPluginRepository;

    /** @param type {@code null} for every type */
    public record Input(String organizationId, CustomPlugin.Type type) {}

    public record Output(List<CustomPlugin> customPlugins) {}

    public Output execute(Input input) {
        Stream<CustomPlugin.Type> types = input.type() == null ? Arrays.stream(CustomPlugin.Type.values()) : Stream.of(input.type());
        return new Output(types.flatMap(type -> customPluginRepository.findByOrganization(input.organizationId(), type).stream()).toList());
    }
}
