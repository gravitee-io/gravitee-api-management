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
import { CdkAccordionModule } from '@angular/cdk/accordion';
import { AfterViewInit, Component, DestroyRef, forwardRef, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  ControlValueAccessor,
  FormControl,
  FormGroup,
  NG_VALIDATORS,
  NG_VALUE_ACCESSOR,
  ReactiveFormsModule,
  ValidationErrors,
  Validator,
  Validators,
} from '@angular/forms';
import { MatOption } from '@angular/material/autocomplete';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelect } from '@angular/material/select';

import { RetryFormType, RetryFormValues } from './consumer-configuration-retry.model';
import { RetryOptions, RetryOptionsType, RetryStrategies, RetryStrategiesType } from '../../../../entities/subscription';
import { AccordionModule } from '../../../accordion/accordion.module';

@Component({
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatInputModule,
    MatOption,
    MatSelect,
    CdkAccordionModule,
    MatIconModule,
    AccordionModule,
  ],
  selector: 'app-consumer-configuration-retry',
  standalone: true,
  templateUrl: './consumer-configuration-retry.component.html',
  styleUrls: ['./consumer-configuration-retry.component.scss'],
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => ConsumerConfigurationRetryComponent),
      multi: true,
    },
    {
      provide: NG_VALIDATORS,
      useExisting: forwardRef(() => ConsumerConfigurationRetryComponent),
      multi: true,
    },
  ],
})
export class ConsumerConfigurationRetryComponent implements ControlValueAccessor, Validator, AfterViewInit {
  defaultRetryOption: RetryOptionsType = 'No Retry';
  retryForm: RetryFormType = new FormGroup({
    retryOption: new FormControl<RetryOptionsType>(this.defaultRetryOption, { validators: [Validators.required], nonNullable: true }),
    validityCondition: new FormControl<string | null>(null),
    retryCondition: new FormControl<string | null>(null),
  });
  retryOptions = RetryOptions;
  retryStrategies = RetryStrategies;
  // Same help texts and examples as the webhook entrypoint's subscription schema (definitions.retry.properties).
  validityConditionHint = $localize`:@@consumerConfigurationRetryValidityConditionHint:Optional. An Expression Language condition checked before the first attempt, right after each failed attempt and before each retry. When it is false, the message is discarded: it is not sent again, it is not published to the DLQ and it never stops the subscription. Leave it empty to deliver every message as before. Applies with every retry strategy, including No Retry. Only #message and the EL functions such as #jsonPath are available. Examples. Same business day in Zurich, from $.ValueDate: {#jsonPath(#message.content, '$.ValueDate') == T(java.time.LocalDate).now(T(java.time.ZonedDateTime).parse('2000-01-01T00:00+01:00[Europe/Zurich]').getZone()).toString()} Less than 24 hours old, from the ISO-8601 timestamp $.CreatedAt: {T(java.time.temporal.ChronoUnit).MINUTES.between(T(java.time.ZonedDateTime).parse(#jsonPath(#message.content, '$.CreatedAt')), T(java.time.ZonedDateTime).now()) < 1440} Less than 24 hours since it was published (Kafka record timestamp, or the time the gateway received it): {T(System).currentTimeMillis() - #message.metadata['sourceTimestamp'] < 86400000} Notes: LocalDate.now() without a zone uses the gateway's time zone, often UTC in containers. A JSON path that does not exist yields null: compared with ==, as in the first example, the condition is false and every message is discarded (check the gateway's INFO line 'Webhook validity condition discarded ...'); passed to a method, as ZonedDateTime.parse in the second example, the condition fails and the message is treated as valid. isAfter, isBefore and compareTo on ZonedDateTime are not allowed in the EL: use ChronoUnit.between.`;
  validityConditionExample = `{#jsonPath(#message.content, '$.ValueDate') == T(java.time.LocalDate).now(T(java.time.ZonedDateTime).parse('2000-01-01T00:00+01:00[Europe/Zurich]').getZone()).toString()}`;
  retryConditionHint = $localize`:@@consumerConfigurationRetryRetryConditionHint:Optional. An Expression Language condition evaluated after each attempt answered with an HTTP status other than 2xx and 401: true retries the attempt, false makes it final. Leave it empty to keep the default rule (5xx retried, other statuses not). Ignored with No Retry. Connection errors and timeouts are always retried. Available: #message, #webhookResponse.status and #webhookResponse.headers (header name, case-insensitive, to its list of values), plus the EL functions; the response body is not. Example, also retry a 404 during a redeploy: {#webhookResponse.status >= 500 or #webhookResponse.status == 404} Warning: false on a 5xx ends it as a 5xx with no attempt left does: with interrupt on server error on (the default), the subscription stops.`;
  retryConditionExample = `{#webhookResponse.status >= 500 or #webhookResponse.status == 404}`;
  private destroyRef = inject(DestroyRef);

