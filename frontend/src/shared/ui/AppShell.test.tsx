import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import AppShell from './AppShell'

function Location() { const location = useLocation(); return <output data-testid="location">{location.pathname + location.search}</output> }
function mount(path: string, response: Response) {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><Routes><Route path="*" element={<AppShell><h1>Vault</h1></AppShell>} /></Routes><Location /></MemoryRouter></QueryClientProvider>)
}

describe('AppShell', () => {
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

  it('keeps the requested page when GitLab connection is required', async () => {
    mount('/vault', new Response(JSON.stringify({ code: 'GITLAB_CONNECTION_REQUIRED' }), { status: 403 }))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/onboarding/gitlab?next=%2Fvault'))
  })
})
