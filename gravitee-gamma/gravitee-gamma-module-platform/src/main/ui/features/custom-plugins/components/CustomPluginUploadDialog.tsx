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
    Button,
    Dialog,
    DialogContent,
    DialogDescription,
    DialogFooter,
    DialogHeader,
    DialogTitle,
    FileUpload,
    type FileRejection,
    type FileUploadItemValue,
} from '@gravitee/graphene-core';
import { useState } from 'react';

import { extractErrorMessage } from '../../../shared/notify';

const ARCHIVE_ACCEPT = {
    'application/zip': ['.zip'],
    'application/java-archive': ['.jar'],
    'application/octet-stream': ['.zip', '.jar'],
} as const;

const ARCHIVE_HINT = 'Supported file formats: .zip, .jar';

export function CustomPluginUploadDialog({
    open,
    isUploading,
    onClose,
    onUpload,
}: Readonly<{
    open: boolean;
    isUploading: boolean;
    onClose: () => void;
    onUpload: (file: File) => Promise<void>;
}>) {
    const [file, setFile] = useState<File | null>(null);
    const [rejections, setRejections] = useState<string[]>([]);
    const [serverError, setServerError] = useState<string | null>(null);

    const items: FileUploadItemValue[] = file
        ? [{ id: `${file.name}-${file.size}-${file.lastModified}`, file, status: serverError ? 'error' : 'idle' }]
        : [];

    function reset() {
        setFile(null);
        setRejections([]);
        setServerError(null);
    }

    function close() {
        if (isUploading) return;
        reset();
        onClose();
    }

    function handleFilesAdd(files: File[]) {
        setFile(files[0] ?? null);
        setRejections([]);
        setServerError(null);
    }

    function handleFilesReject(rejected: FileRejection[]) {
        setRejections(
            rejected.flatMap(rejection =>
                rejection.errors.map(error => (error.code === 'file-invalid-type' ? ARCHIVE_HINT : error.message)),
            ),
        );
    }

    async function handleUpload() {
        if (!file) return;
        setServerError(null);
        try {
            await onUpload(file);
            reset();
        } catch (error) {
            setServerError(extractErrorMessage(error, 'The plugin could not be installed.'));
        }
    }

    return (
        <Dialog open={open} onOpenChange={isOpen => !isOpen && close()}>
            <DialogContent className="max-w-lg">
                <DialogHeader>
                    <DialogTitle>Upload plugin</DialogTitle>
                    <DialogDescription>
                        Upload the policy or resource archive your gateways run. Uploading a plugin whose ID was already uploaded replaces
                        it with the new version; an ID used by a plugin installed on the Management API is refused.
                    </DialogDescription>
                </DialogHeader>
                <div className="space-y-4 px-6">
                    <FileUpload
                        accept={ARCHIVE_ACCEPT}
                        disabled={isUploading}
                        errors={rejections}
                        hint={ARCHIVE_HINT}
                        invalid={rejections.length > 0}
                        items={items}
                        label="Drag and drop a plugin archive or click to browse"
                        maxFiles={1}
                        onFileRemove={() => reset()}
                        onFilesAdd={handleFilesAdd}
                        onFilesReject={handleFilesReject}
                    />
                    {serverError ? (
                        <Alert variant="destructive">
                            <AlertDescription>{serverError}</AlertDescription>
                        </Alert>
                    ) : null}
                </div>
                <DialogFooter className="border-t px-6 py-4 gap-2">
                    <Button type="button" variant="outline" onClick={close} disabled={isUploading}>
                        Cancel
                    </Button>
                    <Button type="button" onClick={handleUpload} disabled={!file || isUploading}>
                        {isUploading ? 'Uploading…' : 'Upload'}
                    </Button>
                </DialogFooter>
            </DialogContent>
        </Dialog>
    );
}
