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

import io.gravitee.fetcher.api.FetcherConfiguration;
import io.gravitee.fetcher.api.FilesFetcher;
import io.gravitee.fetcher.api.Resource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public class PageService_AutoFetchFilesMockFetcher implements FilesFetcher {

    private static final String[] DEFAULT_FILES = { "/docs/readme.md", "/intro.md" };

    private static String[] files = DEFAULT_FILES;

    private final PageService_AutoFetchFilesFetcherConfiguration configuration;

    public static void forceFiles(String... forcedFiles) {
        files = forcedFiles;
    }

    public static void resetFiles() {
        files = DEFAULT_FILES;
    }

    public PageService_AutoFetchFilesMockFetcher(PageService_AutoFetchFilesFetcherConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public Resource fetch() {
        Resource resource = new Resource();
        resource.setContent(new ByteArrayInputStream("# Fetched content".getBytes(StandardCharsets.UTF_8)));
        resource.setMetadata(Collections.emptyMap());
        return resource;
    }

    @Override
    public String[] files() {
        return files.clone();
    }

    @Override
    public FetcherConfiguration getConfiguration() {
        return configuration;
    }
}
