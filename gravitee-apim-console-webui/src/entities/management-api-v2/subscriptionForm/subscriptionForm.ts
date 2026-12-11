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
export interface SubscriptionForm {
  id: string;
  name: string;
  gmdContent: string;
  enabled: boolean;
  apiIds: string[];
  /** Option lists of the fields whose options are an EL expression, by field key. */
  resolvedOptions?: Record<string, string[]>;
}

export interface SubscriptionFormTemplate {
  gmdContent: string;
}

export interface CreateSubscriptionForm {
  name: string;
  gmdContent: string;
  apiIds?: string[];
}

export interface UpdateSubscriptionForm {
  name: string;
  gmdContent: string;
  apiIds: string[];
}
