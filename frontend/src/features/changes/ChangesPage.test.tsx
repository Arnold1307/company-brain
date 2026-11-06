import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ChangesPage from './ChangesPage'

const item = { id: 8, source: 2, kind: 'CHANGELOG', occurredAt: '2026-11-03T00:00:00Z', author: 'a', commit: 'c', path: 'CHANGELOG.md', version: null, text: 'API erweitert', stage: 'NOT_LIVE', liveSince: null }

function mount(items: unknown[]) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    const body = url.includes('translation') ? { text: 'x', generatedByAi: true } : { items: url.includes('stage=NOT_LIVE') ? items : [] }
    return new Response(JSON.stringify(body), { status: 200 })
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><MemoryRouter><ChangesPage /></MemoryRouter></QueryClientProvider>)
  return fetchMock
}

afterEach(() => vi.unstubAllGlobals())

describe('ChangesPage', () => {
  it('gives a next step when empty', async () => {
    mount([])
    expect(await screen.findByRole('heading', { name: 'Noch nichts offen' })).toBeVisible()
    expect(screen.getByText(/Dokumentation und Änderungen/)).toBeVisible()
  })

  it('requests NOT_LIVE after clicking the filter and links to an existing route', async () => {
    const user = userEvent.setup()
    const fetchMock = mount([item])
    await screen.findByRole('heading', { name: 'Noch nichts offen' })
    await user.click(screen.getByRole('button', { name: /Noch nicht live/ }))
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => String(url) === '/api/changes?stage=NOT_LIVE')).toBe(true))
    expect(screen.getByRole('button', { name: /Noch nicht live/ })).toHaveAttribute('aria-pressed', 'true')
    expect(await screen.findByRole('link', { name: /API erweitert/ })).toHaveAttribute('href', '/projects/2?tab=go-live')
  })
})
