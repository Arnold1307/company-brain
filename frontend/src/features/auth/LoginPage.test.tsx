import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import LoginPage from './LoginPage'

function Location() {
  const location = useLocation()
  return <output data-testid="location">{location.pathname + location.search}</output>
}

function renderLogin(path = '/login?next=%2Fvault', sso: { displayName: string } | null = null) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/login" element={<LoginPage sso={sso} />} />
          <Route path="/onboarding" element={<p>Onboarding</p>} />
          <Route path="/konto-einrichten" element={<LoginPage activation />} />
          <Route path="/vault" element={<p>Vault</p>} />
        </Routes>
        <Location />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

afterEach(() => vi.restoreAllMocks())

describe('LoginPage', () => {
  it('does not disclose sign-in failure details', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'SIGN_IN_FAILED', detail: 'Email address or password is wrong.' }), { status: 401 })))
    renderLogin()
    fireEvent.change(screen.getByLabelText('E-Mail'), { target: { value: 'mara@firma.de' } })
    fireEvent.change(screen.getByLabelText('Passwort'), { target: { value: 'falsch' } })
    fireEvent.click(screen.getByRole('button', { name: 'Anmelden' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('E-Mail oder Passwort stimmen nicht')
    expect(screen.getByRole('alert')).not.toHaveTextContent('mara@firma.de')
  })

  it('only shows Entra when SSO is configured', () => {
    renderLogin('/login', null)
    expect(screen.queryByRole('link', { name: /Entra/i })).not.toBeInTheDocument()
  })

  it('sends signed-in users without onboarding to onboarding', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', onboarding: { completed: false, step: 1 }, gitlab: { state: 'MISSING' }, sso: null }), { status: 200 })))
    renderLogin('/login?next=%2Fvault')
    fireEvent.change(screen.getByLabelText('E-Mail'), { target: { value: 'mara@example.test' } })
    fireEvent.change(screen.getByLabelText('Passwort'), { target: { value: 'CorrectHorse123!' } })
    fireEvent.click(screen.getByRole('button', { name: 'Anmelden' }))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/onboarding'))
  })

  it('renders the activation form under /konto-einrichten', () => {
    renderLogin('/konto-einrichten?token=abc')
    expect(screen.getByRole('heading', { name: 'Konto einrichten' })).toBeInTheDocument()
  })

  it('validates the password rule and explains an expired activation link', async () => {
    renderLogin('/konto-einrichten?token=expired')
    fireEvent.change(screen.getByLabelText('Neues Passwort'), { target: { value: 'short' } })
    fireEvent.click(screen.getByRole('button', { name: 'Konto aktivieren' }))
    expect(await screen.findByText(/mindestens 12 Zeichen/)).toBeVisible()
    fireEvent.change(screen.getByLabelText('Neues Passwort'), { target: { value: 'LongEnough123!' } })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'LINK_INVALID', detail: 'This link is no longer valid.' }), { status: 410 })))
    fireEvent.click(screen.getByRole('button', { name: 'Konto aktivieren' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/Link ist abgelaufen oder ungültig/)
  })
})
