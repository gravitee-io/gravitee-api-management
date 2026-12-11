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
import { ApplicationTabLogsService } from './application-tab-logs.service';

describe('ApplicationTabLogsService', () => {
  it.each([
    { value: '431', label: '431 - Request Header Fields Too Large' },
    { value: '451', label: '451 - Unavailable For Legal Reasons' },
    { value: '499', label: '499 - Client Closed Request' },
  ])('should offer the $value status', status => {
    expect(new ApplicationTabLogsService().httpStatuses).toContainEqual(status);
  });
});
