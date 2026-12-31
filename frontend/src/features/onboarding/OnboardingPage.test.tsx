import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import OnboardingPage from './OnboardingPage'

describe('OnboardingPage', () => {
  it('shows the welcome step and locks GitLab continuation before a PAT is validated', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => new Response(JSON.stringify(
      String(input).includes('gitlab-connection')
        ? { state: 'NOT_CONNECTED', baseUrl: 'https://gitlab.example.test' }
        : { step: init?.method === 'PATCH' ? 2 : 1, completed: false, workStyle: 'BUSINESS', usesObsidian: false, notifyByEmail: false },
    ), { status: 200, headers: { 'Content-Type': 'application/json' } })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter><OnboardingPage /></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByText(/willkommen/i)).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: /weiter/i }))
    expect((await screen.findAllByRole('heading', { name: /gitlab verbinden/i })).length).toBeGreaterThan(0)
    expect(screen.getByRole('button', { name: /zugang prüfen/i })).toBeDisabled()
    expect(screen.queryByRole('heading', { name: /deine quellen/i })).toBeNull()
  })
})
