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
package io.gravitee.apim.core.portal_listing.domain_service;

import inmemory.ApiCrudServiceInMemory;
import inmemory.PortalListingCrudServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.portal.domain_service.navigation.plan.NavigationSyncPlanExecutor;
import io.gravitee.apim.core.portal.query_service.AutomationManagedNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;

/** Builds the listing sync from in-memory services, for tests outside this package: its parts are package-private. */
public final class InMemoryPortalListingSync {

    private InMemoryPortalListingSync() {}

    public static PortalListingSyncDomainService create(
        PortalNavigationItemsCrudServiceInMemory navCrud,
        PortalNavigationItemsQueryServiceInMemory navQuery,
        PortalPageContentQueryServiceInMemory pageContentQuery,
        PortalListingCrudServiceInMemory portalListingCrud,
        ApiCrudServiceInMemory apiCrud,
        PortalNavigationItemValidatorService navigationValidator
    ) {
        var apiDocSync = new ApiDocumentationSyncDomainService(navCrud, navQuery, navigationValidator);
        return new PortalListingSyncDomainService(
            pageContentQuery,
            apiDocSync,
            new NavigationItemEntryMaterializer(navCrud, navQuery, apiDocSync, apiCrud),
            new ApiFolderSubtreeReconciler(
                navQuery,
                apiCrud,
                new NavigationSyncPlanExecutor(navCrud, navQuery, new PortalPageContentCrudServiceInMemory()),
                new AutomationManagedNavigationItemsQueryService(portalListingCrud, navQuery)
            ),
            navigationValidator
        );
    }
}
