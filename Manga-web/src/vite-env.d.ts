/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string
  readonly VITE_API_PROXY_TARGET?: string
  readonly VITE_AUTH_REQUEST_TIMEOUT_MS?: string
  readonly DEV_API_PROXY_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
