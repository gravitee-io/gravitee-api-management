#!/usr/bin/env zx

import { releaseCommand, rewriteLineVersion } from '../helpers/line-version-writer.mjs';
import { getPreReleaseKind, getReleaseBranch, isDryRun, parseArguments } from '../helpers/option-helper.mjs';
import { preRelease } from '../helpers/qualifier-helper.mjs';

parseArguments();
const branch = getReleaseBranch();
const kind = getPreReleaseKind();

await rewriteLineVersion(branch, {
  transform: (files) => preRelease(files, kind),
  nextStep: (change) => releaseCommand(branch.replace(/\.x$/, ''), change, '--pre-release'),
  dryRun: isDryRun(),
});
