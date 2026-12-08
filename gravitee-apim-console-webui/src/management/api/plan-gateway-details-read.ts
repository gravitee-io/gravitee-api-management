/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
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

/**
 * The permissions that give access to the gateway details of the API plans (security configuration, flows, selection rule, tags and
 * excluded groups). Without them, the Management API returns the plan summary, exports plans without these details, and refuses the
 * CRD export and the duplication of the plans; the Policy Studio then shows the API flows only.
 */
export const PLAN_GATEWAY_DETAILS_READ_PERMISSIONS = ['api-plan-r', 'api-gateway_definition-r'];
