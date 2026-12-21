{{/* vim: set filetype=mustache: */}}
{{/*
Expand the name of the chart.
*/}}
{{- define "gravitee.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/*
Create a default fully qualified app name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/*
Create a default fully qualified gateway name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.gateway.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.gateway.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.gateway.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.gateway.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Create a default fully qualified api name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.api.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.api.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.api.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.api.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Create a default fully qualified ui name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.ui.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.ui.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.ui.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.ui.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Create a default fully qualified gammaUi name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.gammaUi.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.gammaUi.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.gammaUi.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.gammaUi.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Create a default fully qualified portal name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.portal.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.portal.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.portal.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.portal.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Create a default fully qualified kafka console name.
We truncate at 63 chars because some Kubernetes name fields are limited to this (by the DNS naming spec).
*/}}
{{- define "gravitee.kafkaConsole.fullname" -}}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- if .Values.fullnameOverride -}}
{{- printf "%s-%s" .Values.fullnameOverride .Values.kafkaConsole.name | trunc 63 | trimSuffix "-" -}}
{{- else if contains $name .Release.Name -}}
{{- printf "%s-%s" .Release.Name .Values.kafkaConsole.name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s-%s" .Release.Name $name .Values.kafkaConsole.name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Return true when security contexts should be adapted for OpenShift compatibility.
*/}}
{{- define "gravitee.shouldAdaptSecurityContext" -}}
{{- $mode := .context.Values.openshift.adaptSecurityContext | default "auto" -}}
{{- if eq $mode "force" -}}
true
{{- else if eq $mode "disabled" -}}
false
{{- else if .context.Values.openshift.enabled -}}
true
{{- else -}}
false
{{- end -}}
{{- end -}}

{{/*
Adapt a pod securityContext for OpenShift compatibility.
*/}}
{{- define "gravitee.adaptPodSecurityContext" -}}
{{- $securityContext := deepCopy (.securityContext | default dict) -}}
{{- if eq (include "gravitee.shouldAdaptSecurityContext" .) "true" -}}
{{- $_ := unset $securityContext "runAsUser" -}}
{{- $_ := unset $securityContext "runAsGroup" -}}
{{- $_ := unset $securityContext "fsGroup" -}}
{{- end -}}
{{- toYaml $securityContext -}}
{{- end -}}

{{/*
Adapt a container securityContext for OpenShift compatibility.
*/}}
{{- define "gravitee.adaptContainerSecurityContext" -}}
{{- $securityContext := deepCopy (.securityContext | default dict) -}}
{{- if eq (include "gravitee.shouldAdaptSecurityContext" .) "true" -}}
{{- $_ := unset $securityContext "runAsUser" -}}
{{- $_ := unset $securityContext "runAsGroup" -}}
{{- end -}}
{{- toYaml $securityContext -}}
{{- end -}}

{{/*
Render an initContainer base spec with OpenShift-adapted securityContext.
*/}}
{{- define "gravitee.renderInitContainerSpec" -}}
{{- $initContainer := deepCopy (.initContainer | default dict) -}}
{{- if hasKey $initContainer "securityContext" -}}
{{- $_ := set $initContainer "securityContext" (fromYaml (include "gravitee.adaptContainerSecurityContext" (dict "context" .context "securityContext" $initContainer.securityContext))) -}}
{{- end -}}
{{- toYaml $initContainer -}}
{{- end -}}

