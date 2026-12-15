import { extractVersion } from '../helpers/version-helper.mjs';

console.log(chalk.magenta(`#############################################`));
console.log(chalk.magenta(`#  Open APIM Helm chart PR for new Release  #`));
console.log(chalk.magenta(`#############################################`));

const releasingVersion = await extractVersion();
const helmRepository = 'https://github.com/gravitee-io/helm-charts';
const maxAttempts = 5;

echo(chalk.blue(`# Clone helm-charts repository`));
cd('/home/circleci');
await $`git clone --depth 1  ${helmRepository} --single-branch --branch=gh-pages`;
cd('/home/circleci/helm-charts');

// Every Gravitee chart release pushes to gh-pages, so another one may land between the clone and the push. The index
// is regenerated rather than merged: on a rejected push, start again from the new tip of gh-pages.
for (let attempt = 1; ; attempt++) {
  await $`cp /home/circleci/project/helm/charts/docker/io/apim-${releasingVersion}.tgz /home/circleci/helm-charts/helm/apim/apim-${releasingVersion}.tgz`;
  await $`cp /home/circleci/project/helm/charts/docker/io/apim3-${releasingVersion}.tgz /home/circleci/helm-charts/helm/apim3/apim3-${releasingVersion}.tgz`;
  await $`helm repo index --url https://helm.gravitee.io/helm helm`;
  await $`mv helm/index.yaml .`;
  await $`git add . && git commit -m "chore: Release APIM Chart ${releasingVersion}"`;

  try {
    await $`git push origin HEAD:gh-pages`;
    break;
  } catch (error) {
    if (attempt === maxAttempts || !error.stderr.includes('[rejected]')) {
      throw error;
    }
    echo(chalk.yellow(`# gh-pages moved on, attempt ${attempt + 1}/${maxAttempts}`));
    await sleep(Math.floor(Math.random() * 10000));
    await $`git fetch --depth 1 origin gh-pages`;
    await $`git reset --hard FETCH_HEAD`;
  }
}
