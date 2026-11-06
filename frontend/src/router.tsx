import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createBrowserRouter, Navigate, Outlet, RouterProvider } from 'react-router-dom'
import LoginPage from './features/auth/LoginPage'
import StatusPage from './features/status/StatusPage'
import OnboardingPage from './features/onboarding/OnboardingPage'
import ProfilePage from './features/profile/ProfilePage'
import HelpPage from './features/help/HelpPage'
import UsersPage from './features/admin/UsersPage'
import AppShell from './shared/ui/AppShell'

function ProtectedLayout() { return <AppShell><Outlet /></AppShell> }
function ComingSoon({ title }: { title: string }) { return <section className="page"><p className="eyebrow">OPEN BRAIN</p><h1>{title}</h1><p className="page-lead">Dieser Bereich wird gerade vorbereitet.</p></section> }

const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  { path: '/activate', element: <LoginPage activation /> },
  { path: '/onboarding', element: <OnboardingPage /> },
  { path: '/onboarding/gitlab', element: <OnboardingPage gitlabOnly /> },
  { element: <ProtectedLayout />, children: [
    { path: '/profile', element: <ProfilePage /> },
    { path: '/help', element: <HelpPage /> },
    { path: '/admin/users', element: <UsersPage /> },
    { path: '/vault', element: <ComingSoon title="Wissensraum" /> },
    { path: '/status', element: <StatusPage /> },
    { path: '*', element: <Navigate to="/vault" replace /> },
  ] },
])

const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 30_000, retry: 1 } } })

export default function AppRouter() {
  return <QueryClientProvider client={queryClient}><RouterProvider router={router} /></QueryClientProvider>
}
