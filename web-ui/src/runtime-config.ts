export interface WebRuntimeConfig {
  oidcIssuer?: string;
  oidcClientId?: string;
  oidcRedirectUri?: string;
  apiUrl?: string;
}

declare global {
  interface Window {
    __MUNINN_CONFIG__?: WebRuntimeConfig;
  }
}

const runtimeConfig = typeof window === "undefined" ? undefined : window.__MUNINN_CONFIG__;

function configuredValue(key: keyof WebRuntimeConfig, fallback?: string): string | undefined {
  if (runtimeConfig && Object.prototype.hasOwnProperty.call(runtimeConfig, key)) return runtimeConfig[key]?.trim();
  return fallback?.trim();
}

export const webRuntimeConfig: WebRuntimeConfig = {
  oidcIssuer: configuredValue("oidcIssuer", import.meta.env.VITE_OIDC_ISSUER),
  oidcClientId: configuredValue("oidcClientId", import.meta.env.VITE_OIDC_CLIENT_ID),
  oidcRedirectUri: configuredValue("oidcRedirectUri", import.meta.env.VITE_OIDC_REDIRECT_URI),
  apiUrl: configuredValue("apiUrl", import.meta.env.VITE_MUNINN_API_URL),
};
