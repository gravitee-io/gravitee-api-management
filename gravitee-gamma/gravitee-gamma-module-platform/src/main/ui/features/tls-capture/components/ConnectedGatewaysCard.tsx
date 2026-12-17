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
    Alert,
    AlertDescription,
    Badge,
    Card,
    CardContent,
    CardHeader,
    CardTitle,
    DateCell,
    Table,
    TableBody,
    TableCell,
    TableHead,
    TableHeader,
    TableRow,
    Tooltip,
    TooltipContent,
    TooltipTrigger,
} from '@gravitee/graphene-core';
import { TriangleAlertIcon } from '@gravitee/graphene-core/icons';
import { useMemo } from 'react';

import type { GatewayTlsReadiness } from '../types/tlsCapture';
import { formatShortGatewayVersion } from '../utils/tlsCaptureFormState';

function supportsTlsCaptureHook(version?: string | null): boolean {
    if (!version) {
        return false;
    }
    const match = /(\d+)\.(\d+)/.exec(version);
    if (!match) {
        return false;
    }
    const major = Number(match[1]);
    const minor = Number(match[2]);
    return major > 4 || (major === 4 && minor >= 15);
}

function inactiveReason(gateway: GatewayTlsReadiness): string {
    if (gateway.state !== 'started') {
        return 'Gateway is not running';
    }
    if (!supportsTlsCaptureHook(gateway.version)) {
        return 'Requires Gravitee Gateway 4.15 or newer';
    }
    return 'TLS capture is disabled on this gateway (tls.capture.enabled=false)';
}

export function ConnectedGatewaysCard({
    gateways,
    captureEnabled,
}: Readonly<{
    gateways: readonly GatewayTlsReadiness[];
    captureEnabled: boolean;
}>) {
    const nonPqcGatewayCount = useMemo(() => gateways.filter(gateway => !gateway.pqcCapable).length, [gateways]);

    return (
        <Card>
            <CardHeader>
                <div className="flex items-center gap-2">
                    <CardTitle>Connected gateways</CardTitle>
                    <Badge variant="secondary" className="tabular-nums" data-testid="tls-capture-gateway-count">
                        {gateways.length}
                    </Badge>
                </div>
            </CardHeader>
            <CardContent className="space-y-4">
                {nonPqcGatewayCount > 0 ? (
                    <Alert variant="warning" data-testid="tls-capture-non-pqc-warning">
                        <TriangleAlertIcon className="size-4" aria-hidden />
                        <AlertDescription>
                            {nonPqcGatewayCount} {nonPqcGatewayCount === 1 ? 'gateway does' : 'gateways do'} not support post-quantum key
                            exchange (requires JDK 24+ or OpenSSL 3.5+).
                        </AlertDescription>
                    </Alert>
                ) : null}

                {gateways.length === 0 ? (
                    <p className="py-4 text-sm text-muted-foreground" data-testid="tls-capture-no-gateways">
                        No connected gateways in this environment.
                    </p>
                ) : (
                    <div className="overflow-x-auto">
                        <Table data-testid="tls-capture-gateways-table">
                            <TableHeader>
                                <TableRow>
                                    <TableHead>Gateway</TableHead>
                                    <TableHead>Runtime</TableHead>
                                    <TableHead>Post-quantum TLS</TableHead>
                                    <TableHead>Capture</TableHead>
                                    <TableHead>Heartbeat</TableHead>
                                </TableRow>
                            </TableHeader>
                            <TableBody>
                                {gateways.map(gateway => {
                                    const hostLabel = gateway.hostname || gateway.id;
                                    const shortVersion = formatShortGatewayVersion(gateway.version);
                                    return (
                                        <TableRow key={gateway.id}>
                                            <TableCell data-testid={`tls-capture-gw-host-${gateway.id}`}>
                                                <Tooltip>
                                                    <TooltipTrigger asChild>
                                                        <div className="max-w-64 truncate font-medium text-foreground">{hostLabel}</div>
                                                    </TooltipTrigger>
                                                    <TooltipContent>{hostLabel}</TooltipContent>
                                                </Tooltip>
                                                {gateway.ip ? (
                                                    <div className="font-mono text-xs text-muted-foreground">{gateway.ip}</div>
                                                ) : null}
                                            </TableCell>
                                            <TableCell className="whitespace-nowrap">
                                                <Tooltip>
                                                    <TooltipTrigger asChild>
                                                        <div className="text-sm" data-testid={`tls-capture-gw-version-${gateway.id}`}>
                                                            {shortVersion}
                                                        </div>
                                                    </TooltipTrigger>
                                                    <TooltipContent>{gateway.version || shortVersion}</TooltipContent>
                                                </Tooltip>
                                                <div
                                                    className="text-xs text-muted-foreground"
                                                    data-testid={`tls-capture-gw-jdk-${gateway.id}`}
                                                >
                                                    JDK {gateway.javaVersion || '-'}
                                                </div>
                                            </TableCell>
                                            <TableCell data-testid={`tls-capture-gw-pqc-${gateway.id}`}>
                                                <Tooltip>
                                                    <TooltipTrigger asChild>
                                                        <span className="inline-flex">
                                                            {gateway.pqcCapable ? (
                                                                <Badge variant="success">Supported</Badge>
                                                            ) : (
                                                                <Badge variant="warning">Not supported</Badge>
                                                            )}
                                                        </span>
                                                    </TooltipTrigger>
                                                    <TooltipContent>{gateway.pqcCapabilityReason}</TooltipContent>
                                                </Tooltip>
                                            </TableCell>
                                            <TableCell data-testid={`tls-capture-gw-hook-${gateway.id}`}>
                                                {gateway.captureHookActive ? (
                                                    <Badge variant="success">Active</Badge>
                                                ) : captureEnabled ? (
                                                    <Tooltip>
                                                        <TooltipTrigger asChild>
                                                            <span className="inline-flex">
                                                                <Badge variant="warning">Inactive</Badge>
                                                            </span>
                                                        </TooltipTrigger>
                                                        <TooltipContent>{inactiveReason(gateway)}</TooltipContent>
                                                    </Tooltip>
                                                ) : (
                                                    <Badge variant="secondary">Off</Badge>
                                                )}
                                            </TableCell>
                                            <TableCell className="whitespace-nowrap" data-testid={`tls-capture-gw-heartbeat-${gateway.id}`}>
                                                {gateway.lastHeartbeatAt ? (
                                                    <DateCell value={gateway.lastHeartbeatAt} format="absolute" />
                                                ) : (
                                                    <span className="text-sm text-muted-foreground">-</span>
                                                )}
                                            </TableCell>
                                        </TableRow>
                                    );
                                })}
                            </TableBody>
                        </Table>
                    </div>
                )}
            </CardContent>
        </Card>
    );
}
