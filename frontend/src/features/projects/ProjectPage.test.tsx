import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import ProjectPage from './ProjectPage'

describe('ProjectPage', () => {
  it('shows project documentation and allows switching live and develop refs', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      const body = url.includes('/api/me/sources') ? { items: [{ id: 2, name: 'Shop Backend', kind: 'PROJECT', canPropose: true }] }
        : { source: 2, path: 'README.md', ref: url.includes('ref=develop') ? 'DEVELOP' : 'LIVE', type: 'MARKDOWN', title: 'Shop Backend', frontmatter: {}, tags: [], sections: [{ headingPath: ['README'], anchor: 'readme', text: 'Dokumentation' }], links: [], commit: 'abc', lastCommit: 'def', lastAuthor: 'A', freshness: { commitsBehind: 0, lastChangedAt: new Date().toISOString() } }
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/projects/2']}><Routes><Route path="/projects/:id" element={<ProjectPage />} /></Routes></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByRole('heading', { name: 'Shop Backend' })).toBeVisible()
    expect(screen.getByText('Dokumentation')).toBeVisible()
    expect(screen.getByRole('button', { name: /Entwicklungsstand/i })).toBeVisible()
  })
})
