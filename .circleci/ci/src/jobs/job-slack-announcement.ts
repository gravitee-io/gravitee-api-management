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
import { commands, Config, Job, parameters, reusable } from '@circleci/circleci-config-sdk';
import { Command } from '@circleci/circleci-config-sdk/dist/src/lib/Components/Commands/exports/Command';
import { config } from '../config';
import { keeper } from '../orbs/keeper';
import { BaseExecutor } from '../executors';

/**
 * Posts a message on the release alerts channel, and keeps its `ts` so a later job can answer in its thread.
 *
 * The `ts` travels through a cache rather than the workspace: attaching the workspace downloads everything the
 * upstream jobs persisted — distributions and UI builds — to read one line. The key carries the workflow workspace
 * id, which a rerun from failed keeps, so a rerun still finds the message the first run posted.
 *
 * A failed post never fails the job: jobs wait on it, and an announcement is not worth stopping a release for.
 */
export class SlackAnnouncementJob {
  private static jobName = 'job-slack-announcement';
  private static customParametersList = new parameters.CustomParametersList([
    new parameters.CustomParameter('message', 'string', ''),
    new parameters.CustomParameter('thread', 'string', ''),
  ]);

  /** Where the `ts` of the message is written, and read back by whoever restores the cache. */
  public static readonly threadFile = '/tmp/slack-thread/ts';

  /** The cache that carries the `ts` of the message posted with `thread`. */
  public static threadCacheKey(thread: string): string {
    return `${config.cache.prefix}-slack-thread-${thread}-{{ .Environment.CIRCLE_WORKFLOW_WORKSPACE_ID }}`;
  }

  public static create(dynamicConfig: Config): Job {
    dynamicConfig.importOrb(keeper);

    const steps: Command[] = [
      new reusable.ReusedCommand(keeper.commands['env-export'], {
        'secret-url': config.secrets.slackAccessToken,
        'var-name': 'SLACK_ACCESS_TOKEN',
      }),
      new commands.Run({
        name: 'Post the message',
        environment: { SLACK_CHANNEL: config.slack.channels.graviteeReleaseAlerts, MESSAGE: '<< parameters.message >>' },
        command: `mkdir -p "$(dirname ${SlackAnnouncementJob.threadFile})"
: > ${SlackAnnouncementJob.threadFile}
payload=$(jq -n --arg channel "$SLACK_CHANNEL" --arg text "$MESSAGE" \
  '{channel: $channel, text: $text, blocks: [{type: "section", text: {type: "mrkdwn", text: $text}}]}')
if ! response=$(curl -sS -X POST https://slack.com/api/chat.postMessage \
    -H "Authorization: Bearer \${SLACK_ACCESS_TOKEN}" -H 'Content-Type: application/json; charset=utf-8' --data "$payload"); then
  echo "⚠️  Could not reach Slack"
  exit 0
fi
if [ "$(printf '%s' "$response" | jq -r '.ok' 2> /dev/null)" = "true" ]; then
  printf '%s' "$response" | jq -r '.ts' > ${SlackAnnouncementJob.threadFile}
else
  echo "⚠️  Could not post to Slack: $(printf '%s' "$response" | jq -r '.error // "unreadable answer"' 2> /dev/null || echo "unreadable answer")"
fi`,
      }),
      new commands.cache.Save({
        key: SlackAnnouncementJob.threadCacheKey('<< parameters.thread >>'),
        paths: [SlackAnnouncementJob.threadFile],
      }),
    ];

    return new reusable.ParameterizedJob(
      SlackAnnouncementJob.jobName,
      BaseExecutor.create('small'),
      SlackAnnouncementJob.customParametersList,
      steps,
    );
  }
}
