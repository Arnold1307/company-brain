import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createBrowserRouter, Navigate, Outlet, RouterProvider } from 'react-router-dom'
import LoginPage from './features/auth/LoginPage'
import StatusPage from './features/status/StatusPage'
import AppShell from './shared/ui/AppShell'

function ProtectedLayout() { return <AppShell><Outlet /></AppShell> }
function ComingSoon({ title }: { title: string }) { return <section className="page"><p className="eyebrow">OPEN BRAIN</p><h1>{title}</h1><p className="page-lead">Dieser Bereich wird gerade vorbereitet.</p></section> }

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  { path: '/activate', element: <LoginPage activation /> },
  { path: '/onboarding', element: <ComingSoon title="Konto einrichten" /> },
  { path: '/onboarding/gitlab', element: <ComingSoon title="GitLab verbinden" /> },
  { element: <ProtectedLayout />, children: [
    { path: '/vault', element: <ComingSoon title="Wissensraum" /> },
    { path: '/status', element: <StatusPage /> },
    { path: '*', element: <Navigate to="/vault" replace /> },
  ] },
])

const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 30_000, retry: 1 } } })

export default function AppRouter() {
  return <QueryClientProvider client={queryClient}><RouterProvider router={router} /></QueryClientProvider>
}
