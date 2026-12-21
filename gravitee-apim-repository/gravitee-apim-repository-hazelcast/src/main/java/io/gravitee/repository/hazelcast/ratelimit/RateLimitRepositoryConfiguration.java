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
package io.gravitee.repository.hazelcast.ratelimit;

import com.hazelcast.config.Config;
import com.hazelcast.config.FileSystemXmlConfig;
import com.hazelcast.config.FileSystemYamlConfig;
import com.hazelcast.config.MemberAddressProviderConfig;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.instance.BuildInfoProvider;
import com.hazelcast.spi.properties.ClusterProperty;
import com.hazelcast.spi.properties.HazelcastProperties;
import com.hazelcast.version.Version;
import io.gravitee.repository.ratelimit.api.RateLimitRepository;
import io.gravitee.repository.ratelimit.api.TokenBucketRateLimitRepository;
import io.gravitee.repository.ratelimit.model.RateLimit;
import io.gravitee.repository.ratelimit.model.TokenBucket;
import java.io.FileNotFoundException;
import java.util.Locale;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Owns the embedded Hazelcast instance dedicated to rate-limit storage. Independent of any
 * cluster.type=hazelcast or cache.type=hazelcast plugin: this plugin always boots its own
 * HazelcastInstance when ratelimit.type=hazelcast is selected, so operators do not need to enable
 * any other Hazelcast subsystem.
 */
@CustomLog
@Configuration
public class RateLimitRepositoryConfiguration {

    public static final String RATE_LIMIT_MAP = "rate-limits";
    public static final String TOKEN_BUCKET_MAP = "token-buckets";

    private static final String MEMBER_BIND_ANY_WARNING =
        "Hazelcast member [{}] is configured to listen on all network interfaces. Make sure that only the other cluster members can reach its port, for example with firewall rules. Set the Hazelcast property [{}] to false to listen on a single interface.";

    @Value("${ratelimit.hazelcast.config-path:${gravitee.home}/config/hazelcast-ratelimit.xml}")
    private String hazelcastConfigFilePath;

    @Value("${ratelimit.hazelcast.instance-name:gio-apim-ratelimit-hz}")
    private String hazelcastInstanceName;

    /**
     * Hazelcast open source rejects a member whose minor version differs from the cluster's, so a
     * rolling update that bumps Hazelcast could never complete. Appending the Hazelcast major and
     * minor version to the cluster name makes new members form their own cluster instead.
     */
    @Value("${ratelimit.hazelcast.cluster-name-versioning:true}")
    private boolean hazelcastClusterNameVersioning;

    @Bean(destroyMethod = "shutdown")
    public HazelcastInstance ratelimitHazelcastInstance() throws FileNotFoundException {
        Config config = fromFilePath(hazelcastConfigFilePath);
        if (hazelcastClusterNameVersioning) {
            Version hzVersion = Version.of(BuildInfoProvider.getBuildInfo().getVersion());
            config.setClusterName(config.getClusterName() + "-hz" + hzVersion.getMajor() + hzVersion.getMinor());
        }
        config.setProperty(ClusterProperty.LOGGING_TYPE.getName(), "slf4j");
        config.setProperty(ClusterProperty.SHUTDOWNHOOK_ENABLED.getName(), "false");
        config.setProperty(ClusterProperty.HEALTH_MONITORING_LEVEL.getName(), "OFF");
        config.setInstanceName(hazelcastInstanceName);
        if (listensOnAllInterfaces(config)) {
            log.warn(MEMBER_BIND_ANY_WARNING, hazelcastInstanceName, ClusterProperty.SOCKET_SERVER_BIND_ANY.getName());
        }
        return Hazelcast.newHazelcastInstance(config);
    }

    /**
     * A member address provider gives the bind address itself, and Hazelcast then ignores the bind-any property.
     */
    private static boolean listensOnAllInterfaces(Config config) {
        MemberAddressProviderConfig memberAddressProviderConfig = config.getAdvancedNetworkConfig().isEnabled()
            ? config.getAdvancedNetworkConfig().getMemberAddressProviderConfig()
            : config.getNetworkConfig().getMemberAddressProviderConfig();
        return (
            !memberAddressProviderConfig.isEnabled() && new HazelcastProperties(config).getBoolean(ClusterProperty.SOCKET_SERVER_BIND_ANY)
        );
    }

    @Bean
    public RateLimitRepository<RateLimit> rateLimitRepository(HazelcastInstance ratelimitHazelcastInstance) {
        return new HazelcastRateLimitRepository(ratelimitHazelcastInstance.getMap(RATE_LIMIT_MAP));
    }

    @Bean
    public TokenBucketRateLimitRepository<TokenBucket> tokenBucketRateLimitRepository(HazelcastInstance ratelimitHazelcastInstance) {
        return new HazelcastTokenBucketRateLimitRepository(ratelimitHazelcastInstance.getMap(TOKEN_BUCKET_MAP));
    }

    private Config fromFilePath(String filePath) throws FileNotFoundException {
        String suffix = filePath.toLowerCase(Locale.ROOT);
        if (suffix.endsWith(".xml")) {
            return new FileSystemXmlConfig(filePath);
        } else if (suffix.endsWith(".yaml") || suffix.endsWith(".yml")) {
            return new FileSystemYamlConfig(filePath);
        }
        throw new IllegalArgumentException("Only xml or yaml file supported for Hazelcast rate-limit configuration");
    }
}
