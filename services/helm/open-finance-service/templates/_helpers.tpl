{{- define "open-finance-service.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "open-finance-service.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .Release.Name (include "open-finance-service.name" .) | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-service.labels" -}}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" }}
app.kubernetes.io/name: {{ include "open-finance-service.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{- define "open-finance-service.selectorLabels" -}}
app.kubernetes.io/name: {{ include "open-finance-service.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end -}}

{{/*
Public exposure guard (XD-14; UAE-C25, UAE-C26, UAE-C33). Route and Ingress
publish only the public API prefix, never the root path or the Actuator,
internal or OAuth 2.0 endpoints. It has no switch, so an overlay such as
values-openshift.yaml cannot relax it. Call with
(dict "key" "<values key>" "path" <path>); it returns the path.
*/}}
{{- define "open-finance-service.publicPath" -}}
{{- $path := .path | default "" | toString -}}
{{- if or (not (hasPrefix "/" $path)) (regexMatch "^/+$" $path) (regexMatch "(?i)^/+(actuator|internal|oauth2)" $path) -}}
{{- fail (printf "%s %q is not a public API path: Route and Ingress must not publish /, /actuator, /internal or /oauth2" .key $path) -}}
{{- end -}}
{{- $path -}}
{{- end -}}

{{- define "open-finance-service.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
{{- default (include "open-finance-service.fullname" .) .Values.serviceAccount.name -}}
{{- else -}}
{{- required "serviceAccount.name is required when serviceAccount.create=false" .Values.serviceAccount.name -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-service.image" -}}
{{- if .Values.image.digest -}}
{{- printf "%s@%s" .Values.image.repository .Values.image.digest -}}
{{- else -}}
{{- printf "%s:%s" .Values.image.repository .Values.image.tag -}}
{{- end -}}
{{- end -}}
