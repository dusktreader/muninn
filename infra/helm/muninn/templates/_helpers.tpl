{{- define "muninn.keycloakAudience" -}}
{{- if .Values.keycloak.audienceBase64 -}}
{{- .Values.keycloak.audienceBase64 | b64dec -}}
{{- else -}}
{{- .Values.keycloak.audience -}}
{{- end -}}
{{- end -}}

{{- define "muninn.keycloakClientId" -}}
{{- if .Values.keycloak.clientIdBase64 -}}
{{- .Values.keycloak.clientIdBase64 | b64dec -}}
{{- else -}}
{{- .Values.keycloak.clientId -}}
{{- end -}}
{{- end -}}

{{- define "muninn.webOidcClientId" -}}
{{- if .Values.webUi.runtimeConfig.oidcClientIdBase64 -}}
{{- .Values.webUi.runtimeConfig.oidcClientIdBase64 | b64dec -}}
{{- else -}}
{{- .Values.webUi.runtimeConfig.oidcClientId -}}
{{- end -}}
{{- end -}}
