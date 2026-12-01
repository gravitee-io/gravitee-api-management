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
package io.gravitee.apim.core.documentation.domain_service;

import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.model.PageSource;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */

public interface PageSourceDomainService {
    void setContentFromSource(Page page);

    void removeSensitiveData(Page page);

    void mergeSensitiveData(Page oldPage, Page newPage);

    /**
     * Returns a copy of the source with its secrets masked, for a response or a record that leaves the stored page; the given
     * source keeps its secrets.
     */
    default PageSource withoutSensitiveData(PageSource source) {
        if (source == null) {
            return null;
        }
        // The map mirrors the configuration, secrets included, and only the configuration is masked
        var copy = Page.builder().source(source.toBuilder().configurationMap(null).build()).build();
        removeSensitiveData(copy);
        return copy.getSource();
    }

    /**
     * Returns a copy of the page with the secrets of its source masked; the given page keeps them.
     */
    default Page withoutSensitiveData(Page page) {
        if (page == null || page.getSource() == null) {
            return page;
        }
        return page.toBuilder().source(withoutSensitiveData(page.getSource())).build();
    }
}
