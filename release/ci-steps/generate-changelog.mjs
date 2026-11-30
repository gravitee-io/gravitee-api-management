import { syncProcessCwd } from 'zx';
import { computeVersion, extractVersion } from '../helpers/version-helper.mjs';
import { getJiraIssuesOfVersions, getJiraVersions } from '../helpers/jira-helper.mjs';
import {
  ChangelogSections,
  SecurityImprovementsLine,
  addChangelogToSummary,
  getTicketSections,
  hasSecurityFix,
  newChangelogPage,
} from '../helpers/changelog-helper.mjs';

syncProcessCwd(); // restores legacy v7 behavior

console.log(chalk.magenta(`#############################################`));
console.log(chalk.magenta(`# 📰 Open APIM docs PR for new Release Note #`));
console.log(chalk.magenta(`#############################################`));

const releasingVersion = await extractVersion();
const versions = computeVersion(releasingVersion);
const dateOptions = { year: 'numeric', month: 'long', day: 'numeric' };

const docRepository = 'gravitee-platform-docs';
const docRepositoryURL = `https://github.com/gravitee-io/${docRepository}`;
const docApimChangelogFolder = `docs/apim/${versions.trimmed}/release-information/changelog/`;
const docApimChangelogFile = `${docApimChangelogFolder}apim-${versions.branch}.md`;
const docApimSummaryFile = `docs/apim/${versions.trimmed}/SUMMARY.md`;
const localTmpFolder = '.tmp';

const gitBranch = `release-apim-${releasingVersion}`;

echo(chalk.blue(`# Create local tmp folder: ${localTmpFolder}`));
await $`mkdir -p ${localTmpFolder}`;
cd(localTmpFolder);

echo(chalk.blue(`# Clone ${docRepository} repository`));
await $`git clone --depth 1  ${docRepositoryURL} --single-branch --branch=main`;
cd(docRepository);

const jiraProjectKeys = await getJiraVersions(releasingVersion);
if (jiraProjectKeys.length === 0) {
  echo(chalk.blue(`No Jira release found for: ${releasingVersion} in any project, nothing to do.`));
  process.exit(0);
}
echo(chalk.blue(`# Jira projects releasing ${releasingVersion}: ${jiraProjectKeys.join(', ')}`));

const issues = await getJiraIssuesOfVersions(jiraProjectKeys, releasingVersion);

let changelogPatchTemplate = `
## Gravitee API Management ${releasingVersion} - ${new Date().toLocaleDateString('en-US', dateOptions)}
`;

ChangelogSections.forEach((section) => {
  const changelogSection = getTicketSections(issues, section.ticketType).join('');
  if (changelogSection) {
    changelogPatchTemplate += `<details>

<summary>${section.title}</summary>

${changelogSection}</details>

`;
  }
});

if (hasSecurityFix(issues)) {
  changelogPatchTemplate += `<details>

<summary>Security</summary>

${SecurityImprovementsLine}
</details>

`;
}

echo(changelogPatchTemplate);

// The first release of a line finds no page for it: create it and list it in the summary.
if (!fs.existsSync(docApimChangelogFile)) {
  echo(chalk.blue(`# Create missing ${docApimChangelogFile} and list it in ${docApimSummaryFile}`));
  fs.writeFileSync(docApimChangelogFile, newChangelogPage(versions.branch));
  fs.writeFileSync(docApimSummaryFile, addChangelogToSummary(fs.readFileSync(docApimSummaryFile, 'utf8'), versions.branch));
}

// write after anchor
const changelogFileContent = fs.readFileSync(docApimChangelogFile, 'utf8');
const changelogFileContentWithPatch = changelogFileContent.replace(
  `# APIM ${versions.branch}`,
  `$&
 ${changelogPatchTemplate}`,
);
echo(chalk.blue(`# Write changelog to ${docApimChangelogFile}`));
fs.writeFileSync(`${docApimChangelogFile}`, changelogFileContentWithPatch);

echo(chalk.blue(`# Commit and push changelog to ${gitBranch}`));
try {
  await $`gh pr close --delete-branch ${gitBranch}`;
} catch (e) {
  // Best effort to have no open PR before creating a new one
}
try {
  await $`git push origin --delete ${gitBranch}`;
} catch (e) {
  // Best effort: remote branch may not exist
  echo(chalk.yellow(`# Could not delete remote branch ${gitBranch} (may not exist), continuing`));
}
await $`git checkout -b ${gitBranch}`;
await $`git add ./${docApimChangelogFile} ./${docApimSummaryFile}`;
await $`git commit -m "chore: add changelog for ${releasingVersion}"`;
await $`git push --set-upstream origin ${gitBranch}`;

const prBody = `
# APIM ${releasingVersion} has been released

📝 Please review and merge this pull request to add the changelog to the documentation.
`;
echo(chalk.blue('# Create PR on Github Doc repository'));
echo(prBody);
process.env.PR_BODY = prBody;

const releaseNotesPrUrl =
  await $`gh pr create --title "[APIM] Changelog for version ${releasingVersion}" --body "$PR_BODY" --base main --head ${gitBranch}`;
$`echo ${releaseNotesPrUrl.stdout} > /tmp/releaseNotesPrUrl.txt`;
