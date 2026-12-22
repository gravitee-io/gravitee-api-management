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
import { Button, Checkbox, Skeleton } from '@gravitee/graphene-core';
import { ArrowLeftIcon } from '@gravitee/graphene-core/icons';
import { useQuery } from '@tanstack/react-query';
import { useId, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';

import { useEnvironment, useHasPermission } from '@gravitee/gamma-modules-sdk';

import { UserEnvironmentRolesCard } from '../features/users/components/UserEnvironmentRolesCard';
import { UserGroupMembershipsCard } from '../features/users/components/UserGroupMembershipsCard';
import { UserOrganizationRolesCard } from '../features/users/components/UserOrganizationRolesCard';
import { UserPersonalAccessTokensCard } from '../features/users/components/UserPersonalAccessTokensCard';
import { UserProfileCard } from '../features/users/components/UserProfileCard';
import { UserRegistrationPendingBanner } from '../features/users/components/UserRegistrationPendingBanner';
import {
    useEnvironmentRoleCatalog,
    useOrganizationEnvironments,
    useOrganizationRoleCatalog,
    useOrganizationUser,
} from '../features/users/hooks/useOrganizationUser';
import {
    useProcessUserRegistration,
    useReactivateOrganizationUser,
    useResetOrganizationUserPassword,
    useSuspendOrganizationUser,
    useUpdateOrganizationUserRoles,
    useUpdateOrganizationUserServiceAccount,
} from '../features/users/hooks/useUserMutations';
import type { UserSuspension, UserSuspensionFailure } from '../features/users/types/user';
import {
    canConvertToServiceAccount,
    canResetPassword,
    formatUserDisplayName,
    roleLabelsForIds,
} from '../features/users/utils/userDetailDisplay';
import {
    ORGANIZATION_USER_CREATE_PERMISSION,
    ORGANIZATION_USER_DELETE_PERMISSION,
    ORGANIZATION_USER_UPDATE_PERMISSION,
} from '../features/users/utils/userPermissions';
import { ConfirmDialog } from '../shared/components/ConfirmDialog';
import { notify } from '../shared/notify';
import { fetchCurrentUser } from '../shared/services/currentUser';
import { currentUserKeys } from '../shared/utils/queryKeys';

type RegistrationConfirmAction = 'accept' | 'reject';

function describeSuspension(displayName: string, suspension: UserSuspension): { message: string; complete: boolean } {
    const halted = `${suspension.pausedSubscriptions.length} subscription(s) paused, ${suspension.stoppedApis.length} API(s) stopped`;
    if (suspension.failures.length === 0) {
        return { message: `User "${displayName}" has been suspended: ${halted}`, complete: true };
    }
    const failures = suspension.failures.map(describeFailure).join(', ');
    return {
        message: `User "${displayName}" has been suspended (${halted}), but these could not be revoked or halted: ${failures}. Suspend again to retry.`,
        complete: false,
    };
}

function describeFailure(failure: UserSuspensionFailure): string {
    const what =
        failure.type === 'TOKEN'
            ? 'personal access tokens'
            : `${failure.type.toLowerCase()}${failure.id ? ` ${failure.id}` : 's (not listed)'}`;
    return failure.message ? `${what} (${failure.message})` : what;
}

export function UserDetailPage() {
    const { userId } = useParams<{ userId: string }>();
    const navigate = useNavigate();
    const canUpdate = useHasPermission({ anyOf: [ORGANIZATION_USER_UPDATE_PERMISSION] });
    const canCreate = useHasPermission({ anyOf: [ORGANIZATION_USER_CREATE_PERMISSION] });
    const canDelete = useHasPermission({ anyOf: [ORGANIZATION_USER_DELETE_PERMISSION] });
    const [registrationConfirm, setRegistrationConfirm] = useState<RegistrationConfirmAction | null>(null);
    const [convertToServiceAccountConfirmOpen, setConvertToServiceAccountConfirmOpen] = useState(false);
    const [resetPasswordConfirmOpen, setResetPasswordConfirmOpen] = useState(false);
    const [suspendConfirmOpen, setSuspendConfirmOpen] = useState(false);
    // Checked by default, as the API halts the resources unless told otherwise.
    const [haltResources, setHaltResources] = useState(true);
    const haltResourcesId = useId();
    const [reactivateConfirmOpen, setReactivateConfirmOpen] = useState(false);

    const { data: user, isLoading: userLoading, isError: userError } = useOrganizationUser(userId);
    const { data: environments = [], isLoading: environmentsLoading } = useOrganizationEnvironments();
    const { data: organizationRoles = [], isLoading: organizationRolesLoading } = useOrganizationRoleCatalog();
    const { data: environmentRoles = [], isLoading: environmentRolesLoading } = useEnvironmentRoleCatalog();
    const processRegistration = useProcessUserRegistration(userId);
    const convertToServiceAccount = useUpdateOrganizationUserServiceAccount(userId);
    const resetPassword = useResetOrganizationUserPassword(userId);
    const suspendUser = useSuspendOrganizationUser(userId);
    const reactivateUser = useReactivateOrganizationUser(userId);
    const updateUserRoles = useUpdateOrganizationUserRoles(userId);
    const shellEnvironment = useEnvironment();
    const { data: currentUser } = useQuery({ queryKey: currentUserKeys.detail(), queryFn: fetchCurrentUser, staleTime: 300_000 });

    const isActiveUser = user?.status?.toUpperCase() === 'ACTIVE';
    const rolesEditable = canUpdate && isActiveUser;
    const canAddToGroup = canCreate && isActiveUser;
    const canRemoveFromGroup = canDelete && isActiveUser;
    const savingEnvironmentId =
        updateUserRoles.isPending && updateUserRoles.variables?.referenceType === 'ENVIRONMENT'
            ? updateUserRoles.variables.referenceId
            : undefined;
    const rolesSaving = updateUserRoles.isPending;

    function handleProcessRegistration(accepted: boolean) {
        processRegistration.mutate(accepted, {
            onSuccess: () => {
                setRegistrationConfirm(null);
                const displayName = user ? formatUserDisplayName(user) : 'User';
                notify.success(accepted ? `User "${displayName}" has been accepted` : `User "${displayName}" has been rejected`);
            },
            onError: error => {
                notify.error(error, accepted ? 'Failed to accept registration.' : 'Failed to reject registration.');
            },
        });
    }

    function handleRegistrationConfirm() {
        if (!registrationConfirm) return;
        handleProcessRegistration(registrationConfirm === 'accept');
    }

    function handleConvertToServiceAccountConfirm() {
        convertToServiceAccount.mutate(true, {
            onSuccess: () => {
                setConvertToServiceAccountConfirmOpen(false);
                const displayName = user ? formatUserDisplayName(user) : 'User';
                notify.success(`User "${displayName}" has been converted to a service account`);
            },
            onError: error => {
                notify.error(error, 'Failed to convert user to a service account.');
            },
        });
    }

    function handleResetPasswordConfirm() {
        if (!user) {
            return;
        }

        resetPassword.mutate(undefined, {
            onSuccess: () => {
                setResetPasswordConfirmOpen(false);
                notify.success(`The password of user "${formatUserDisplayName(user)}" has been successfully reset`);
            },
            onError: error => {
                notify.error(error, 'Failed to reset user password.');
            },
        });
    }

    function handleSuspendConfirm() {
        if (!user) {
            return;
        }

        suspendUser.mutate(haltResources, {
            onSuccess: suspension => {
                setSuspendConfirmOpen(false);
                const { message, complete } = describeSuspension(formatUserDisplayName(user), suspension);
                if (complete) {
                    notify.success(message);
                } else {
                    // The only place listing what is left to handle by hand: kept on screen until read.
                    notify.warning(message, { duration: Infinity });
                }
            },
            onError: error => {
                notify.error(error, 'Failed to suspend user.');
            },
        });
    }

    function handleReactivateConfirm() {
        if (!user) {
            return;
        }

        reactivateUser.mutate(undefined, {
            onSuccess: () => {
                setReactivateConfirmOpen(false);
                notify.success(`User "${formatUserDisplayName(user)}" has been reactivated`);
            },
            onError: error => {
                notify.error(error, 'Failed to reactivate user.');
            },
        });
    }

    function handleOrganizationRolesChange(roleIds: string[]) {
        return new Promise<void>((resolve, reject) => {
            updateUserRoles.mutate(
                { referenceType: 'ORGANIZATION', roles: roleIds },
                {
                    onSuccess: () => {
                        const labels = roleLabelsForIds(roleIds, organizationRoles);
                        if (labels.length === 1) {
                            notify.success(`Role changed to ${labels[0]}`);
                        } else {
                            notify.success('Organization roles successfully updated');
                        }
                        resolve();
                    },
                    onError: error => {
                        notify.error(error, 'Failed to update organization roles');
                        reject(error);
                    },
                },
            );
        });
    }

    function handleEnvironmentRolesChange(environmentId: string, roleIds: string[]) {
        return new Promise<void>((resolve, reject) => {
            updateUserRoles.mutate(
                { referenceType: 'ENVIRONMENT', referenceId: environmentId, roles: roleIds },
                {
                    onSuccess: () => {
                        notify.success('Environment roles successfully updated');
                        resolve();
                    },
                    onError: error => {
                        notify.error(error, 'Failed to update environment roles');
                        reject(error);
                    },
                },
            );
        });
    }

    if (userLoading) {
        return (
            <div className="space-y-6">
                <Skeleton className="h-8 w-32" />
                <Skeleton className="h-32 w-full rounded-xl" />
                <Skeleton className="h-32 w-full rounded-xl" />
                <Skeleton className="h-32 w-full rounded-xl" />
            </div>
        );
    }

    if (userError || !user) {
        return (
            <div className="space-y-4">
                <Button type="button" variant="ghost" className="gap-1.5 px-0" onClick={() => navigate('..')}>
                    <ArrowLeftIcon className="size-4" aria-hidden />
                    Back to Users
                </Button>
                <p className="text-sm text-muted-foreground">User not found or failed to load.</p>
            </div>
        );
    }

    const showRegistrationBanner = canUpdate && user.status?.toUpperCase() === 'PENDING';
    const showConvertToServiceAccount = canUpdate && canConvertToServiceAccount(user);
    const showResetPassword = canUpdate && canResetPassword(user);
    const isSuspendedUser = user.status?.toUpperCase() === 'SUSPENDED';
    // Nobody can suspend themselves: the API refuses it.
    const isCurrentUser = currentUser?.id !== undefined && currentUser.id === user.id;
    const showSuspend = canUpdate && (isActiveUser || isSuspendedUser) && !isCurrentUser;
    const showReactivate = canUpdate && isSuspendedUser;
    const hasProfileHeaderActions = showResetPassword || showConvertToServiceAccount || showSuspend || showReactivate;
    const userDisplayName = formatUserDisplayName(user);
    const tokenEnvironmentId = shellEnvironment?.id ?? environments[0]?.id ?? 'DEFAULT';

    const profileHeaderActions = (
        <>
            {showResetPassword ? (
                <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    aria-label="Reset password"
                    disabled={resetPassword.isPending}
                    onClick={() => setResetPasswordConfirmOpen(true)}
                >
                    Reset password
                </Button>
            ) : null}
            {showConvertToServiceAccount ? (
                <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    aria-label="Convert to service account"
                    disabled={convertToServiceAccount.isPending}
                    onClick={() => setConvertToServiceAccountConfirmOpen(true)}
                >
                    Convert to service account
                </Button>
            ) : null}
            {showSuspend ? (
                <Button
                    type="button"
                    variant="destructive"
                    size="sm"
                    aria-label="Suspend user"
                    disabled={suspendUser.isPending}
                    onClick={() => {
                        setHaltResources(true);
                        setSuspendConfirmOpen(true);
                    }}
                >
                    {isSuspendedUser ? 'Suspend again' : 'Suspend'}
                </Button>
            ) : null}
            {showReactivate ? (
                <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    aria-label="Reactivate user"
                    disabled={reactivateUser.isPending}
                    onClick={() => setReactivateConfirmOpen(true)}
                >
                    Reactivate
                </Button>
            ) : null}
        </>
    );

    return (
        <div className="space-y-6">
            <Button type="button" variant="ghost" className="gap-1.5 px-0 text-muted-foreground" asChild>
                <Link to="..">
                    <ArrowLeftIcon className="size-4" aria-hidden />
                    Back to Users
                </Link>
            </Button>

            <UserProfileCard user={user} headerActions={hasProfileHeaderActions ? profileHeaderActions : undefined} />

            {showRegistrationBanner ? (
                <UserRegistrationPendingBanner
                    isPending={processRegistration.isPending}
                    onAccept={() => setRegistrationConfirm('accept')}
                    onReject={() => setRegistrationConfirm('reject')}
                />
            ) : null}

            {registrationConfirm ? (
                <ConfirmDialog
                    open
                    onOpenChange={open => !open && !processRegistration.isPending && setRegistrationConfirm(null)}
                    title="User registration"
                    description={
                        registrationConfirm === 'accept'
                            ? `Are you sure you want to accept the registration request of ${userDisplayName}?`
                            : `Are you sure you want to reject the registration request of ${userDisplayName}?`
                    }
                    confirmLabel={registrationConfirm === 'accept' ? 'Accept' : 'Reject'}
                    pendingLabel={registrationConfirm === 'accept' ? 'Accepting…' : 'Rejecting…'}
                    destructive={registrationConfirm === 'reject'}
                    isPending={processRegistration.isPending}
                    onConfirm={handleRegistrationConfirm}
                />
            ) : null}

            {convertToServiceAccountConfirmOpen ? (
                <ConfirmDialog
                    open
                    onOpenChange={open => !open && !convertToServiceAccount.isPending && setConvertToServiceAccountConfirmOpen(false)}
                    title="Convert to service account"
                    description={
                        <>
                            Are you sure you want to convert <strong>{userDisplayName}</strong> to a service account? This action cannot be
                            undone.
                        </>
                    }
                    confirmLabel="Convert"
                    pendingLabel="Converting…"
                    isPending={convertToServiceAccount.isPending}
                    onConfirm={handleConvertToServiceAccountConfirm}
                />
            ) : null}

            {resetPasswordConfirmOpen ? (
                <ConfirmDialog
                    open
                    onOpenChange={open => !open && !resetPassword.isPending && setResetPasswordConfirmOpen(open)}
                    title="Reset user password"
                    description={
                        <>
                            Are you sure you want to reset the password of user <strong>{userDisplayName}</strong>?
                            <br />
                            The user will receive an email with a link to set a new password.
                        </>
                    }
                    confirmLabel="Reset"
                    pendingLabel="Resetting…"
                    isPending={resetPassword.isPending}
                    onConfirm={handleResetPasswordConfirm}
                />
            ) : null}

            {suspendConfirmOpen ? (
                <ConfirmDialog
                    open
                    onOpenChange={open => !open && !suspendUser.isPending && setSuspendConfirmOpen(false)}
                    title={isSuspendedUser ? 'Suspend user again' : 'Suspend user'}
                    description={
                        <>
                            <strong>{userDisplayName}</strong> loses access at once: the user is signed out, can no longer sign in, and
                            their personal access tokens are deleted. After a reactivation, the user signs in again and creates new tokens.
                            {isSuspendedUser ? (
                                <>
                                    <br />
                                    Suspending again signs out the sessions opened since, and retries what the previous suspension could not
                                    halt.
                                </>
                            ) : null}
                            <label htmlFor={haltResourcesId} className="mt-3 flex items-start gap-2">
                                <Checkbox
                                    id={haltResourcesId}
                                    aria-label="Halt the user's resources"
                                    checked={haltResources}
                                    onCheckedChange={checked => checked !== 'indeterminate' && setHaltResources(checked)}
                                    disabled={suspendUser.isPending}
                                    className="mt-0.5 shrink-0"
                                />
                                <span>
                                    Also pause the subscriptions of the applications they own, and stop the APIs they own. Reactivating the
                                    user resumes none of them.
                                </span>
                            </label>
                        </>
                    }
                    confirmLabel="Suspend"
                    pendingLabel="Suspending…"
                    destructive
                    isPending={suspendUser.isPending}
                    onConfirm={handleSuspendConfirm}
                />
            ) : null}

            {reactivateConfirmOpen ? (
                <ConfirmDialog
                    open
                    onOpenChange={open => !open && !reactivateUser.isPending && setReactivateConfirmOpen(false)}
                    title="Reactivate user"
                    description={
                        <>
                            Are you sure you want to reactivate <strong>{userDisplayName}</strong>?
                            <br />
                            The user can sign in again, and has to create new personal access tokens: the suspension deleted them. The
                            subscriptions and APIs paused or stopped by the suspension stay as they are.
                        </>
                    }
                    confirmLabel="Reactivate"
                    pendingLabel="Reactivating…"
                    isPending={reactivateUser.isPending}
                    onConfirm={handleReactivateConfirm}
                />
            ) : null}

            <UserOrganizationRolesCard
                user={user}
                roles={organizationRoles}
                loading={organizationRolesLoading}
                disabled={!rolesEditable || rolesSaving}
                saving={updateUserRoles.isPending && updateUserRoles.variables?.referenceType === 'ORGANIZATION'}
                onRolesChange={handleOrganizationRolesChange}
            />

            <UserEnvironmentRolesCard
                user={user}
                environments={environments}
                roles={environmentRoles}
                loading={environmentsLoading || environmentRolesLoading}
                disabled={!rolesEditable || rolesSaving}
                savingEnvironmentId={savingEnvironmentId}
                onEnvironmentRolesChange={handleEnvironmentRolesChange}
            />

            <UserGroupMembershipsCard
                userId={user.id}
                userDisplayName={userDisplayName}
                environments={environments}
                environmentsLoading={environmentsLoading}
                rolesEditable={rolesEditable}
                canAddToGroup={canAddToGroup}
                canRemoveFromGroup={canRemoveFromGroup}
            />

            <UserPersonalAccessTokensCard
                userId={user.id}
                environmentId={tokenEnvironmentId}
                canGenerate={canUpdate}
                canRevoke={canDelete}
            />
        </div>
    );
}
