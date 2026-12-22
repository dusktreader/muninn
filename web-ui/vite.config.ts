import react from "@vitejs/plugin-react";
import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";
import { readFileSync } from "node:fs";

const appVersion = JSON.parse(readFileSync(new URL("./package.json", import.meta.url), "utf-8")).version as string;

const apiProxy = {
  "/v1": {
    target: process.env.MUNINN_API_PROXY_TARGET ?? "http://127.0.0.1:5000",
    timeout: 300_000,
    proxyTimeout: 300_000,
  },
  "/healthz": process.env.MUNINN_API_PROXY_TARGET ?? "http://127.0.0.1:5000",
  "/readyz": process.env.MUNINN_API_PROXY_TARGET ?? "http://127.0.0.1:5000",
  "/logout": process.env.MUNINN_API_PROXY_TARGET ?? "http://127.0.0.1:5000",
};

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  define: {
    __APP_VERSION__: JSON.stringify(appVersion),
  },
  resolve: {
    alias: mode === "test" ? [{
      find: "./auth-session",
      replacement: fileURLToPath(new URL("./src/test-auth-session.ts", import.meta.url)),
    }] : [],
  },
  server: {
    strictPort: true,
    proxy: apiProxy,
  },
  preview: {
    strictPort: true,
    proxy: apiProxy,
  },
}));
