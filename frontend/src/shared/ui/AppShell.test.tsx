import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import AppShell from './AppShell'
import PageHelp from './PageHelp'

function Location() { const location = useLocation(); return <output data-testid="location">{location.pathname + location.search}</output> }
function mount(path: string, response: Response) {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><Routes><Route path="*" element={<AppShell><h1>Vault</h1></AppShell>} /></Routes><Location /></MemoryRouter></QueryClientProvider>)
}

describe('AppShell', () => {
  it('opens focused, page-specific help and closes with Escape', async () => {
    const user = userEvent.setup()
    mount('/vault', new Response(JSON.stringify({ id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', onboarding: { completed: true, step: 3 }, gitlab: { state: 'CONNECTED', username: 'mara', expiresAt: null, canPropose: false }, sso: null }), { status: 200 }))
    await screen.findByRole('heading', { name: 'Vault' })
    render(<MemoryRouter initialEntries={['/vault']}><PageHelp /></MemoryRouter>)
    const trigger = screen.getByRole('button', { name: 'Hilfe zu Wissensraum' })
    await user.click(trigger)
    expect(screen.getByRole('dialog', { name: 'Wissensraum' })).toBeVisible()
    expect(screen.getByText(/Wissensraum bündelt freigegebene Dokumente/)).toBeVisible()
    expect(screen.getByRole('button', { name: 'Hilfe schließen' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(trigger).toHaveFocus()
  })

  it('warns 14 days before access expires', async () => {
    mount('/vault', new Response(JSON.stringify({ id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', onboarding: { completed: true, step: 3 }, gitlab: { state: 'CONNECTED', username: 'mara', expiresAt: new Date(Date.now() + 14 * 86400000).toISOString(), canPropose: false }, sso: null }), { status: 200 }))
    expect(await screen.findByText(/Zugang gilt noch 14 Tage/)).toBeVisible()
  })

  it('does not warn 15 days before access expires', async () => {
    mount('/vault', new Response(JSON.stringify({ id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', onboarding: { completed: true, step: 3 }, gitlab: { state: 'CONNECTED', username: 'mara', expiresAt: new Date(Date.now() + 15 * 86400000).toISOString(), canPropose: false }, sso: null }), { status: 200 }))
    await waitFor(() => expect(screen.getByRole('heading', { name: 'Vault' })).toBeVisible())
    expect(screen.queryByText(/Zugang gilt noch/)).not.toBeInTheDocument()
  })

  it('redirects to login on an expired session', async () => {
    mount('/vault', new Response(JSON.stringify({ code: 'UNAUTHENTICATED' }), { status: 401 }))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/login?next=%2Fvault'))
  })

  it('shows a retryable error when the session request fails', async () => {
    const user = userEvent.setup()
    mount('/vault', new Response(JSON.stringify({ code: 'SERVER_ERROR' }), { status: 500 }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Die Sitzung konnte nicht geladen werden.')
    await user.click(screen.getByRole('button', { name: 'Erneut versuchen' }))
    expect(fetch).toHaveBeenCalledTimes(2)
  })

  it('keeps the requested page when GitLab connection is required', async () => {
    mount('/vault', new Response(JSON.stringify({ code: 'GITLAB_CONNECTION_REQUIRED' }), { status: 403 }))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/onboarding/gitlab?next=%2Fvault'))
  })

  it('counts open and in-progress findings in the navigation', async () => {
    const session = { id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', onboarding: { completed: true, step: 3 }, gitlab: { state: 'CONNECTED', username: 'mara', expiresAt: null, canPropose: false }, sso: null }
    const finding = { id: 1, type: 'WIDERSPRUCH', sources: [1], origin: 'NEU', status: 'OFFEN', stage: 'NOT_LIVE', title: 't', text: 't', evidence: [], history: [], createdAt: '2026-11-06T10:00:00Z', owners: [] }
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      const body = url.includes('status=OFFEN') ? { items: [finding, { ...finding, id: 2 }] }
        : url.includes('status=IN_BEARBEITUNG') ? { items: [{ ...finding, id: 3, status: 'IN_BEARBEITUNG' }] }
          : url.includes('/api/session') ? session
            : { items: [] }
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/vault']}><Routes><Route path="*" element={<AppShell><h1>Vault</h1></AppShell>} /></Routes></MemoryRouter></QueryClientProvider>)
    const link = await screen.findByRole('link', { name: /Befunde/ })
    await waitFor(() => expect(link).toHaveTextContent('3'))
  })
})
