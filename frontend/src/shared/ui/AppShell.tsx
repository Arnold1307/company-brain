import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom'
import { api, apiPaths, ApiError } from '../api/client'
import type { Session } from '../api/client'
import Logo from './Logo'
import type { FindingPage } from '../../features/findings/types'
import AssistantPanel from '../../features/assistant/AssistantPanel'
import { texts } from '../texts.de'

type Props = { children: ReactNode }

export default function AppShell({ children }: Props) {
  const location = useLocation()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [assistantOpen, setAssistantOpen] = useState(false)
  const [now, setNow] = useState(0)
  const sessionQuery = useQuery({ queryKey: ['session'], queryFn: () => api<Session>(apiPaths.session) })
  const openFindingsQuery = useQuery({ queryKey: ['findings', 'shell-count', 'OFFEN'], queryFn: () => api<FindingPage>('/api/findings?status=OFFEN&size=100'), enabled: !!sessionQuery.data })
  const progressFindingsQuery = useQuery({ queryKey: ['findings', 'shell-count', 'IN_BEARBEITUNG'], queryFn: () => api<FindingPage>('/api/findings?status=IN_BEARBEITUNG&size=100'), enabled: !!sessionQuery.data })
  const openFindingCount = (openFindingsQuery.data?.items.length ?? 0) + (progressFindingsQuery.data?.items.length ?? 0)
  const signOut = useMutation({
    mutationFn: () => api<undefined>(apiPaths.session, { method: 'DELETE' }),
    onSettled: async () => { await queryClient.clear(); navigate('/login', { replace: true }) },
  })
  useEffect(() => {
    if (!sessionQuery.isError || !(sessionQuery.error instanceof ApiError)) return
    const path = `${location.pathname}${location.search}`
    if (sessionQuery.error.problem.code === 'SETUP_REQUIRED') {
      navigate('/einrichtung', { replace: true })
    } else if (sessionQuery.error.problem.code === 'GITLAB_CONNECTION_REQUIRED') {
      navigate(`/onboarding/gitlab?next=${encodeURIComponent(path)}`, { replace: true, state: location.state })
    } else if (sessionQuery.error.status === 401) {
      navigate(`/login?next=${encodeURIComponent(path)}`, { replace: true, state: { from: location, draft: location.state?.draft } })
    }
  }, [location, navigate, sessionQuery.error, sessionQuery.isError])
  useEffect(() => {
    if (!sessionQuery.data || sessionQuery.data.onboarding?.completed) return
    if (location.pathname === '/onboarding' || location.pathname === '/onboarding/gitlab' || location.pathname === '/help') return
    const next = `${location.pathname}${location.search}`
    navigate(`/onboarding?next=${encodeURIComponent(next)}`, { replace: true, state: location.state })
  }, [location, navigate, sessionQuery.data])
  useEffect(() => {
    const timer = window.setTimeout(() => setNow(Date.now()), 0)
    return () => window.clearTimeout(timer)
  }, [])

  if (sessionQuery.isError) {
    const redirecting = sessionQuery.error instanceof ApiError && (
      sessionQuery.error.status === 401 ||
      sessionQuery.error.problem.code === 'SETUP_REQUIRED' ||
      sessionQuery.error.problem.code === 'GITLAB_CONNECTION_REQUIRED'
    )
    if (!redirecting) return <div className="loading" role="alert">
      <p>{texts.sessionLoadFailed}</p>
      <button type="button" onClick={() => void sessionQuery.refetch()}>{texts.retry}</button>
    </div>
  }
  if (sessionQuery.isPending || sessionQuery.isError) return <div className="loading" role="status">Open Brain wird geladen …</div>
  const session = sessionQuery.data
  const expiryDays = session.gitlab.expiresAt && now ? Math.ceil((Date.parse(session.gitlab.expiresAt) - now) / 86400000) : null
  const expiring = expiryDays !== null && expiryDays >= 0 && expiryDays <= 14

  return <div className="app-shell">
    <nav className="sidebar" aria-label="Hauptnavigation">
      <Link className="brand" to="/vault"><Logo /><span>Open Brain</span></Link>
      <div className="sidebar-navigation">
        <div className="nav-group">
          <p className="nav-label">ARBEITSBEREICH</p>
          <NavLink to="/" end className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Start</NavLink>
          <NavLink to="/chat" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Wissens-Chat</NavLink>
          <NavLink to="/context" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Kontext-Zirkel</NavLink>
          <NavLink to="/agents" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Agenten</NavLink>
        </div>
        <div className="nav-group">
          <p className="nav-label">WISSEN</p>
          <NavLink to="/wiki" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Code-Wiki</NavLink>
          <NavLink to="/vault" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Wissensraum</NavLink>
          <NavLink to="/projects" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Projekte</NavLink>
          <NavLink to="/doku" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Doku</NavLink>
        </div>
        <div className="nav-group">
          <p className="nav-label">ÄNDERUNGEN</p>
          <NavLink to="/changes" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Änderungen</NavLink>
          <NavLink to="/findings" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Befunde{openFindingCount > 0 && <span className="finding-count">{openFindingCount}</span>}</NavLink>
          <NavLink to="/proposals" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Vorschläge</NavLink>
        </div>
        <div className="nav-group">
          <p className="nav-label">KONTO UND SYSTEM</p>
          <NavLink to="/status" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Systemstatus</NavLink>
          <NavLink to="/profile" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Profil</NavLink>
          {session.role === 'ADMIN' && <NavLink to="/admin/users" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Benutzerverwaltung</NavLink>}
          {session.role === 'ADMIN' && <NavLink to="/quellen" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Quellen</NavLink>}
          {session.role === 'ADMIN' && <NavLink to="/einstellungen" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Einstellungen</NavLink>}
          <NavLink to="/help" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>Hilfe</NavLink>
        </div>
      </div>
      <div className="sidebar-user"><span className="avatar" aria-hidden="true">{session.name.slice(0, 1).toUpperCase()}</span><span><b>{session.name}</b><small>{session.email}</small></span><button type="button" className="quiet-button" onClick={() => signOut.mutate()} aria-label="Abmelden">↗</button></div>
    </nav>
    <main className="main-content">
      {expiring && <div className="expiry-warning" role="status">Zugang gilt noch {expiryDays} Tage. Bitte erneuere deinen GitLab-Zugang rechtzeitig.</div>}
      {children}
    </main>
    <aside className={`assistant-panel${assistantOpen ? ' open' : ''}`} aria-label="KI-Assistent">
      <div className="assistant-header"><span className="assistant-mark" aria-hidden="true">✳</span><div><b>Dein Denkraum</b><small>KI-Assistent</small></div><button className="assistant-close" type="button" onClick={() => setAssistantOpen(false)} aria-label="Assistent schließen">×</button></div>
      <AssistantPanel canPropose={session.gitlab.canPropose} />
    </aside>
    <button type="button" className="assistant-toggle" onClick={() => setAssistantOpen((open) => !open)} aria-expanded={assistantOpen}>KI-Assistent</button>
  </div>
}
