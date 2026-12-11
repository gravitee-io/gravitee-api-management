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
package io.gravitee.gamma.module.platform.infra.config;

import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.gamma.module.platform.core.custom_plugin.domain_service.PluginArchiveReaderDomainService;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.repository.CustomPluginRepository;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.CustomPluginAuditLog;
import io.gravitee.gamma.module.platform.core.custom_plugin.port.service_provider.InstalledPluginsProvider;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.DeleteCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.GetCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.InstallCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.ListCustomPluginsUseCase;
import io.gravitee.gamma.module.platform.infra.adapter.CustomPluginRepositoryAdapter;
import io.gravitee.gamma.module.platform.infra.service_provider.ApimCustomPluginAuditLog;
import io.gravitee.gamma.module.platform.infra.service_provider.PluginManagerInstalledPluginsProvider;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.plugin.resource.ResourcePlugin;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class CustomPluginsConfiguration {

    // Named after the module: the port type is the module's own, but the parent context is shared by every gamma module.
    @Bean
    public CustomPluginRepository platformCustomPluginRepository(
        @Lazy io.gravitee.repository.management.api.CustomPluginRepository customPluginRepository
    ) {
        return new CustomPluginRepositoryAdapter(customPluginRepository);
    }

    @Bean
    public InstalledPluginsProvider platformInstalledPluginsProvider(
        ConfigurablePluginManager<PolicyPlugin<?>> policyPluginManager,
        ConfigurablePluginManager<ResourcePlugin<?>> resourcePluginManager
    ) {
        return new PluginManagerInstalledPluginsProvider(policyPluginManager, resourcePluginManager);
    }

    @Bean
    public CustomPluginAuditLog platformCustomPluginAuditLog(AuditDomainService auditDomainService) {
        return new ApimCustomPluginAuditLog(auditDomainService);
    }

    @Bean
    public PluginArchiveReaderDomainService pluginArchiveReaderDomainService() {
        return new PluginArchiveReaderDomainService();
    }

    @Bean
    public InstallCustomPluginUseCase installCustomPluginUseCase(
        PluginArchiveReaderDomainService pluginArchiveReaderDomainService,
        CustomPluginRepository platformCustomPluginRepository,
        InstalledPluginsProvider platformInstalledPluginsProvider,
        CustomPluginAuditLog platformCustomPluginAuditLog
    ) {
        return new InstallCustomPluginUseCase(
            pluginArchiveReaderDomainService,
            platformCustomPluginRepository,
            platformInstalledPluginsProvider,
            platformCustomPluginAuditLog
        );
    }

    @Bean
    public ListCustomPluginsUseCase listCustomPluginsUseCase(CustomPluginRepository platformCustomPluginRepository) {
        return new ListCustomPluginsUseCase(platformCustomPluginRepository);
    }

    @Bean
    public GetCustomPluginUseCase getCustomPluginUseCase(CustomPluginRepository platformCustomPluginRepository) {
        return new GetCustomPluginUseCase(platformCustomPluginRepository);
    }

    @Bean
    public DeleteCustomPluginUseCase deleteCustomPluginUseCase(
        CustomPluginRepository platformCustomPluginRepository,
        CustomPluginAuditLog platformCustomPluginAuditLog
    ) {
        return new DeleteCustomPluginUseCase(platformCustomPluginRepository, platformCustomPluginAuditLog);
    }
}
