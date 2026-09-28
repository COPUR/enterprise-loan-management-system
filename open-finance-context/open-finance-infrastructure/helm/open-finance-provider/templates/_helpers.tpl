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

{{- define "open-finance-provider.serviceAccountName" -}}
{{- if .Values.serviceAccount.create -}}
{{- default (include "open-finance-provider.fullname" .) .Values.serviceAccount.name -}}
{{- else -}}
{{- required "serviceAccount.name is required when serviceAccount.create=false" .Values.serviceAccount.name -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-provider.image" -}}
{{- if .Values.image.digest -}}
{{- printf "%s@%s" .Values.image.repository .Values.image.digest -}}
{{- else -}}
{{- printf "%s:%s" .Values.image.repository .Values.image.tag -}}
{{- end -}}
{{- end -}}

{{- define "open-finance-provider.connectImage" -}}
{{- if .Values.kafkaConnect.image.digest -}}
{{- printf "%s@%s" .Values.kafkaConnect.image.repository .Values.kafkaConnect.image.digest -}}
{{- else -}}
{{- printf "%s:%s" .Values.kafkaConnect.image.repository .Values.kafkaConnect.image.tag -}}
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
