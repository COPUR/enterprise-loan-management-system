{{- define "open-finance-provider.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "open-finance-provider.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .Release.Name (include "open-finance-provider.name" .) | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-provider.labels" -}}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" }}
app.kubernetes.io/name: {{ include "open-finance-provider.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end -}}

{{- define "open-finance-provider.selectorLabels" -}}
app.kubernetes.io/name: {{ include "open-finance-provider.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/component: provider
{{- end -}}

{{- define "open-finance-provider.connectSelectorLabels" -}}
app.kubernetes.io/name: {{ include "open-finance-provider.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/component: kafka-connect
{{- end -}}

{{- define "open-finance-provider.registrationSelectorLabels" -}}
app.kubernetes.io/name: {{ include "open-finance-provider.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/component: connector-registration
{{- end -}}

{{/*
DNS egress rule shared by every NetworkPolicy. One rule set serves Kubernetes
(CoreDNS in kube-system, pod port 53) and OpenShift (dns-default in
openshift-dns, pod port 5353); NetworkPolicy applies after Service DNAT, so the
pod ports are listed. An empty list would admit every destination or port, so
it fails the render.
*/}}
{{- define "open-finance-provider.dnsEgressRule" -}}
{{- $dns := .Values.networkPolicy.dns -}}
{{- if not $dns.namespaces }}{{ fail "networkPolicy.dns.namespaces must not be empty" }}{{ end -}}
{{- if not $dns.ports }}{{ fail "networkPolicy.dns.ports must not be empty" }}{{ end -}}
- to:
{{- range $dns.namespaces }}
    - namespaceSelector:
        matchLabels:
          kubernetes.io/metadata.name: {{ . | quote }}
{{- end }}
  ports:
{{- range $dns.ports }}
    - {protocol: UDP, port: {{ . }}}
    - {protocol: TCP, port: {{ . }}}
{{- end }}
{{- end -}}

{{/*
Identity egress guard (DDD principles § 7 item 1 and § 8 item 8; deployment
doc § 5). The provider fetches OIDC discovery and the JWKS for
identity.issuerUri, so a NetworkPolicy without an identity provider peer would
reject every bearer token. It fails closed; additionalEgressCidrs does not
satisfy it, and an empty port list would admit every port.
*/}}
{{- define "open-finance-provider.validateIdentityEgress" -}}
{{- $identity := .Values.networkPolicy.identityEgress | default dict -}}
{{- if and (not $identity.namespaces) (not $identity.cidrs) -}}
{{- fail "networkPolicy.identityEgress needs namespaces or cidrs: identity.issuerUri requires egress for OIDC discovery and JWKS (deployment doc section 5)" -}}
{{- end -}}
{{- if not $identity.ports -}}
{{- fail "networkPolicy.identityEgress.ports must not be empty" -}}
{{- end -}}
{{- end -}}

{{/*
One approved egress CIDR, quoted. A /0 prefix (0.0.0.0/0, ::/0) admits every
address, so it fails the render even when schema validation is skipped
(UAE-C36).
*/}}
{{- define "open-finance-provider.approvedCidr" -}}
{{- $cidr := toString . -}}
{{- if regexMatch "/0+$" $cidr -}}
{{- fail (printf "networkPolicy egress CIDR %s admits every address; list only approved CIDRs, never 0.0.0.0/0 or ::/0" $cidr) -}}
{{- end -}}
{{- $cidr | quote -}}
{{- end -}}

{{/*
Deployment-configured tenant (XD-08; HLD § 3 principle 5), rendered as
OPF_TENANT_ID. It is required and checked again here because schema validation
can be skipped.
*/}}
{{- define "open-finance-provider.tenantId" -}}
{{- $tenant := (.Values.tenant | default dict).id | default "" | toString -}}
{{- if not (regexMatch "^[A-Za-z0-9._:-]{1,120}$" $tenant) -}}
{{- fail (printf "tenant.id %q must match ^[A-Za-z0-9._:-]{1,120}$: set the deployment-configured tenant (XD-08)" $tenant) -}}
{{- end -}}
{{- $tenant -}}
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
{{- define "open-finance-provider.sandboxEnvironment" -}}
{{- $environment := .Values.global.environment | default "" | toString | trim | lower -}}
{{- if and (regexMatch "^(local|dev|test|ci|sandbox)(-[a-z0-9]+)*$" $environment) (not (regexMatch "(^|-)(prod|prd|production|live|dr|preprod)(-|$)" $environment)) -}}
true
{{- end -}}
{{- end -}}

{{/*
NetworkPolicy posture (K8S-03; ADR-015 Compliance; deployment doc section 6).
NetworkPolicy is the primary control for Connect REST, the JMX port and
Actuator, and the compensating control of the Connect REST exception, so a
production-like release (not sandbox-class) may disable it only with an
ARB-approved ADR-015 exception in networkPolicy.disabledException: id, owner,
compensatingControl and an expires date (YYYY-MM-DD) that has not passed. It is
checked here as well as in the schema, because schema validation can be
skipped. Keep it identical in both charts apart from the chart prefix and the
section number (the k8s gate compares the bodies).
*/}}
{{- define "open-finance-provider.validateNetworkPolicyPosture" -}}
{{- $policy := .Values.networkPolicy | default dict -}}
{{- if and (not $policy.enabled) (not (include "open-finance-provider.sandboxEnvironment" .)) -}}
{{- $exception := $policy.disabledException | default dict -}}
{{- $missing := list -}}
{{- range $key := list "id" "owner" "compensatingControl" "expires" -}}
{{- if not (get $exception $key) -}}{{- $missing = append $missing $key -}}{{- end -}}
{{- end -}}
{{- if $missing -}}
{{- fail (printf "networkPolicy.enabled=false is not allowed when global.environment is %q: NetworkPolicy is the primary control for Connect REST, JMX and Actuator (deployment doc section 6). Record an ARB-approved ADR-015 exception in networkPolicy.disabledException (id, owner, compensatingControl, expires); missing: %s" (.Values.global.environment | default "" | toString) (join ", " $missing)) -}}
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

{{/*
Funds reservation posture (XD-12), rendered as OPF_FUNDS_RESERVATION_MODE. The
simulator renders only for a sandbox-class environment (implementation plan,
Data parity: no in-memory adapters in production profiles).
*/}}
{{- define "open-finance-provider.fundsReservationMode" -}}
{{- $mode := (.Values.funds | default dict).reservationMode | default "" | toString -}}
{{- if not (has $mode (list "unavailable" "simulator")) -}}
{{- fail (printf "funds.reservationMode %q must be unavailable or simulator (XD-12)" $mode) -}}
{{- end -}}
{{- if and (eq $mode "simulator") (not (include "open-finance-provider.sandboxEnvironment" .)) -}}
{{- fail (printf "funds.reservationMode=simulator is not allowed when global.environment is %q: the simulator is sandbox-only (local, dev, test, ci or sandbox, optionally with -<suffix>), and every other environment uses unavailable (XD-12)" (.Values.global.environment | default "" | toString)) -}}
{{- end -}}
{{- $mode -}}
{{- end -}}

{{/*
Ingress peers for the monitoring namespaces, including the OpenShift
user-workload Prometheus that scrapes ServiceMonitors in user namespaces. An
empty or null list would render "from: []", which admits every source, so it
fails the render (DDD principles § 8 item 8).
*/}}
{{- define "open-finance-provider.monitoringPeers" -}}
{{- if not .Values.networkPolicy.monitoringNamespaces }}{{ fail "networkPolicy.monitoringNamespaces must not be empty" }}{{ end -}}
{{- $peers := list -}}
{{- range .Values.networkPolicy.monitoringNamespaces -}}
{{- $peers = append $peers (dict "namespaceSelector" (dict "matchLabels" (dict "kubernetes.io/metadata.name" .))) -}}
{{- end -}}
{{- toYaml $peers -}}
{{- end -}}

{{/*
Public exposure guard (XD-14; UAE-C25, UAE-C26, UAE-C33). Route and Ingress
publish only the public API prefix, never the root path or the Actuator,
internal or OAuth 2.0 endpoints. It has no switch, so an overlay such as
values-openshift.yaml cannot relax it. Call with
(dict "key" "<values key>" "path" <path>); it returns the path.
*/}}
{{- define "open-finance-provider.publicPath" -}}
{{- $path := .path | default "" | toString -}}
{{- if or (not (hasPrefix "/" $path)) (regexMatch "^/+$" $path) (regexMatch "(?i)^/+(actuator|internal|oauth2)" $path) -}}
{{- fail (printf "%s %q is not a public API path: Route and Ingress must not publish /, /actuator, /internal or /oauth2" .key $path) -}}
{{- end -}}
{{- $path -}}
{{- end -}}

{{- define "open-finance-provider.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
{{- default (include "open-finance-provider.fullname" .) .Values.serviceAccount.name -}}
{{- else -}}
{{- required "serviceAccount.name is required when serviceAccount.create=false" .Values.serviceAccount.name -}}
{{- end -}}
{{- end -}}

{{/*
Image digest policy (deployment doc § 3 and § 5; HLD § 18.4). Controlled
environments set global.imagePolicy.requireDigest=true, and every rendered image
is then an immutable digest reference: image.digest and
kafkaConnect.image.digest are required, and each configured image string must
end in @sha256:<64 hex>. The default (false) keeps tag-based local renders.
Checked here as well as in the schema, because schema validation can be skipped.
*/}}
{{- define "open-finance-provider.requireDigest" -}}
{{- if dig "imagePolicy" "requireDigest" false (.Values.global | default dict) -}}true{{- end -}}
{{- end -}}

{{/*
A repository/tag/digest image block. Call with
(dict "root" $ "key" "<values key>" "image" <image values>).
*/}}
{{- define "open-finance-provider.imageReference" -}}
{{- $digest := .image.digest | default "" | toString -}}
{{- $required := include "open-finance-provider.requireDigest" .root -}}
{{- if $digest -}}
{{- if and $required (not (regexMatch "^sha256:[a-f0-9]{64}$" $digest)) -}}
{{- fail (printf "%s.digest %q must be sha256:<64 hex> when global.imagePolicy.requireDigest=true (deployment doc section 3)" .key $digest) -}}
{{- end -}}
{{- printf "%s@%s" .image.repository $digest -}}
{{- else if $required -}}
{{- fail (printf "%s.digest is required when global.imagePolicy.requireDigest=true (deployment doc section 3)" .key) -}}
{{- else -}}
{{- printf "%s:%s" .image.repository .image.tag -}}
{{- end -}}
{{- end -}}

{{/*
A configured image string. Call with
(dict "root" $ "key" "<values key>" "image" <reference>); it returns the reference.
*/}}
{{- define "open-finance-provider.pinnedImage" -}}
{{- $reference := .image | toString -}}
{{- if and (include "open-finance-provider.requireDigest" .root) (not (regexMatch "@sha256:[a-f0-9]{64}$" $reference)) -}}
{{- fail (printf "%s %q must be pinned by digest (<repository>@sha256:<64 hex>) when global.imagePolicy.requireDigest=true (deployment doc section 3)" .key $reference) -}}
{{- end -}}
{{- $reference -}}
{{- end -}}

{{- define "open-finance-provider.image" -}}
{{- include "open-finance-provider.imageReference" (dict "root" . "key" "image" "image" .Values.image) -}}
{{- end -}}

{{- define "open-finance-provider.connectImage" -}}
{{- include "open-finance-provider.imageReference" (dict "root" . "key" "kafkaConnect.image" "image" .Values.kafkaConnect.image) -}}
{{- end -}}

{{/*
The jmx-exporter sidecar image: a third-party image, mirrored, scanned and
signed like the first-party images (HLD § 18.4).
*/}}
{{- define "open-finance-provider.jmxExporterImage" -}}
{{- $image := required "kafkaConnect.jmxExporter.image is required" .Values.kafkaConnect.jmxExporter.image -}}
{{- include "open-finance-provider.pinnedImage" (dict "root" . "key" "kafkaConnect.jmxExporter.image" "image" $image) -}}
{{- end -}}

{{/*
Tooling images for the connector registration hook and the Helm test. Both
default to the Connect image, which ships /bin/sh and curl and runs as a
numeric non-root USER, so no manifest fixes runAsUser, runAsGroup or fsGroup
(DDD principles § 8 items 2 and 3; XD-20).
*/}}
{{- define "open-finance-provider.registrationImage" -}}
{{- with .Values.kafkaConnect.connector.registrationImage -}}
{{- include "open-finance-provider.pinnedImage" (dict "root" $ "key" "kafkaConnect.connector.registrationImage" "image" .) -}}
{{- else -}}
{{- include "open-finance-provider.connectImage" . -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-provider.testImage" -}}
{{- $tests := .Values.tests | default dict -}}
{{- with $tests.image -}}
{{- include "open-finance-provider.pinnedImage" (dict "root" $ "key" "tests.image" "image" .) -}}
{{- else -}}
{{- include "open-finance-provider.connectImage" . -}}
{{- end -}}
{{- end -}}

{{/*
Kafka clients configured on the Connect worker: the worker itself and the
producer, consumer and admin clients it creates for connectors. The Debezium
image entrypoint maps CONNECT_<PREFIX>X_Y to <prefix>x.y.
*/}}
{{- define "open-finance-provider.connectKafkaClientPrefixes" -}}
{{- join "," (list "" "PRODUCER_" "CONSUMER_" "ADMIN_") -}}
{{- end -}}

{{/*
Transport security for one Connect Kafka client (HLD § 18.1, deployment doc § 5).
Call with (dict "root" $ "prefix" "<PREFIX>").
*/}}
{{- define "open-finance-provider.connectKafkaClientEnv" -}}
{{- $root := .root -}}
- name: CONNECT_{{ .prefix }}SECURITY_PROTOCOL
  value: {{ $root.Values.kafka.security.protocol | quote }}
- name: CONNECT_{{ .prefix }}SASL_MECHANISM
  value: {{ $root.Values.kafka.security.saslMechanism | quote }}
- name: CONNECT_{{ .prefix }}SASL_JAAS_CONFIG
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.existingSecret.name }}
      key: {{ $root.Values.existingSecret.kafkaSaslJaasConfigKey }}
- name: CONNECT_{{ .prefix }}SSL_TRUSTSTORE_LOCATION
  value: /etc/open-finance/kafka-tls/truststore.p12
- name: CONNECT_{{ .prefix }}SSL_TRUSTSTORE_PASSWORD
  valueFrom:
    secretKeyRef:
      name: {{ $root.Values.existingSecret.name }}
      key: {{ $root.Values.existingSecret.kafkaTruststorePasswordKey }}
- name: CONNECT_{{ .prefix }}SSL_TRUSTSTORE_TYPE
  value: {{ $root.Values.kafka.security.truststoreType | quote }}
- name: CONNECT_{{ .prefix }}SSL_ENDPOINT_IDENTIFICATION_ALGORITHM
  value: https
{{- end -}}

{{/*
Value for SENSITIVE_PROPERTIES: every secret-backed CONNECT_* variable for every
client prefix. The Debezium entrypoint echoes each CONNECT_* variable that is
not listed, and setting the variable replaces the image default list, so the
keystore and key password names stay listed for every prefix (HLD § 18.3).
*/}}
{{- define "open-finance-provider.connectSensitiveProperties" -}}
{{- $names := list -}}
{{- range $prefix := include "open-finance-provider.connectKafkaClientPrefixes" . | splitList "," -}}
{{- range $suffix := list "SASL_JAAS_CONFIG" "SSL_TRUSTSTORE_PASSWORD" "SSL_KEYSTORE_PASSWORD" "SSL_KEY_PASSWORD" -}}
{{- $names = append $names (printf "CONNECT_%s%s" $prefix $suffix) -}}
{{- end -}}
{{- end -}}
{{- join "," $names -}}
{{- end -}}
