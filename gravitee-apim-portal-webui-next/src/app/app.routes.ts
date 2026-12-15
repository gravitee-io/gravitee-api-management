/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { inject } from '@angular/core';
import { RedirectFunction, Router, Routes } from '@angular/router';

import { GraviteeMarkdownComponent } from '@gravitee/gravitee-markdown';

import { ApiDetailsComponent } from './api/api-details/api-details.component';
import { ApiTabDetailsComponent } from './api/api-details/api-tab-details/api-tab-details.component';
import { ApiTabDocumentationComponent } from './api/api-details/api-tab-documentation/api-tab-documentation.component';
import { ApiDocumentationComponent } from './api/api-details/api-tab-documentation/components/api-documentation/api-documentation.component';
import { ApiTabSubscriptionsComponent } from './api/api-details/api-tab-subscriptions/api-tab-subscriptions.component';
import { SubscriptionsDetailsComponent } from './api/api-details/api-tab-subscriptions/subscriptions-details/subscriptions-details.component';
import { SubscriptionsTableComponent } from './api/api-details/api-tab-subscriptions/subscriptions-table/subscriptions-table.component';
import { ApiComponent } from './api/api.component';
import { ApplicationTabInvitationsComponent } from './dashboard/application-details/application-tab-invitations/application-tab-invitations.component';
import { ConfigureConsumerComponent } from '../components/subscription/webhook/configure-consumer/configure-consumer.component';
import { anonymousGuard } from '../guards/anonymous.guard';
import { authGuard } from '../guards/auth.guard';
import { pagesResolver } from '../resolvers/pages.resolver';
import { ApiTabToolsComponent } from './api/api-details/api-tab-tools/api-tab-tools.component';
import { SubscribeToApiComponent } from './api/subscribe-to-api/subscribe-to-api.component';
import { ApplicationLogComponent } from './dashboard/application-details/application-tab-logs/application-log/application-log.component';
import { ApplicationLogTableComponent } from './dashboard/application-details/application-tab-logs/application-log-table/application-log-table.component';
import { ApplicationTabLogsComponent } from './dashboard/application-details/application-tab-logs/application-tab-logs.component';
import { ApplicationTabMembersComponent } from './dashboard/application-details/application-tab-members/application-tab-members.component';
import { ApplicationTabSettingsComponent } from './dashboard/application-details/application-tab-settings/application-tab-settings.component';
import { DashboardComponent } from './dashboard/dashboard.component';
import { DocumentationApiProductSubscribeComponent } from './documentation/components/documentation-api-product-subscribe/documentation-api-product-subscribe.component';
import { DocumentationSubscribeComponent } from './documentation/components/documentation-subscribe/documentation-subscribe.component';
import { InvitationConfirmationComponent } from './registration/invitation-confirmation/invitation-confirmation.component';
import { RegistrationConfirmationComponent } from './registration/registration-confirmation/registration-confirmation.component';
import { ServiceUnavailableComponent } from './service-unavailable/service-unavailable.component';
import { NavigationPageFullWidthComponent } from '../components/navigation-page-full-width/navigation-page-full-width.component';
import { aiWorkspacesEnabledGuard } from '../guards/ai-workspaces-enabled.guard';
import { analyticsEnabledGuard } from '../guards/analytics-enabled.guard';
import { applicationInvitationsEnabledGuard, applicationMembershipEnabledGuard } from '../guards/application-membership-enabled.guard';
import { redirectGuard } from '../guards/redirect.guard';
import { registrationEnabledGuard } from '../guards/registration-enabled.guard';
import { apiProductResolver } from '../resolvers/api-product.resolver';
import { apiResolver } from '../resolvers/api.resolver';
import { applicationPermissionResolver, applicationResolver, applicationTypeResolver } from '../resolvers/application.resolver';
import { homepageContentResolver } from '../resolvers/homepage-content.resolver';
import { CatalogComponent } from './catalog/catalog.component';
import { DocumentationComponent } from './documentation/components/documentation.component';
import { documentationResolver } from './documentation/resolvers/documentation.resolver';
import { LogInComponent } from './log-in/log-in.component';
import { ResetPasswordConfirmationComponent } from './log-in/reset-password/reset-password-confirmation/reset-password-confirmation.component';
import { ResetPasswordComponent } from './log-in/reset-password/reset-password.component';
import { LogOutComponent } from './log-out/log-out.component';
import { NotFoundComponent } from './not-found/not-found.component';
import { RegistrationComponent } from './registration/registration.component';
import { PortalNavigationItemsService } from '../services/portal-navigation-items.service';

