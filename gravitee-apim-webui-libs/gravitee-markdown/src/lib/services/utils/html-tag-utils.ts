/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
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
 * True when `offset` sits inside a quoted HTML attribute value
 * (e.g. cardTemplate="...<gmd-md>...</gmd-md>...").
 */
export function isInsideHtmlAttribute(html: string, offset: number): boolean {
  const before = html.slice(0, offset);
  const lastLt = before.lastIndexOf('<');
  const lastGt = before.lastIndexOf('>');
  if (lastLt <= lastGt) {
    return false;
  }

  const tagSoFar = before.slice(lastLt);
  let inDouble = false;
  let inSingle = false;
  for (const ch of tagSoFar) {
    if (ch === '"' && !inSingle) {
      inDouble = !inDouble;
    } else if (ch === "'" && !inDouble) {
      inSingle = !inSingle;
    }
  }
  return inDouble || inSingle;
}

/**
 * Index of the closing `>` for the HTML tag that starts at `startIndex` (`<...>`),
 * respecting quotes so `>` inside attribute values is ignored.
 * Returns -1 if not found.
 */
export function findHtmlTagEnd(html: string, startIndex: number): number {
  if (html[startIndex] !== '<') {
    return -1;
  }

  let inDouble = false;
  let inSingle = false;
  for (let i = startIndex + 1; i < html.length; i++) {
    const ch = html[i];
    if (ch === '"' && !inSingle) {
      inDouble = !inDouble;
      continue;
    }
    if (ch === "'" && !inDouble) {
      inSingle = !inSingle;
      continue;
    }
    if (ch === '>' && !inDouble && !inSingle) {
      return i;
    }
  }
  return -1;
}

/**
 * Match an opening GMD tag at the start of `src`, allowing `>` inside attribute values.
 * Example: `<gmd-api-catalog cardTemplate="<gmd-md>...</gmd-md>">`
 */
export function matchOpeningGmdTag(src: string): RegExpMatchArray | null {
  const open = src.match(/^<gmd-([a-z0-9-]*)\b/i);
  if (!open) {
    return null;
  }
  const end = findHtmlTagEnd(src, 0);
  if (end === -1) {
    return null;
  }
  const full = src.slice(0, end + 1);
  return Object.assign([full, open[1]], { index: 0, input: src, groups: undefined }) as RegExpMatchArray;
}
