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
package io.gravitee.gamma.module.platform.fixtures;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.domain_service.PluginArchiveReaderDomainService;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.DeleteCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.GetCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.InstallCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.ListCustomPluginsUseCase;
import io.gravitee.gamma.module.platform.inmemory.CustomPluginRepositoryInMemory;
import io.gravitee.gamma.module.platform.inmemory.InstalledPluginsProviderInMemory;
import java.util.UUID;

public class CustomPluginFixture {

    public static final String ORGANIZATION_ID = "DEFAULT";

    public CustomPluginRepositoryInMemory customPluginRepository = new CustomPluginRepositoryInMemory();
    public InstalledPluginsProviderInMemory installedPluginsProvider = new InstalledPluginsProviderInMemory();
    public InstallCustomPluginUseCase installCustomPluginUseCase = new InstallCustomPluginUseCase(
        new PluginArchiveReaderDomainService(),
        customPluginRepository,
        installedPluginsProvider
    );
    public ListCustomPluginsUseCase listCustomPluginsUseCase = new ListCustomPluginsUseCase(customPluginRepository);
    public GetCustomPluginUseCase getCustomPluginUseCase = new GetCustomPluginUseCase(customPluginRepository);
    public DeleteCustomPluginUseCase deleteCustomPluginUseCase = new DeleteCustomPluginUseCase(customPluginRepository);

    public CustomPlugin givenACustomPolicy(String organizationId, String pluginId) {
        return installCustomPluginUseCase
            .execute(
                new InstallCustomPluginUseCase.Input(
                    UUID.randomUUID().toString(),
                    organizationId,
                    "admin",
                    PluginArchives.aPolicyArchive(pluginId, "1.0.0")
                )
            )
            .customPlugin();
    }
}
