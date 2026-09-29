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

{{/*
Environment class (K8S-04; XD-12 "sandbox only"; implementation plan, Data
parity). An allow-list, not a deny-list: global.environment is sandbox-class
only when, trimmed and lowercased, it is local, dev, test, ci or sandbox with
optional -<suffix> tokens, and no token is a production word (prod, prd,
production, live, dr, preprod). Every other name, including DR, regional,
staging and unknown names, is production-like, so a new environment name fails
closed. Returns "true" for a sandbox-class environment, otherwise "". Keep it
identical in both charts (the k8s gate compares the bodies).
*/}}
{{- define "open-finance-service.sandboxEnvironment" -}}
{{- $environment := .Values.global.environment | default "" | toString | trim | lower -}}
{{- if and (regexMatch "^(local|dev|test|ci|sandbox)(-[a-z0-9]+)*$" $environment) (not (regexMatch "(^|-)(prod|prd|production|live|dr|preprod)(-|$)" $environment)) -}}
true
{{- end -}}
{{- end -}}

{{/*
NetworkPolicy posture (K8S-03; ADR-015 Compliance; deployment doc section 13).
NetworkPolicy is the primary control for Connect REST, the JMX port and
Actuator, and the compensating control of the Connect REST exception, so a
production-like release (not sandbox-class) may disable it only with an
ARB-approved ADR-015 exception in networkPolicy.disabledException: id, owner,
compensatingControl and an expires date (YYYY-MM-DD) that has not passed. It is
checked here as well as in the schema, because schema validation can be
skipped. Keep it identical in both charts apart from the chart prefix and the
section number (the k8s gate compares the bodies).
*/}}
{{- define "open-finance-service.validateNetworkPolicyPosture" -}}
{{- $policy := .Values.networkPolicy | default dict -}}
{{- if and (not $policy.enabled) (not (include "open-finance-service.sandboxEnvironment" .)) -}}
{{- $exception := $policy.disabledException | default dict -}}
{{- $missing := list -}}
{{- range $key := list "id" "owner" "compensatingControl" "expires" -}}
{{- if not (get $exception $key) -}}{{- $missing = append $missing $key -}}{{- end -}}
{{- end -}}
{{- if $missing -}}
{{- fail (printf "networkPolicy.enabled=false is not allowed when global.environment is %q: NetworkPolicy is the primary control for Connect REST, JMX and Actuator (deployment doc section 13). Record an ARB-approved ADR-015 exception in networkPolicy.disabledException (id, owner, compensatingControl, expires); missing: %s" (.Values.global.environment | default "" | toString) (join ", " $missing)) -}}
{{- end -}}
{{- $expires := toString $exception.expires -}}
{{- if not (regexMatch "^[0-9]{4}-[0-9]{2}-[0-9]{2}" $expires) -}}
{{- fail (printf "networkPolicy.disabledException.expires %q must be a YYYY-MM-DD date" $expires) -}}
{{- end -}}
{{- if lt (substr 0 10 $expires) (now | date "2006-01-02") -}}
{{- fail (printf "networkPolicy.disabledException %q expired on %s; renew it with the ARB or enable networkPolicy (ADR-015 Compliance)" (toString $exception.id) (substr 0 10 $expires)) -}}
{{- end -}}
{{- end -}}
{{- end -}}