// The "Guides" section seeded with every portal has a generated id, so its documentation URL differs per portal
const redirectToGuidesSection: RedirectFunction = () => {
  const guidesSection = inject(PortalNavigationItemsService)
    .topNavbarItems()
    .find(item => item.type === 'FOLDER' && item.title === 'Guides');
  return inject(Router).parseUrl(guidesSection ? `/documentation/${guidesSection.id}` : '/404');
};

const apiRoutes: Routes = [
  {
    path: 'api/:apiId',
    component: ApiComponent,
    resolve: { api: apiResolver },
    data: { breadcrumb: { alias: 'apiName' } },
    children: [
      {
        path: '',
        redirectTo: 'details',
        pathMatch: 'full',
      },
      {
        path: '',
        component: ApiDetailsComponent,
        resolve: { pages: pagesResolver },
        children: [
          {
            path: 'details',
            component: ApiTabDetailsComponent,
            data: { breadcrumb: { skip: true } },
          },
          {
            path: 'documentation',
            component: ApiTabDocumentationComponent,
            data: { breadcrumb: { label: 'Documentation', disable: true } },
            children: [
              {
                path: ':pageId',
                component: ApiDocumentationComponent,
                data: { breadcrumb: { alias: 'pageName' } },
              },
            ],
          },
          {
            path: 'subscriptions',
            component: ApiTabSubscriptionsComponent,
            data: { breadcrumb: { skip: true } },
            canActivate: [authGuard],
            children: [
              {
                path: '',
                component: SubscriptionsTableComponent,
              },
              {
                path: ':subscriptionId',
                data: { breadcrumb: { skip: true } },
                children: [
                  { path: '', component: SubscriptionsDetailsComponent },
                  { path: 'configure', component: ConfigureConsumerComponent },
                ],
              },
            ],
          },
          {
            path: 'tools',
            component: ApiTabToolsComponent,
            data: { breadcrumb: { label: 'Tools' } },
          },
        ],
      },
      {
        path: 'subscribe',
        component: SubscribeToApiComponent,
        data: { breadcrumb: 'Subscribe' },
      },
    ],
  },
];

