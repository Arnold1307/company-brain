import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import GoLiveTab from './GoLiveTab'

describe('GoLiveTab', () => {
  it('shows an open merge request hint', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ source: 2, name: 'Shop Backend', notLive: [{ id: 8, source: 2, kind: 'CHANGELOG', occurredAt: '2026-11-03T00:00:00Z', author: 'a', commit: 'c', path: 'CHANGELOG.md', version: null, text: 'API erweitert', stage: 'NOT_LIVE', liveSince: null }], findingCounts: {}, findingOwners: ['mweber'], liveMergeRequestOpen: true, readmeFreshness: 34 }), { status: 200 })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/projects/2?tab=go-live']}><Routes><Route path="/projects/:id" element={<GoLiveTab />} /></Routes></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByRole('heading', { name: 'Shop Backend' })).toBeVisible()
    expect(screen.getAllByText('Go-live steht bevor')).toHaveLength(1)
    expect(screen.getAllByText('API erweitert').length).toBeGreaterThan(0)
    expect(screen.getByText('mweber')).toBeVisible()
  })
})