  constructor() {
    this.retryForm.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(value => {
      this.updateFormControls();
      this._onChange(this.toRetryFormValues(value));
    });
  }

  ngAfterViewInit() {
    this.retryForm.patchValue({});
  }

  writeValue(value: RetryFormValues | null): void {
    if (!value) {
      this.retryForm.reset({ retryOption: this.defaultRetryOption }, { emitEvent: false });
      return;
    }

    this.retryForm.patchValue(
      {
        retryOption: value.retryOption ?? this.defaultRetryOption,
        validityCondition: value.validityCondition ?? null,
        retryCondition: value.retryCondition ?? null,
      },
      { emitEvent: false },
    );
    this.updateFormControls();
    if (value.retryOption !== this.defaultRetryOption) {
      this.retryForm.patchValue(
        {
          retryStrategy: value.retryStrategy ?? 'LINEAR',
          maxAttempts: value.maxAttempts ?? null,
          initialDelaySeconds: value.initialDelaySeconds ?? null,
          maxDelaySeconds: value.maxDelaySeconds ?? null,
        },
        { emitEvent: false },
      );
    }
  }

  registerOnChange(fn: (value: RetryFormValues | null) => void): void {
    this._onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this._onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    if (isDisabled) {
      this.retryForm.disable();
    } else {
      this.retryForm?.enable();
    }
  }

  validate(_: AbstractControl): ValidationErrors | null {
    return this.retryForm.valid ? null : { invalidForm: { valid: false, message: 'Retry form is invalid' } };
  }

  private updateFormControls(): void {
    if (this.retryForm.controls.retryOption.value !== this.defaultRetryOption) {
      this.retryForm.addControl('retryStrategy', new FormControl<RetryStrategiesType>('LINEAR', Validators.required), { emitEvent: false });
      this.retryForm.addControl('maxAttempts', new FormControl<number | null>(null, [Validators.required, Validators.min(1)]), {
        emitEvent: false,
      });
      this.retryForm.addControl('initialDelaySeconds', new FormControl<number | null>(null, [Validators.required, Validators.min(1)]), {
        emitEvent: false,
      });
      this.retryForm.addControl('maxDelaySeconds', new FormControl<number | null>(null, [Validators.required, Validators.min(1)]), {
        emitEvent: false,
      });
    } else {
      this.retryForm.removeControl('retryStrategy', { emitEvent: false });
      this.retryForm.removeControl('maxAttempts', { emitEvent: false });
      this.retryForm.removeControl('initialDelaySeconds', { emitEvent: false });
      this.retryForm.removeControl('maxDelaySeconds', { emitEvent: false });
    }
  }

  private toRetryFormValues(values: Partial<RetryFormValues>): RetryFormValues {
    return {
      retryOption: values.retryOption ?? this.defaultRetryOption,
      retryStrategy: values.retryStrategy ?? null,
      maxAttempts: values.maxAttempts ?? null,
      initialDelaySeconds: values.initialDelaySeconds ?? null,
      maxDelaySeconds: values.maxDelaySeconds ?? null,
      validityCondition: this.toCondition(values.validityCondition),
      retryCondition: this.toCondition(values.retryCondition),
    };
  }

  private toCondition(condition: string | null | undefined): string | null {
    return condition?.trim() || null;
  }

  private _onTouched: () => void = () => ({});
  private _onChange: (value: RetryFormValues | null) => void = () => ({});
}
