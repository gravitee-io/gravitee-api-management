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
import { Button, Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@gravitee/graphene-core';

import type { CustomPlugin } from '../types/customPlugin';

export function CustomPluginDeleteDialog({
    plugin,
    isDeleting,
    onClose,
    onConfirm,
}: Readonly<{
    plugin: CustomPlugin | undefined;
    isDeleting: boolean;
    onClose: () => void;
    onConfirm: () => void;
}>) {
    return (
        <Dialog open={plugin !== undefined} onOpenChange={isOpen => !isOpen && !isDeleting && onClose()}>
            <DialogContent className="max-w-md">
                <DialogHeader>
                    <DialogTitle>Delete a custom plugin</DialogTitle>
                    <DialogDescription>
                        Are you sure you want to delete <strong>{plugin?.name}</strong> ({plugin?.pluginId})? APIs using it will fail
                        validation until it is reinstalled.
                    </DialogDescription>
                </DialogHeader>
                <DialogFooter className="border-t px-6 py-4 gap-2">
                    <Button type="button" variant="outline" onClick={onClose} disabled={isDeleting}>
                        Cancel
                    </Button>
                    <Button type="button" variant="destructive" onClick={onConfirm} disabled={isDeleting || !plugin}>
                        {isDeleting ? 'Deleting…' : 'Delete'}
                    </Button>
                </DialogFooter>
            </DialogContent>
        </Dialog>
    );
}
