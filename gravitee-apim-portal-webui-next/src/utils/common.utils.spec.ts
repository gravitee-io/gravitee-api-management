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
import { isLeftToBrowser } from './common.utils';

describe('isLeftToBrowser', () => {
  it.each([
    ['the control key is held', { ctrlKey: true }],
    ['the meta key is held', { metaKey: true }],
    ['the shift key is held', { shiftKey: true }],
    ['the alt key is held', { altKey: true }],
    ['the middle button is used', { button: 1 }],
    ['the right button is used', { button: 2 }],
  ])('should leave the click to the browser when %s', (_, modifier: MouseEventInit) => {
    expect(isLeftToBrowser(new MouseEvent('click', modifier))).toBe(true);
  });

  it('should handle a plain left click', () => {
    expect(isLeftToBrowser(new MouseEvent('click', { button: 0 }))).toBe(false);
  });
});
