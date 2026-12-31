import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import VaultPage from './VaultPage'

describe('VaultPage', () => {
  it('shows a document and its freshness', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      const body = url.includes('/api/me/sources') ? { items: [{ id: 1, name: 'Company Vault', kind: 'VAULT', canPropose: false }] }
        : url.includes('/vault/tree') ? { notes: [{ path: 'README.md', title: 'README' }] }
          : url.includes('/vault/graph') ? { nodes: [], edges: [] }
            : { source: 1, path: 'README.md', ref: 'MAIN', type: 'MARKDOWN', title: 'README', frontmatter: {}, tags: [], sections: [{ headingPath: ['README'], anchor: 'readme', text: 'Inhalt' }], links: [], commit: 'abc', lastCommit: 'def', lastAuthor: 'A', freshness: { commitsBehind: 34, lastChangedAt: new Date().toISOString() } }
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter><VaultPage /></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByText('Inhalt')).toBeVisible()
    expect(screen.getByText(/seit 34 Commits/i)).toBeVisible()
  })

  it('lets a graph node be selected from the keyboard', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      const body = url.includes('/api/me/sources') ? { items: [{ id: 1, name: 'Company Vault', kind: 'VAULT', canPropose: false }] }
        : url.includes('/vault/tree') ? { notes: [{ path: 'Andere.md', title: 'Andere' }, { path: 'Versand.md', title: 'Versand' }] }
          : url.includes('/vault/graph') ? { nodes: [{ id: 'note:Versand.md', kind: 'NOTE', label: 'Versand' }], edges: [] }
            : { source: 1, path: 'README.md', ref: 'MAIN', type: 'MARKDOWN', title: url.includes('path=Versand.md') ? 'Versand' : 'Andere', frontmatter: {}, tags: [], sections: [{ headingPath: ['README'], anchor: 'readme', text: 'Paketversand' }], links: [], commit: 'abc', lastCommit: 'def', lastAuthor: 'A', freshness: { commitsBehind: 0, lastChangedAt: new Date().toISOString() } }
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    const { container } = render(<QueryClientProvider client={client}><MemoryRouter><VaultPage /></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByRole('heading', { name: 'Andere' })).toBeVisible()
    await waitFor(() => expect(container.querySelector('.knowledge-map [role="button"]')).not.toBeNull())
    const node = container.querySelector('.knowledge-map [role="button"]')
    if (!(node instanceof SVGGElement)) throw new Error('Knowledge map node missing')
    node.focus()
    fireEvent.keyDown(node, { key: 'Enter' })
    expect(await screen.findByRole('heading', { name: 'Versand' })).toBeVisible()
  })
})
