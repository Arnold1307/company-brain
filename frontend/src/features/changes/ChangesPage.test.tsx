import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import ChangesPage from './ChangesPage'

describe('ChangesPage', () => {
  it('filters changes to those not yet live and gives a next step when empty', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ items: [], page: 0, size: 20, total: 0 }), { status: 200 })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter><ChangesPage /></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByRole('heading', { name: 'Noch nichts offen' })).toBeVisible()
    expect(screen.getByText(/Dokumentation und Änderungen/)).toBeVisible()
    expect(screen.getByRole('button', { name: /Noch nicht live/ })).toBeVisible()
  })
})
