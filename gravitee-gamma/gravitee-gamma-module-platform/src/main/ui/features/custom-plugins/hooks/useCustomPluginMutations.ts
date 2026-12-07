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
import { useMutation, useQueryClient } from '@tanstack/react-query';

import { deleteCustomPlugin, uploadCustomPlugin } from '../services/customPlugins';
import { customPluginKeys } from '../utils/queryKeys';

export function useUploadCustomPlugin() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (file: File) => uploadCustomPlugin(file),
        onSuccess: async () => {
            await queryClient.invalidateQueries({ queryKey: customPluginKeys.all });
        },
    });
}

export function useDeleteCustomPlugin() {
    const queryClient = useQueryClient();

    return useMutation({
        mutationFn: (id: string) => deleteCustomPlugin(id),
        onSuccess: async () => {
            await queryClient.invalidateQueries({ queryKey: customPluginKeys.all });
        },
    });
}
