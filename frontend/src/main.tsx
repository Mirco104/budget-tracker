import { MutationCache, QueryCache, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App.tsx'
import { ApiError } from './api/client'
import './index.css'
import { preventFocusZoomOnIos } from './viewport'

// Ticket #85: no zoom into fields on iPhone and iPad
preventFocusZoomOnIos()

// A 401 means the session expired (30 days without use); asking for the user again shows the login page
function onError(error: Error) {
  if (error instanceof ApiError && error.problem.status === 401) {
    void queryClient.invalidateQueries({ queryKey: ['me'] })
  }
}

const queryClient = new QueryClient({
  // Ticket #244: a rejected request (4xx) gives the same answer again, so it shows at once instead of after retries
  defaultOptions: {
    queries: {
      retry: (failures, error) =>
        !(error instanceof ApiError && (error.problem.status ?? 0) >= 400 && (error.problem.status ?? 0) < 500) &&
        failures < 3,
    },
  },
  queryCache: new QueryCache({ onError }),
  mutationCache: new MutationCache({
    onError,
    // 27h: a booking, an item or an account can change what the bell reports
    onSuccess: (): void => {
      void queryClient.invalidateQueries({ queryKey: ['notifications'] })
    },
  }),
})

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <App />
    </QueryClientProvider>
  </StrictMode>,
)
