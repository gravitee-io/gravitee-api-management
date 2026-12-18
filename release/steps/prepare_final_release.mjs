#!/usr/bin/env zx

import { releaseCommand, rewriteLineVersion } from '../helpers/line-version-writer.mjs';
import { getReleaseBranch, isDryRun, parseArguments } from '../helpers/option-helper.mjs';
import { finalRelease } from '../helpers/qualifier-helper.mjs';

parseArguments();
const branch = getReleaseBranch();

await rewriteLineVersion(branch, {
  transform: finalRelease,
  nextStep: (change) => releaseCommand(branch.replace(/\.x$/, ''), change),
  dryRun: isDryRun(),
});
