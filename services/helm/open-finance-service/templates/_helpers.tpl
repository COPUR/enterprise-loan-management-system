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

{{/*
Identity egress (DDD principles § 7 item 1 and § 8 item 8; deployment doc § 5
and § 13). A release that validates JWTs against an OAuth 2.0 issuer fetches
OIDC discovery and the JWKS at runtime, so a NetworkPolicy without an identity
provider peer rejects every bearer token while the pods report Ready. The
requirement is explicit (networkPolicy.identityEgress.required) or detected
from an issuer or JWK set URI key in config or extraEnv. Returns "true" or
"false".
*/}}
{{- define "open-finance-service.identityEgressRequired" -}}
{{- $identity := .Values.networkPolicy.identityEgress | default dict -}}
{{- $required := $identity.required | default false -}}
{{- range $key, $value := .Values.config -}}
{{- if and (regexMatch "(ISSUER_URI|JWK_SET_URI)$" (upper (toString $key))) (toString $value) -}}
{{- $required = true -}}
{{- end -}}
{{- end -}}
{{- range .Values.extraEnv -}}
{{- if regexMatch "(ISSUER_URI|JWK_SET_URI)$" (upper (toString .name)) -}}
{{- $required = true -}}
{{- end -}}
{{- end -}}
{{- ternary "true" "false" (eq (toString $required) "true") -}}
{{- end -}}

{{/*
Fails closed when identity egress is required but has no peer, and when a
configured identity rule has no port (an empty port list admits every port).
*/}}
{{- define "open-finance-service.validateIdentityEgress" -}}
{{- $identity := .Values.networkPolicy.identityEgress | default dict -}}
{{- $peers := or $identity.namespaces $identity.cidrs -}}
{{- if and (eq (include "open-finance-service.identityEgressRequired" .) "true") (not $peers) -}}
{{- fail "networkPolicy.identityEgress needs namespaces or cidrs: this release validates JWTs against an OAuth 2.0 issuer and requires egress for OIDC discovery and JWKS (deployment doc section 13)" -}}
{{- end -}}
{{- if and $peers (not $identity.ports) -}}
{{- fail "networkPolicy.identityEgress.ports must not be empty" -}}
{{- end -}}
{{- end -}}

{{/*
One approved egress CIDR, quoted. A /0 prefix (0.0.0.0/0, ::/0) admits every
address, so it fails the render even when schema validation is skipped
(UAE-C36).
*/}}
{{- define "open-finance-service.approvedCidr" -}}
{{- $cidr := toString . -}}
{{- if regexMatch "/0+$" $cidr -}}
{{- fail (printf "networkPolicy egress CIDR %s admits every address; list only approved CIDRs, never 0.0.0.0/0 or ::/0" $cidr) -}}
{{- end -}}
{{- $cidr | quote -}}
{{- end -}}
