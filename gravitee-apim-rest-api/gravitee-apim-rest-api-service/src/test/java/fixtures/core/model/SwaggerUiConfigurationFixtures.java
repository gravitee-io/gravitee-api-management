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
package fixtures.core.model;

import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;

public class SwaggerUiConfigurationFixtures {

    private SwaggerUiConfigurationFixtures() {}

    public static SwaggerUiConfiguration aSwaggerUiConfiguration() {
        return new SwaggerUiConfiguration(
            true,
            "full",
            false,
            12,
            true,
            false,
            true,
            false,
            true,
            false,
            "https://try-it.example.com",
            true,
            false,
            true
        );
    }

    public static Builder aSwaggerUiConfigurationBuilder() {
        return new Builder();
    }

    public static class Builder {

        private boolean displayOperationId = false;
        private String docExpansion = "none";
        private boolean enableFiltering = false;
        private int maxDisplayedTags = -1;
        private boolean showCommonExtensions = false;
        private boolean showExtensions = false;
        private boolean showUrl = false;
        private boolean tryIt = false;
        private boolean disableSyntaxHighlight = false;
        private boolean tryItAnonymous = false;
        private String tryItUrl = "";
        private boolean usePkce = false;
        private boolean entrypointsAsServers = false;
        private boolean contextPathAsServerPath = false;

        public Builder displayOperationId(boolean value) {
            this.displayOperationId = value;
            return this;
        }

        public Builder docExpansion(String value) {
            this.docExpansion = value;
            return this;
        }

        public Builder enableFiltering(boolean value) {
            this.enableFiltering = value;
            return this;
        }

        public Builder maxDisplayedTags(int value) {
            this.maxDisplayedTags = value;
            return this;
        }

        public Builder showCommonExtensions(boolean value) {
            this.showCommonExtensions = value;
            return this;
        }

        public Builder showExtensions(boolean value) {
            this.showExtensions = value;
            return this;
        }

        public Builder showUrl(boolean value) {
            this.showUrl = value;
            return this;
        }

        public Builder tryIt(boolean value) {
            this.tryIt = value;
            return this;
        }

        public Builder disableSyntaxHighlight(boolean value) {
            this.disableSyntaxHighlight = value;
            return this;
        }

        public Builder tryItAnonymous(boolean value) {
            this.tryItAnonymous = value;
            return this;
        }

        public Builder tryItUrl(String value) {
            this.tryItUrl = value;
            return this;
        }

        public Builder usePkce(boolean value) {
            this.usePkce = value;
            return this;
        }

        public Builder entrypointsAsServers(boolean value) {
            this.entrypointsAsServers = value;
            return this;
        }

        public Builder contextPathAsServerPath(boolean value) {
            this.contextPathAsServerPath = value;
            return this;
        }

        public SwaggerUiConfiguration build() {
            return new SwaggerUiConfiguration(
                displayOperationId,
                docExpansion,
                enableFiltering,
                maxDisplayedTags,
                showCommonExtensions,
                showExtensions,
                showUrl,
                tryIt,
                disableSyntaxHighlight,
                tryItAnonymous,
                tryItUrl,
                usePkce,
                entrypointsAsServers,
                contextPathAsServerPath
            );
        }
    }

    public static SettingsBuilder aSwaggerSettingsBuilder() {
        return new SettingsBuilder();
    }

    public static class SettingsBuilder {

        private boolean displayOperationId = false;
        private String docExpansion = "none";
        private boolean enableFiltering = false;
        private int maxDisplayedTags = -1;
        private boolean showCommonExtensions = false;
        private boolean showExtensions = false;
        private boolean showUrl = false;
        private boolean tryIt = false;
        private boolean disableSyntaxHighlight = false;
        private boolean tryItAnonymous = false;
        private boolean usePkce = false;
        private boolean entrypointsAsServers = false;
        private boolean contextPathAsServerPath = false;

        public SettingsBuilder docExpansion(String value) {
            this.docExpansion = value;
            return this;
        }

        public SettingsBuilder maxDisplayedTags(int value) {
            this.maxDisplayedTags = value;
            return this;
        }

        public SettingsBuilder tryIt(boolean value) {
            this.tryIt = value;
            return this;
        }

        public SettingsBuilder entrypointsAsServers(boolean value) {
            this.entrypointsAsServers = value;
            return this;
        }

        public DeclaredOpenApiConfiguration.SwaggerSettings build() {
            return new DeclaredOpenApiConfiguration.SwaggerSettings(
                displayOperationId,
                docExpansion,
                enableFiltering,
                maxDisplayedTags,
                showCommonExtensions,
                showExtensions,
                showUrl,
                tryIt,
                disableSyntaxHighlight,
                tryItAnonymous,
                usePkce,
                entrypointsAsServers,
                contextPathAsServerPath
            );
        }
    }
}
