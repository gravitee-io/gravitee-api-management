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
import { Config, commands, reusable } from '@circleci/circleci-config-sdk';
import { ReusableCommand } from '@circleci/circleci-config-sdk/dist/src/lib/Components/Commands/exports/Reusable';
import { Command } from '@circleci/circleci-config-sdk/dist/src/lib/Components/Commands/exports/Command';
import { orbs } from '../orbs';
import { config } from '../config';

/**
 * What azure-artifacts-token.sh needs, for a step that fetches tokens itself: the Keeper notations
 * of the service principal's credentials, not the credentials. The upload of a release fetches a
 * new one as it goes, an upload outliving the hour a token lasts.
 */
export function azureArtifactsTokenEnvironment(): Record<string, string> {
  return {
    KSM_AZURE_CLIENT_ID: config.secrets.azureApplicationId,
    KSM_AZURE_CLIENT_SECRET: config.secrets.azureApplicationSecret,
    KSM_AZURE_TENANT: config.secrets.azureTenant,
  };
}

/**
 * Exposes an Azure Artifacts token in AZURE_ARTIFACTS_PAT, which the Maven settings read as
 * ${env.AZURE_ARTIFACTS_PAT}.
 *
 * Gravitee.io Bot is an Entra service principal, and a service principal cannot hold a personal
 * access token: it authenticates with a token obtained from its client secret, valid for one hour.
 *
 * Every job running Maven therefore asks for its own, rather than one being fetched once and
 * carried through the workspace. A "rerun from failed" does not replay the job that fetched it —
 * it reuses the workspace, and would start again with a dead token. Same for a workflow left
 * waiting on a manual approval. Neither is exotic, and the symptom would be a 401 pointing at
 * permissions when the token has merely expired.
 *
 * The credentials are the service principal's own, the ones job-deploy-on-azure signs in with
 * to restart the AKS pods. They are not the container registry's — that one has its own login.
 */
export class AzureArtifactsTokenCommand {
  private static commandName = 'cmd-azure-artifacts-token';

  public static get(dynamicConfig: Config): ReusableCommand {
    dynamicConfig.importOrb(orbs.keeper);

    const steps: Command[] = [
      new reusable.ReusedCommand(orbs.keeper.commands['install']),
      new commands.Run({
        name: 'Get an Azure Artifacts token',
        environment: azureArtifactsTokenEnvironment(),
        // A JWT — base64url and dots, nothing the shell can expand — that never came from Keeper:
        // the one value that has to reach the next steps, so it goes through BASH_ENV.
        command: `TOKEN=$(bash .circleci/scripts/azure-artifacts-token.sh)
echo "export AZURE_ARTIFACTS_PAT='\${TOKEN}'" >> "$BASH_ENV"`,
      }),
    ];

    return new reusable.ReusableCommand(
      AzureArtifactsTokenCommand.commandName,
      steps,
      undefined,
      'Get a short-lived Azure Artifacts token',
    );
  }
}
