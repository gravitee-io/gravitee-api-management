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
import { Job } from './job';
import { OrbRef } from './orb';
import { ParameterizedJob } from './reusable';
import { Command, Generable, Schema } from './types';

/**
 * Options of a job entry inside a workflow. Keys are emitted in insertion
 * order; `preSteps` becomes `pre-steps`, `matrix` is wrapped under
 * `parameters`, `matrixExclude` becomes `matrix.exclude` and `matrixAlias`
 * becomes `matrix.alias`. Any other key (name, context, requires, orb params, …) is
 * passed through unchanged.
 */
export interface WorkflowJobParameters {
  name?: string;
  context?: string[];
  requires?: string[];
  preSteps?: Command[];
  matrix?: Record<string, unknown>;
  matrixExclude?: Record<string, string>[];
  matrixAlias?: string;
  [key: string]: unknown;
}

/** A job reference inside a workflow. Emits the bare name or `{ name: options }`. */
export class WorkflowJob implements Generable {
  constructor(
    private readonly job: Job | ParameterizedJob | OrbRef,
    private readonly parameters?: WorkflowJobParameters,
  ) {}

  /**
   * The same job, restricted to `filters`.
   *
   * A workflow generated for a tag has to repeat its filter on every single job: the continued
   * configuration is a pipeline of its own and inherits nothing from the one that produced it. A job
   * that forgets it does not run, and the pipeline goes green having published nothing — so the
   * filter is applied to a whole list at once rather than written out job by job.
   */
  withFilters(filters: WorkflowJobParameters['filters']): WorkflowJob {
    return new WorkflowJob(this.job, { ...this.parameters, filters });
  }

  generate(): string | Schema {
    if (!this.parameters || Object.keys(this.parameters).length === 0) {
      return this.job.name;
    }

    const body: Schema = {};
    for (const [key, value] of Object.entries(this.parameters)) {
      if (value === undefined) {
        continue;
      }
      if (key === 'preSteps') {
        body['pre-steps'] = (value as Command[]).map((step) => step.generate());
      } else if (key === 'matrix') {
        const exclude = this.parameters.matrixExclude;
        const alias = this.parameters.matrixAlias;
        body.matrix = { ...(alias && { alias }), parameters: value, ...(exclude?.length && { exclude }) };
      } else if (key !== 'matrixExclude' && key !== 'matrixAlias') {
        body[key] = value;
      }
    }

    // Options made only of undefined values leave nothing to emit: fall back to
    // the bare job name rather than an empty map.
    if (Object.keys(body).length === 0) {
      return this.job.name;
    }
    return { [this.job.name]: body };
  }
}

/** A workflow (entry of the `workflows:` section). Emits `{ name: { jobs } }`. */
export class Workflow implements Generable {
  constructor(
    public readonly name: string,
    public readonly jobs: WorkflowJob[],
  ) {}

  generate(): Schema {
    return { [this.name]: { jobs: this.jobs.map((job) => job.generate()) } };
  }
}
