import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import AppShell from '../../shared/ui/AppShell'
import UsersPage from './UsersPage'

const adminSession = { id: 1, name: 'Ada Admin', email: 'ada@example.test', role: 'ADMIN', onboarding: { completed: true, step: 5 }, gitlab: { state: 'CONNECTED', username: 'ada', expiresAt: null, canPropose: false }, sso: null }
const userSession = { ...adminSession, role: 'USER' }
const users = { items: [{ id: 2, name: 'Mara', email: 'mara@example.test', role: 'USER', status: 'ACTIVE', gitlabUsername: 'mara-gitlab', lastLoginAt: '2026-11-06T12:00:00Z' }], page: 0, size: 50, total: 1 }

function Location() { const location = useLocation(); return <output data-testid="location">{location.pathname}</output> }
function mount(role: 'ADMIN' | 'USER', responses: Record<string, Response> = {}) {
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = String(input)
    if (path === '/api/session') return new Response(JSON.stringify(role === 'ADMIN' ? adminSession : userSession), { status: 200 })
    const response = responses[`${init?.method ?? 'GET'} ${path}`] ?? responses[path]
    return response?.clone() ?? new Response(JSON.stringify(users), { status: 200 })
  }))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/admin/users']}><Routes><Route path="/admin/users" element={<AppShell><UsersPage /></AppShell>} /></Routes><Location /></MemoryRouter></QueryClientProvider>)
}

describe('admin user management', () => {
  it('shows administration navigation only to administrators', async () => {
    mount('USER')
    await waitFor(() => expect(screen.getByRole('heading', { name: 'Benutzerverwaltung' })).toBeVisible()
    )
    expect(screen.queryByRole('link', { name: 'Benutzerverwaltung' })).not.toBeInTheDocument()
    mount('ADMIN')
    expect(await screen.findByRole('link', { name: 'Benutzerverwaltung' })).toBeVisible()
  })

  it('shows account status, last login and gitlab username, but never renders a PAT', async () => {
    mount('ADMIN')
    expect(await screen.findByText('mara@example.test')).toBeVisible()
    expect(screen.getByText('Aktiv')).toBeVisible()
    expect(screen.getByText('mara-gitlab')).toBeVisible()
    expect(screen.getByText(new Date('2026-11-06T12:00:00Z').toLocaleString('de-DE'))).toBeVisible()
    expect(document.body.textContent).not.toMatch(/glpat-|personal access token/i)
  })

  it('displays an issued one-time link once without clickable anchor and copies it', async () => {
    const link = 'https://brain.example.test/konto-einrichten?token=secret-once'
    mount('ADMIN', { 'GET /api/admin/users': new Response(JSON.stringify({ items: [], page: 0, size: 50, total: 0 }), { status: 200 }), 'POST /api/admin/users': new Response(JSON.stringify({ id: 3, email: 'new@example.test', name: 'Neu', role: 'USER', status: 'INVITED', link }), { status: 201 }), '/api/admin/users/2/reset-link': new Response(JSON.stringify({ link }), { status: 200 }) })
    const clipboard = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: clipboard } })
    await screen.findByRole('heading', { name: 'Benutzerverwaltung' })
    fireEvent.click(screen.getAllByRole('button', { name: 'Einladen' })[0])
    fireEvent.change(screen.getByLabelText('E-Mail'), { target: { value: 'new@example.test' } })
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Neu' } })
    fireEvent.click(screen.getByRole('button', { name: 'Einladung erstellen' }))
    expect(await screen.findByText(link)).toBeVisible()
    expect(screen.queryByRole('link', { name: link })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Link kopieren' }))
    await waitFor(() => expect(clipboard).toHaveBeenCalledWith(link))
    expect(screen.getAllByText(link)).toHaveLength(1)
  })

  it('asks before deactivation and explains that sessions and stored access are removed', async () => {
    mount('ADMIN')
    await screen.findByText('mara@example.test')
    fireEvent.click(screen.getByRole('button', { name: 'Sperren' }))
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByText(/Sessions und gespeicherter Zugang/)).toBeVisible()
  })

  it('explains LAST_ADMIN errors', async () => {
    mount('ADMIN', { 'GET /api/admin/users': new Response(JSON.stringify({ items: [{ ...users.items[0], id: 2, role: 'ADMIN', name: 'Bea', email: 'bea@example.test' }], page: 0, size: 50, total: 1 }), { status: 200 }), 'PATCH /api/admin/users/2': new Response(JSON.stringify({ code: 'LAST_ADMIN' }), { status: 409 }) })
    await screen.findByText('bea@example.test')
    fireEvent.click(screen.getByRole('button', { name: 'Sperren' }))
    fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Sperren bestätigen' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/letzte Administrator/)
  })

  it('offers invitation from an empty list', async () => {
    mount('ADMIN', { '/api/admin/users': new Response(JSON.stringify({ items: [], page: 0, size: 50, total: 0 }), { status: 200 }) })
    expect(await screen.findByText(/Noch keine Benutzer/)).toBeVisible()
    expect(screen.getAllByRole('button', { name: 'Einladen' })[0]).toBeVisible()
  })
})
