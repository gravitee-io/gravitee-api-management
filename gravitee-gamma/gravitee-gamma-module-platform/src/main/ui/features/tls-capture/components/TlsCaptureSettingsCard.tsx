/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import {
    Card,
    CardContent,
    CardHeader,
    CardTitle,
    DateCell,
    Field,
    FieldDescription,
    FieldLabel,
    RadioGroup,
    RadioGroupItem,
    Select,
    SelectContent,
    SelectItem,
    SelectTrigger,
    SelectValue,
    Separator,
    Switch,
} from '@gravitee/graphene-core';
import { useMemo } from 'react';

import type { TlsCaptureFormState, TlsCaptureMode } from '../types/tlsCapture';
import { formatUpdatedBy, SNAPSHOT_DURATION_OPTIONS } from '../utils/tlsCaptureFormState';

function ToggleRow({
    id,
    label,
    description,
    checked,
    disabled,
    testId,
    onToggle,
}: Readonly<{
    id: string;
    label: string;
    description: string;
    checked: boolean;
    disabled: boolean;
    testId: string;
    onToggle: (checked: boolean) => void;
}>) {
    return (
        <div className="flex items-center justify-between gap-4 py-3">
            <div className="min-w-0 space-y-0.5">
                <label htmlFor={id} className={`text-sm font-medium ${disabled ? 'cursor-default' : 'cursor-pointer'}`}>
                    {label}
                </label>
                <p className="text-xs text-muted-foreground">{description}</p>
            </div>
            <Switch
                id={id}
                checked={checked}
                onCheckedChange={next => onToggle(next === true)}
                disabled={disabled}
                aria-label={label}
                data-testid={testId}
            />
        </div>
    );
}

export function TlsCaptureSettingsCard({
    value,
    disabled,
    updatedAt,
    updatedBy,
    onChange,
}: Readonly<{
    value: TlsCaptureFormState;
    disabled: boolean;
    updatedAt?: string | null;
    updatedBy?: string | null;
    onChange: (next: TlsCaptureFormState) => void;
}>) {
    const displayUpdatedBy = formatUpdatedBy(updatedBy);

    const durationOptions = useMemo(() => {
        if (SNAPSHOT_DURATION_OPTIONS.some(option => option.hours === value.snapshotDurationHours)) {
            return SNAPSHOT_DURATION_OPTIONS;
        }
        return [
            ...SNAPSHOT_DURATION_OPTIONS,
            {
                hours: value.snapshotDurationHours,
                label: `${value.snapshotDurationHours} hours`,
            },
        ].sort((left, right) => left.hours - right.hours);
    }, [value.snapshotDurationHours]);

    function updateField<K extends keyof TlsCaptureFormState>(key: K, fieldValue: TlsCaptureFormState[K]) {
        onChange({ ...value, [key]: fieldValue });
    }

    return (
        <Card>
            <CardHeader>
                <CardTitle>Capture settings</CardTitle>
            </CardHeader>
            <CardContent className="space-y-2">
                <ToggleRow
                    id="tls-capture-enabled"
                    label="Enable TLS capture"
                    description="Off by default to avoid unnecessary Elasticsearch volume when TLS telemetry is not needed."
                    checked={value.enabled}
                    disabled={disabled}
                    testId="tls-capture-enabled-toggle"
                    onToggle={checked => updateField('enabled', checked)}
                />

                <Separator />

                <div className="space-y-4 py-3">
                    <Field>
                        <FieldLabel>Duration</FieldLabel>
                        <FieldDescription>Capture until turned off, or stop automatically after a set window.</FieldDescription>
                        <RadioGroup
                            value={value.mode}
                            onValueChange={next => updateField('mode', next as TlsCaptureMode)}
                            disabled={disabled}
                            aria-label="Duration"
                            className="flex flex-wrap gap-6 pt-1"
                            data-testid="tls-capture-mode-group"
                        >
                            <div className="flex items-center gap-2 text-sm">
                                <RadioGroupItem
                                    value="CONTINUOUS"
                                    id="tls-capture-mode-continuous"
                                    data-testid="tls-capture-mode-continuous"
                                />
                                <FieldLabel htmlFor="tls-capture-mode-continuous" className="cursor-pointer font-normal">
                                    Continuous
                                </FieldLabel>
                            </div>
                            <div className="flex items-center gap-2 text-sm">
                                <RadioGroupItem value="SNAPSHOT" id="tls-capture-mode-snapshot" data-testid="tls-capture-mode-snapshot" />
                                <FieldLabel htmlFor="tls-capture-mode-snapshot" className="cursor-pointer font-normal">
                                    Fixed duration
                                </FieldLabel>
                            </div>
                        </RadioGroup>
                    </Field>

                    {value.mode === 'SNAPSHOT' ? (
                        <Field className="max-w-xs">
                            <FieldLabel htmlFor="tls-capture-snapshot-duration">Stop after</FieldLabel>
                            <Select
                                value={String(value.snapshotDurationHours)}
                                onValueChange={next => {
                                    const parsed = Number(next);
                                    if (!Number.isNaN(parsed)) {
                                        updateField('snapshotDurationHours', parsed);
                                    }
                                }}
                                disabled={disabled}
                            >
                                <SelectTrigger id="tls-capture-snapshot-duration" data-testid="tls-capture-duration-select">
                                    <SelectValue />
                                </SelectTrigger>
                                <SelectContent>
                                    {durationOptions.map(option => (
                                        <SelectItem
                                            key={option.hours}
                                            value={String(option.hours)}
                                            data-testid={`tls-capture-duration-${option.hours}`}
                                        >
                                            {option.label}
                                        </SelectItem>
                                    ))}
                                </SelectContent>
                            </Select>
                        </Field>
                    ) : null}
                </div>

                <Separator />

                <ToggleRow
                    id="tls-capture-plain-http"
                    label="Include plain HTTP traffic"
                    description="Record unencrypted HTTP requests alongside TLS connections."
                    checked={value.includePlainHttp}
                    disabled={disabled}
                    testId="tls-capture-plain-http-toggle"
                    onToggle={checked => updateField('includePlainHttp', checked)}
                />

                <Separator />

                <ToggleRow
                    id="tls-capture-cert-metadata"
                    label="Include certificate metadata"
                    description="Record certificate algorithm, expiry, SHA-256 fingerprint, and CA chain metadata for gateway, client, and backend connections."
                    checked={value.includeCertificateMetadata}
                    disabled={disabled}
                    testId="tls-capture-cert-metadata-toggle"
                    onToggle={checked => updateField('includeCertificateMetadata', checked)}
                />

                {updatedAt ? (
                    <div
                        className="flex flex-wrap items-center gap-1 pt-3 text-xs text-muted-foreground"
                        data-testid="tls-capture-updated-meta"
                    >
                        <span>Last updated</span>
                        <DateCell value={updatedAt} format="absolute" />
                        {displayUpdatedBy ? <span>by {displayUpdatedBy}</span> : null}
                    </div>
                ) : null}
            </CardContent>
        </Card>
    );
}