export const routes: Routes = [
  {
    path: '',
    canActivate: [redirectGuard, authGuard],
    resolve: {
      pageContent: homepageContentResolver,
    },
    component: NavigationPageFullWidthComponent,
  },
  // Backward compatibility: redirect legacy 'categories' URLs for users with saved bookmarks or links
  {
    path: 'categories',
    redirectTo: 'catalog',
    pathMatch: 'full',
  },
  {
    path: 'categories/catalog',
    redirectTo: 'catalog',
    pathMatch: 'full',
  },
  // Backward compatibility: the default homepage content links to '/guides', a portal route until 4.10
  {
    path: 'guides',
    redirectTo: redirectToGuidesSection,
    pathMatch: 'full',
  },
  {
    path: 'catalog',
    canActivateChild: [redirectGuard, authGuard],
    children: [
      {
        path: '',
        component: CatalogComponent,
      },
      ...apiRoutes,
    ],
  },
  {
    path: 'dashboard',
    canActivateChild: [redirectGuard, authGuard],
    component: DashboardComponent,
    children: [
      { path: '', redirectTo: 'subscriptions', pathMatch: 'full' },
      {
        path: 'subscriptions',
        loadComponent: () => import('./dashboard/subscriptions/subscriptions.component'),
      },
      {
        path: 'subscriptions/:subscriptionId',
        loadComponent: () => import('./dashboard/subscription-details/subscription-details.component'),
      },
      {
        path: 'subscriptions/:subscriptionId/configure',
        loadComponent: () =>
          import('../components/subscription/webhook/configure-consumer/configure-consumer.component').then(
            m => m.ConfigureConsumerComponent,
          ),
      },
      {
        path: 'applications',
        loadComponent: () => import('./dashboard/applications/applications.component'),
      },
      {
        path: 'applications/create',
        loadComponent: () =>
          import('./dashboard/applications/create-application/create-application.component').then(m => m.CreateApplicationComponent),
      },
      {
        path: 'applications/:applicationId',
        loadComponent: () => import('./dashboard/application-details/application.component'),
        runGuardsAndResolvers: 'always',
        resolve: {
          application: applicationResolver,
          userApplicationPermissions: applicationPermissionResolver,
        },
        children: [
          { path: '', redirectTo: 'settings', pathMatch: 'full' },
          {
            path: 'logs',
            component: ApplicationTabLogsComponent,
            children: [
              { path: '', component: ApplicationLogTableComponent },
              { path: ':logId', component: ApplicationLogComponent },
            ],
          },
          {
            path: 'settings',
            component: ApplicationTabSettingsComponent,
            resolve: { applicationTypeConfiguration: applicationTypeResolver },
          },
          {
            path: 'members',
            component: ApplicationTabMembersComponent,
            canActivate: [applicationMembershipEnabledGuard],
          },
          {
            path: 'invitations',
            component: ApplicationTabInvitationsComponent,
            canActivate: [applicationInvitationsEnabledGuard],
          },
        ],
      },
      {
        path: 'workspaces',
        canActivate: [aiWorkspacesEnabledGuard],
        children: [
          {
            path: '',
            loadComponent: () => import('./dashboard/workspaces/workspaces.component'),
          },
          {
            path: ':workspaceId',
            loadComponent: () => import('./dashboard/workspaces/workspace-details/workspace-details.component'),
          },
        ],
      },
      {
        path: 'analytics',
        canActivate: [analyticsEnabledGuard],
        children: [
          {
            path: '',
            loadComponent: () => import('./dashboard/analytics/analytics.component'),
          },
          {
            path: ':dashboardId',
            loadComponent: () => import('./dashboard/analytics/analytics-details/analytics-details.component'),
          },
        ],
      },
    ],
  },
  {
    path: 'applications',
    children: [
      { path: '', redirectTo: '/dashboard/applications', pathMatch: 'full' },
      { path: 'create', redirectTo: '/dashboard/applications/create', pathMatch: 'full' },
      { path: ':applicationId', redirectTo: '/dashboard/applications/:applicationId' },
    ],
  },
  {
    path: 'documentation',
    canActivate: [redirectGuard, authGuard],
    children: [
      {
        path: '',
        resolve: { navItem: documentationResolver },
        component: DocumentationComponent,
      },
      {
        path: ':navId',
        resolve: { navItem: documentationResolver },
        children: [
          {
            path: '',
            component: DocumentationComponent,
          },
          {
            path: 'api/:apiId/subscribe',
            resolve: { api: apiResolver },
            component: DocumentationSubscribeComponent,
          },
          {
            path: 'api-product/:apiProductId/subscribe',
            resolve: { apiProduct: apiProductResolver },
            component: DocumentationApiProductSubscribeComponent,
          },
        ],
      },
    ],
  },
  {
    path: 'log-in',
    canActivate: [redirectGuard, anonymousGuard],
    children: [
      { path: '', pathMatch: 'full', component: LogInComponent },
      {
        path: 'reset-password',
        children: [
          {
            path: '',
            pathMatch: 'full',
            component: ResetPasswordComponent,
          },
          {
            path: 'confirm/:token',
            component: ResetPasswordConfirmationComponent,
          },
        ],
      },
    ],
  },
  {
    path: 'user',
    children: [
      /**
       * DO NOT CHANGE THESE PATHS!
       * Registration routes must match Classic Portal paths: /user/registration/...
       */
      {
        path: 'registration',
        component: RegistrationComponent,
        canActivate: [anonymousGuard, registrationEnabledGuard],
      },
      {
        path: 'registration/confirm/:token',
        component: RegistrationConfirmationComponent,
        canActivate: [anonymousGuard],
      },
      {
        path: 'invitation/confirm/:token',
        component: InvitationConfirmationComponent,
        canActivate: [anonymousGuard],
      },
    ],
  },
  { path: 'log-out', component: LogOutComponent, canActivate: [redirectGuard] },
  { path: '404', component: NotFoundComponent },
  { path: '503', component: ServiceUnavailableComponent },
  { path: 'gravitee-md', component: GraviteeMarkdownComponent },
  {
    path: '**',
    component: NotFoundComponent,
  },
];