{{/*
Create initContainers for downloading plugins ext plugin-ext.
In .plugins, a download URL is downloaded as is; a name is installed from the release manifest of .image, the component's
own image, at the version that image ships with.
*/}}
{{- define "deployment.pluginInitContainers" -}}
{{- $urls := list -}}
{{- $names := list -}}
{{- range .plugins -}}
  {{- if contains "://" . -}}
    {{- $urls = append $urls . -}}
  {{- else -}}
    {{- $names = append $names . -}}
  {{- end -}}
{{- end -}}
{{- if $names }}
{{- $home := printf "/opt/%s" .appName }}
- name: install-plugins
  {{- include "gravitee.renderInitContainerSpec" (dict "context" .context "initContainer" (merge (dict "image" .image "imagePullPolicy" .imagePullPolicy) .initContainers)) | nindent 2 }}
  command:
    - sh
    - -c
    - |
      if [ ! -f {{ $home }}/release-manifest.json ] || [ ! -x {{ $home }}/bin/install-plugins.sh ]; then
        echo "ERROR: image {{ .image }} has no release manifest to install plugins by name from: $*. Use an image that ships {{ $home }}/release-manifest.json, or give these plugins as download URLs instead of names." >&2
        exit 1
      fi
      exec {{ $home }}/bin/install-plugins.sh --manifest {{ $home }}/release-manifest.json --home /tmp/install "$@"
    - install-plugins
    {{- range $names }}
    - {{ . | quote }}
    {{- end }}
  volumeMounts:
    - name: graviteeio-apim-plugins
      mountPath: /tmp/install/plugins
{{- end }}
{{- if $urls }}
- name: get-plugins
  {{- include "gravitee.renderInitContainerSpec" (dict "context" .context "initContainer" .initContainers) | nindent 2 }}
  command: ['sh', '-c', "mkdir -p /tmp/plugins && cd /tmp/plugins {{- range $url := $urls -}}
    {{ printf " && ( rm "}} {{regexFind "[^/]+$" $url}} {{ printf " 2>/dev/null || true ) && wget %s" $url }}
  {{- end -}}"]
  volumeMounts:
    - name: graviteeio-apim-plugins
      mountPath: /tmp/plugins
{{- end }}
{{- range $key, $url := .extPlugins }}
- name: get-{{ $key }}-ext
  {{- include "gravitee.renderInitContainerSpec" (dict "context" .context "initContainer" .initContainers) | nindent 2 }}
  command: ['sh', '-c', "mkdir -p /tmp/plugins-ext && cd /tmp/plugins-ext && ( rm {{regexFind "[^/]+$" $url}} || true ) && wget {{ $url }}"]
  volumeMounts:
    - name: graviteeio-apim-{{ $key }}-ext
      mountPath: /tmp/plugins-ext
{{- end }}
{{- end -}}

{{/*
Create volumeMounts for plugins
*/}}
{{- define "deployment.pluginVolumeMounts" -}}
{{- if or .plugins .extPlugins }}
- name: graviteeio-apim-plugins
  mountPath: /opt/{{ .appName }}/plugins-ext
{{- end }}
{{- $appName := .appName -}}
{{- range $key, $_ := .extPlugins }}
- name: graviteeio-apim-{{ $key }}-ext
  mountPath: /opt/{{ $appName }}/plugins-ext/ext/{{ $key }}
{{- end }}
{{- end -}}

{{/*
Create volumes for plugins
*/}}
{{- define "deployment.pluginVolumes" -}}
{{- if or .plugins .extPlugins }}
- name: graviteeio-apim-plugins
  emptyDir: {}
{{- end }}
{{- range $key, $_ := .extPlugins }}
- name: graviteeio-apim-{{ $key }}-ext
  emptyDir: {}
{{- end }}
{{- end -}}

{{/*
Spec of the NetworkPolicy of a component that runs Hazelcast members.
The Hazelcast ports accept the pods of the same component only. The other ports accept any source, unless
`hazelcast.networkPolicy.allowOtherPorts` is false. Ports are converted to numbers, as a string is a port name here.
Params: context, component, hazelcastPorts, otherPorts (empty entries and Hazelcast ports are ignored)
*/}}
{{- define "gravitee.hazelcast.networkPolicySpec" -}}
{{- $labels := dict "app.kubernetes.io/name" (include "gravitee.name" .context) "app.kubernetes.io/instance" .context.Release.Name "app.kubernetes.io/component" .component -}}
{{- $hazelcastPorts := list -}}
{{- range .hazelcastPorts -}}
{{- $hazelcastPorts = append $hazelcastPorts (int .) -}}
{{- end -}}
{{- $otherPorts := list -}}
{{- range compact .otherPorts -}}
{{- if not (has (int .) $hazelcastPorts) -}}
{{- $otherPorts = append $otherPorts (int .) -}}
{{- end -}}
{{- end -}}
podSelector:
  matchLabels:
    {{- toYaml $labels | nindent 4 }}
policyTypes:
  - Ingress
ingress:
  - from:
      - podSelector:
          matchLabels:
            {{- toYaml $labels | nindent 12 }}
    ports:
      {{- range $hazelcastPorts }}
      - protocol: TCP
        port: {{ . }}
      {{- end }}
  {{- if and (dig "networkPolicy" "allowOtherPorts" true (.context.Values.hazelcast | default dict)) $otherPorts }}
  - ports:
      {{- range uniq $otherPorts }}
      - protocol: TCP
        port: {{ . }}
      {{- end }}
  {{- end }}
{{- end -}}

{{/*
"true" when the NetworkPolicy of the Hazelcast ports is rendered: `hazelcast.networkPolicy.enabled` is true and the
`networkPolicy` value does not apply to incoming connections, that is, it is empty or its `policyTypes` is set
without Ingress. Kubernetes applies the ingress rules of a policy whose `policyTypes` is unset.
*/}}
{{- define "gravitee.hazelcast.networkPolicyEnabled" -}}
{{- $chartPolicy := .Values.networkPolicy -}}
{{- $chartIngress := and $chartPolicy (or (not $chartPolicy.policyTypes) (has "Ingress" $chartPolicy.policyTypes)) -}}
{{- if and (dig "networkPolicy" "enabled" true (.Values.hazelcast | default dict)) (not $chartIngress) -}}
true
{{- end -}}
{{- end -}}

{{/*
Classify the configured JDBC URL family.
*/}}
{{- define "apim.jdbcDriverFamily" -}}
{{- $url := lower (default "" .Values.jdbc.url) -}}
{{- if hasPrefix "jdbc:postgresql:" $url -}}
postgresql
{{- else if hasPrefix "jdbc:mariadb:" $url -}}
mariadb
{{- else if hasPrefix "jdbc:sqlserver:" $url -}}
sqlserver
{{- else if hasPrefix "jdbc:mysql:" $url -}}
mysql
{{- else -}}
other
{{- end -}}
{{- end -}}

{{/*
Configured JDBC driver source.
*/}}
{{- define "apim.jdbcDriverSource" -}}
{{- $source := lower (default "auto" .Values.jdbc.driverSource) -}}
{{- if has $source (list "auto" "download" "image" "preinstalled") -}}
{{- $source -}}
{{- else -}}
{{- fail (printf "jdbc.driverSource must be one of auto, download, image, preinstalled, got %q" .Values.jdbc.driverSource) -}}
{{- end -}}
{{- end -}}

{{/*
Whether the JDBC driver should be downloaded at startup.
*/}}
{{- define "apim.shouldDownloadJdbcDriver" -}}
{{- $family := include "apim.jdbcDriverFamily" . -}}
{{- $source := include "apim.jdbcDriverSource" . -}}
{{- if eq .Values.management.type "jdbc" -}}
{{- if and (eq $source "download") .Values.jdbc.driver -}}
true
{{- else if and (eq $source "auto") .Values.jdbc.driver (not (or (eq $family "postgresql") (eq $family "mariadb") (eq $family "sqlserver"))) -}}
true
{{- end -}}
{{- end -}}
{{- end -}}

{{/*
Whether the JDBC driver should be copied from a dedicated image.
*/}}
{{- define "apim.shouldCopyJdbcDriverFromImage" -}}
{{- $source := include "apim.jdbcDriverSource" . -}}
{{- if and (eq .Values.management.type "jdbc") (eq $source "image") -}}
true
{{- end -}}
{{- end -}}

{{/*
Whether the JDBC volume and mount should be provisioned.
*/}}
{{- define "apim.shouldProvisionJdbcDriver" -}}
{{- if or (eq (include "apim.shouldDownloadJdbcDriver" .) "true") (eq (include "apim.shouldCopyJdbcDriverFromImage" .) "true") -}}
true
{{- end -}}
{{- end -}}

{{/*
Use the fullname if the serviceAccount value is not set
*/}}
{{- define "apim.serviceAccount" -}}
{{- if or (not .Values.apim.managedServiceAccount) (and .Values.apim.managedServiceAccount .Values.apim.serviceAccount) }}
{{- .Values.apim.serviceAccount -}}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride -}}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{/*
Return the target Kubernetes version
*/}}
{{- define "common.capabilities.kubeVersion" -}}
{{- if .Values.global }}
    {{- if .Values.global.kubeVersion }}
    {{- .Values.global.kubeVersion -}}
    {{- else }}
    {{- default .Capabilities.KubeVersion.Version .Values.kubeVersion -}}
    {{- end -}}
{{- else }}
{{- default .Capabilities.KubeVersion.Version .Values.kubeVersion -}}
{{- end -}}
{{- end -}}

