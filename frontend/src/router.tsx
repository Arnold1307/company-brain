import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createBrowserRouter, Navigate, Outlet, RouterProvider, useParams } from 'react-router-dom'
import LoginPage from './features/auth/LoginPage'
import StatusPage from './features/status/StatusPage'
import OnboardingPage from './features/onboarding/OnboardingPage'
import ProfilePage from './features/profile/ProfilePage'
import HelpPage from './features/help/HelpPage'
import UsersPage from './features/admin/UsersPage'
import VaultPage from './features/vault/VaultPage'
import ProjectList from './features/projects/ProjectList'
import ProjectPage from './features/projects/ProjectPage'
import AppShell from './shared/ui/AppShell'
import StartPage from './features/start/StartPage'
import ChangesPage from './features/changes/ChangesPage'
import FindingsPage from './features/findings/FindingsPage'
import FindingDetail from './features/findings/FindingDetail'
import ProposalsPage from './features/proposals/ProposalsPage'
import ProposalEditor from './features/proposals/ProposalEditor'
import ChatPage from './features/chat/ChatPage'
import ContextPage from './features/context/ContextPage'
import AgentsPage from './features/agents/AgentsPage'
import WikiPage from './features/wiki/WikiPage'
import SetupPage from './features/setup/SetupPage'
import SettingsPage from './features/settings/SettingsPage'
import SourcesPage from './features/settings/SourcesPage'
import DocGenPage from './features/docgen/DocGenPage'
import { GlobalHelpLayout } from './shared/ui/PageHelp'

function GoLiveRedirect() { const { id } = useParams(); return <Navigate to={`/projects/${id}?tab=go-live`} replace /> }
function ActivateRedirect() { return <Navigate to={{ pathname: '/konto-einrichten', search: window.location.search }} replace /> }
function ProtectedLayout() { return <AppShell><Outlet /></AppShell> }
const router = createBrowserRouter([
  { element: <GlobalHelpLayout />, children: [
  { path: '/einrichtung', element: <SetupPage /> },
  { path: '/login', element: <LoginPage /> },
  { path: '/konto-einrichten', element: <LoginPage activation /> },
  { path: '/activate', element: <ActivateRedirect /> },
  { path: '/onboarding', element: <OnboardingPage /> },
  { path: '/onboarding/gitlab', element: <OnboardingPage gitlabOnly /> },
  { element: <ProtectedLayout />, children: [
    { path: '/profile', element: <ProfilePage /> },
    { path: '/help', element: <HelpPage /> },
    { path: '/admin/users', element: <UsersPage /> },
    { path: '/einstellungen', element: <SettingsPage /> },
    { path: '/quellen', element: <SourcesPage /> },
    { path: '/', element: <StartPage /> },
    { path: '/chat', element: <ChatPage /> },
    { path: '/context', element: <ContextPage /> },
    { path: '/agents', element: <AgentsPage /> },
    { path: '/wiki', element: <WikiPage /> },
    { path: '/changes', element: <ChangesPage /> },
    { path: '/findings', element: <FindingsPage /> },
    { path: '/findings/:id', element: <FindingDetail /> },
    { path: '/proposals', element: <ProposalsPage /> },
    { path: '/proposals/new', element: <ProposalEditor /> },
    { path: '/vault', element: <VaultPage /> },
    { path: '/projects', element: <ProjectList /> },
    { path: '/projects/:id', element: <ProjectPage /> },
    { path: '/projects/:id/go-live', element: <GoLiveRedirect /> },
    { path: '/doku', element: <DocGenPage /> },
    { path: '/doku/:runId', element: <DocGenPage /> },
    { path: '/status', element: <StatusPage /> },
    { path: '*', element: <Navigate to="/" replace /> },
  ] },
  ] },
])

const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 30_000, retry: 1 } } })

export default function AppRouter() {
  return <QueryClientProvider client={queryClient}><RouterProvider router={router} /></QueryClientProvider>
}
