import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClientProvider } from '@tanstack/react-query'
import { I18nextProvider } from 'react-i18next'
import { RouterProvider } from 'react-router'
import '@fontsource/inter/400.css'
import '@fontsource/inter/500.css'
import '@fontsource/inter/600.css'
import '@fontsource/cormorant-garamond/500.css'
import '@fontsource/cormorant-garamond/600.css'
import '@/styles/globals.css'
import i18n from '@/lib/i18n'
import { queryClient } from '@/lib/queryClient'
import { router } from '@/router'
import { WorkspaceConfirmProvider } from '@/components/WorkspaceConfirmDialog'
import { ToastViewport } from '@/components/ui/toast-viewport'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <I18nextProvider i18n={i18n}>
      <QueryClientProvider client={queryClient}>
        <WorkspaceConfirmProvider>
          <RouterProvider router={router} />
          <ToastViewport />
        </WorkspaceConfirmProvider>
      </QueryClientProvider>
    </I18nextProvider>
  </StrictMode>,
)