{{/*
Return the appropriate apiVersion for poddisruptionbudget.
*/}}
{{- define "common.capabilities.policy.apiVersion" -}}
{{- if semverCompare "<1.21-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "policy/v1beta1" -}}
{{- else -}}
{{- print "policy/v1" -}}
{{- end -}}
{{- end -}}

{{/*
Return the appropriate apiVersion for ingress.
*/}}
{{- define "common.capabilities.ingress.apiVersion" -}}
{{- if semverCompare "<1.14-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "extensions/v1beta1" -}}
{{- else if semverCompare "<1.19-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "networking.k8s.io/v1beta1" -}}
{{- else -}}
{{- print "networking.k8s.io/v1" -}}
{{- end }}
{{- end -}}

{{/*
Returns true if the ingressClassname field is supported
Usage:
{{ include "common.ingress.supportsIngressClassname" . }}
*/}}
{{- define "common.ingress.supportsIngressClassname" -}}
{{- if semverCompare "<1.18-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "false" -}}
{{- else -}}
{{- print "true" -}}
{{- end -}}
{{- end -}}

{{/*
Renders the annotations for an ingress
Usage:
{{ include "common.ingress.annotations.render" ( dict "annotations" .Values.path.to.the.Value "ingressClassName" .Values.path.to.the.Value "context" $) }}
*/}}
{{- define "common.ingress.annotations.render" -}}
{{- $ingressType := get $.annotations "kubernetes.io/ingress.class"  }}
{{- range $key, $value := $.annotations }}
{{- if or ( ne $key "kubernetes.io/ingress.class" ) ( not ( and ( $.ingressClassName ) ( include "common.ingress.supportsIngressClassname" $.context ))) }}
{{- if or (not (hasPrefix "nginx.ingress.kubernetes.io" $key)) (and (hasPrefix "nginx.ingress.kubernetes.io" $key) (contains "nginx" $ingressType)) }}
{{ $key }}: {{ $value | quote }}
{{- end -}}
{{- end -}}
{{- end -}}
{{- end -}}

{{/*
Returns true if the appProtocol field is supported
Usage:
{{ include "common.service.supportsAppProtocol" . }}
*/}}
{{- define "common.service.supportsAppProtocol" -}}
{{- if semverCompare "<1.18-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "false" -}}
{{- else -}}
{{- print "true" -}}
{{- end -}}
{{- end -}}

Return the appropriate apiVersion for pod autoscaling.
*/}}
{{- define "common.capabilities.autoscaling.apiVersion" -}}
{{- if semverCompare "<1.12-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "autoscaling/v2beta1" -}}
{{- else if semverCompare "<1.23-0" (include "common.capabilities.kubeVersion" .) -}}
{{- print "autoscaling/v2beta2" -}}
{{- else -}}
{{- print "autoscaling/v2" -}}
{{- end }}
{{- end -}}

{{/*
Gateway API Docker images tag.
*/}}
{{- define "gateway.dockerTag" -}}
{{- if .Values.gateway.image.tag -}}
{{- .Values.gateway.image.tag -}}
{{- else if hasKey .Values.gateway.image "tagSuffix" -}}
{{- printf "%s%s" .Chart.AppVersion (.Values.gateway.image.tagSuffix | default "") -}}
{{- else -}}
{{- printf "%s-debian" .Chart.AppVersion -}}
{{- end -}}
{{- end -}}

{{/*
Returns true if an extraVolumes named config is defined
Usage:
{{ include "gateway.externalConfig" . }}
*/}}
{{- define "gateway.externalConfig" -}}
{{- if hasKey .Values.gateway "extraVolumes" }}
{{- if contains "- name: config" .Values.gateway.extraVolumes  }}
{{- print "true" -}}
{{- end }}
{{- end }}
{{- end }}

{{/*
Returns logback if an extraVolumes named config is defined and gateway.logging.debug is set to true, else return config
Usage:
{{ include "gateway.logbackVolumeName" . }}
*/}}
{{- define "gateway.logbackVolumeName" -}}
{{- if and (include "gateway.externalConfig" .) (or .Values.gateway.logging.debug .Values.gateway.logback.override) }}
{{- print "logback" -}}
{{- else -}}
{{- print "config" -}}
{{- end }}
{{- end }}

{{/*
API processing timeout read by gateway from http.requestTimeout.
When gateway.servers is used, derive from the first HTTP server entry, else gateway.http.
*/}}
{{- define "gateway.httpRequestTimeout" -}}
{{- $result := .Values.gateway.http.requestTimeout -}}
{{- $found := false -}}
{{- range .Values.gateway.servers -}}
{{- if and (not $found) (eq .type "http") (hasKey . "requestTimeout") -}}
{{- $result = .requestTimeout -}}
{{- $found = true -}}
{{- end -}}
{{- end -}}
{{- printf "%v" (int $result) -}}
{{- end -}}

{{/*
API processing timeout grace delay read by gateway from http.requestTimeoutGraceDelay.
When gateway.servers is used, derive from the first HTTP server entry, else gateway.http.
*/}}
{{- define "gateway.httpRequestTimeoutGraceDelay" -}}
{{- $result := .Values.gateway.http.requestTimeoutGraceDelay -}}
{{- $found := false -}}
{{- range .Values.gateway.servers -}}
{{- if and (not $found) (eq .type "http") (hasKey . "requestTimeoutGraceDelay") -}}
{{- $result = .requestTimeoutGraceDelay -}}
{{- $found = true -}}
{{- end -}}
{{- end -}}
{{- printf "%v" (int $result) -}}
{{- end -}}

{{/*
Management API Docker images tag.
*/}}
{{- define "api.dockerTag" -}}
{{- if .Values.api.image.tag -}}
{{- .Values.api.image.tag -}}
{{- else if hasKey .Values.api.image "tagSuffix" -}}
{{- printf "%s%s" .Chart.AppVersion (.Values.api.image.tagSuffix | default "") -}}
{{- else -}}
{{- printf "%s-debian" .Chart.AppVersion -}}
{{- end -}}
{{- end -}}

{{/*
Returns true if an extraVolumes named config is defined
Usage:
{{ include "api.externalConfig" . }}
*/}}
{{- define "api.externalConfig" -}}
{{- if hasKey .Values.api "extraVolumes" }}
{{- if contains "- name: config" .Values.api.extraVolumes  }}
{{- print "true" -}}
{{- end }}
{{- end }}
{{- end }}

{{/*
Returns logback if an extraVolumes named config is defined and api.logging.debug is set to true, else return config
Usage:
{{ include "api.logbackVolumeName" . }}
*/}}
{{- define "api.logbackVolumeName" -}}
{{- if and (include "api.externalConfig" .) (or .Values.api.logging.debug .Values.api.logback.override) }}
{{- print "logback" -}}
{{- else -}}
{{- print "config" -}}
{{- end }}
{{- end }}

{{/*
Fails unless the Management API JWT secret is given by exactly one of jwtSecret and jwtSecretFrom, and a jwtSecret is at least 32 bytes.
Usage:
{{ include "api.jwtSecret.validate" . }}
*/}}
{{- define "api.jwtSecret.validate" -}}
{{- if and .Values.jwtSecret .Values.jwtSecretFrom -}}
{{- fail "jwtSecret and jwtSecretFrom are mutually exclusive: set only one of them" -}}
{{- else if not (or .Values.jwtSecret .Values.jwtSecretFrom) -}}
{{- fail "jwtSecret is required: set a unique value of at least 32 bytes (for example `openssl rand -base64 48`), or read it from an existing Secret with jwtSecretFrom.secretKeyRef.name and jwtSecretFrom.secretKeyRef.key" -}}
{{- else if and .Values.jwtSecret (lt (len (toString .Values.jwtSecret)) 32) -}}
{{- fail "jwtSecret must be at least 32 bytes long: set a unique value, for example `openssl rand -base64 48`" -}}
{{- end -}}
{{- end -}}

{{/*
Returns the env var reading the Management API JWT secret from the Secret referenced by jwtSecretFrom, nothing when it is unset
Usage:
{{ include "api.jwtSecret.env" . }}
*/}}
{{- define "api.jwtSecret.env" -}}
{{- with .Values.jwtSecretFrom -}}
- name: GRAVITEE_JWT_SECRET
  valueFrom:
    secretKeyRef:
      name: {{ required "jwtSecretFrom.secretKeyRef.name is required when jwtSecretFrom is set" (dig "secretKeyRef" "name" "" .) | quote }}
      key: {{ required "jwtSecretFrom.secretKeyRef.key is required when jwtSecretFrom is set" (dig "secretKeyRef" "key" "" .) | quote }}
{{- end -}}
{{- end -}}

{{/*
Returns true if an extraVolumes named config is defined
Usage:
{{ include "portal.externalConfig" . }}
*/}}
{{- define "portal.externalConfig" -}}
{{- if hasKey .Values.portal "extraVolumes" }}
{{- if contains "- name: config" .Values.portal.extraVolumes  }}
{{- print "true" -}}
{{- end }}
{{- end }}
{{- end }}

{{/*
Returns true if an extraVolumes named config is defined
Usage:
{{ include "ui.externalConfig" . }}
*/}}
{{- define "ui.externalConfig" -}}
{{- if hasKey .Values.ui "extraVolumes" }}
{{- if contains "- name: config" .Values.ui.extraVolumes  }}
{{- print "true" -}}
{{- end }}
{{- end }}
{{- end }}

{{- define "ui.base_href.defined" -}}
{{- if contains "CONSOLE_BASE_HREF" (.Values.ui.env | toString) -}}
{{- print "true" -}}
{{ else }}
{{- print "false" -}}
{{- end }}
{{- end }}

{{/*
Returns true if an extraVolumes named config is defined
Usage:
{{ include "gamma.externalConfig" . }}
*/}}
{{- define "gammaUi.externalConfig" -}}
{{- if hasKey .Values.gammaUi "extraVolumes" }}
{{- if contains "- name: config" .Values.gammaUi.extraVolumes  }}
{{- print "true" -}}
{{- end }}
{{- end }}
{{- end }}

{{- define "gammaUi.base_href.defined" -}}
{{- if contains "GAMMA_CONSOLE_BASE_HREF" (.Values.gammaUi.env | default .Values.gammaUi.deployment.extraEnvs | toString) -}}
{{- print "true" -}}
{{ else }}
{{- print "false" -}}
{{- end }}
{{- end }}

{{- define "portal.base_href.defined" -}}
{{- if contains "PORTAL_BASE_HREF" (.Values.portal.env | toString) -}}
{{- print "true" -}}
{{ else }}
{{- print "false" -}}
{{- end }}
{{- end }}

{{/*
Returns installation type from the values or use default value
Usage:
{{ include "installation.type" . }}
*/}}
{{- define "installation.type" -}}
{{- if hasKey .Values "installation" }}
{{- print .Values.installation.type | default "standalone" -}}
{{ else}}
{{- print "standalone" -}}
{{- end }}
{{- end }}

{{/*
Certificate verification settings of an Elasticsearch client, from its ssl values: trustAll and the truststore.
Renders nothing when neither is set. trustAll is rendered whenever the key is present, so false is kept.
Usage:
{{ include "elasticsearch.ssl.trust" .Values.es.ssl }}
*/}}
{{- define "elasticsearch.ssl.trust" -}}
{{- $ssl := . | default dict -}}
{{- if hasKey $ssl "trustAll" }}
trustAll: {{ $ssl.trustAll }}
{{- end }}
{{- with $ssl.truststore }}
{{- if or .type .path }}
truststore:
  {{- with .type }}
  type: {{ . }}
  {{- end }}
  {{- with .path }}
  path: {{ . }}
  {{- end }}
  {{- with .password }}
  password: {{ . | quote }}
  {{- end }}
{{- end }}
{{- end }}
{{- end }}
