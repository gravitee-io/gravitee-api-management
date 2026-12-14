#
# Copyright (C) 2015 The Gravitee team (http://gravitee.io)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#         http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

FROM graviteeio/nginx:1.30
LABEL maintainer="contact@graviteesource.com"

EXPOSE 8080

ENV ALLOWED_FRAME_ANCESTOR_URLS="'self'"
ENV PORTAL_BASE_HREF="/"
ENV PORTAL_API_URL="http://localhost:8083/portal"
ENV DEFAULT_PORTAL="classic"

COPY ./dist/classic/ /usr/share/nginx/html/classic/
COPY ./dist/next/ /usr/share/nginx/html/next/

COPY docker/config/config.json /usr/share/nginx/html/classic/assets/config.json
COPY docker/config/config-next.json /usr/share/nginx/html/next/assets/config.json
COPY docker/config/*.conf /etc/nginx/portal/
COPY docker/config/portal-run.sh /portal-run.sh

# Both UIs share /assets/. Only the runtime configuration is selected per request.
RUN cd /usr/share/nginx/html && \
    rm -f index.html 50x.html && \
    find classic/assets -type f ! -path classic/assets/config.json > /tmp/portal-assets && \
    while IFS= read -r file; do \
        if [ -f "next/${file#classic/}" ]; then echo "Conflicting portal asset: ${file#classic/}" >&2; exit 1; fi; \
    done < /tmp/portal-assets && rm /tmp/portal-assets

USER nginx
CMD ["/bin/sh", "/portal-run.sh"]
