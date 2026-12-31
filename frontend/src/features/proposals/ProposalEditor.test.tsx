import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ProposalEditor from './ProposalEditor'

const draft = { title: 'Retourenfrist', content: '# Retourenfrist\n\nEine geprüfte Notiz.', path: 'inbox/retouren.md', baseCommit: 'a'.repeat(40) }
const session = { id: 1, name: 'Mara', email: 'mara@example.test', role: 'USER', gitlab: { state: 'CONNECTED', canPropose: true }, onboarding: { completed: true, step: 5 }, sso: null }

describe('ProposalEditor', () => {
  beforeEach(() => { sessionStorage.clear() })

  function mount(fetcher: typeof fetch) {
    vi.stubGlobal('fetch', fetcher)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
    return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/proposals/new?kind=CHAT&id=3']}><Routes><Route path="/proposals/new" element={<ProposalEditor />} /></Routes></MemoryRouter></QueryClientProvider>)
  }

  it('does not submit before the user explicitly clicks submit', async () => {
    const fetcher = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/session') return Response.json(session)
      if (url === '/api/drafts') return Response.json(draft)
      return Response.json({ id: 1, branch: 'open-brain/mara/test', path: draft.path, commit: 'b'.repeat(40) }, { status: 201 })
    })
    mount(fetcher as typeof fetch)

    expect(await screen.findByRole('button', { name: 'Entwurf erstellen' })).toBeVisible()
    expect(fetcher).not.toHaveBeenCalledWith('/api/proposals', expect.anything())
    fireEvent.click(screen.getByRole('button', { name: 'Entwurf erstellen' }))
    expect(await screen.findByRole('button', { name: 'Vorschlag senden' })).toBeVisible()
    expect(fetcher).not.toHaveBeenCalledWith('/api/proposals', expect.anything())
  })

  it('submits the edited draft only after explicit confirmation', async () => {
    const fetcher = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/session') return Response.json(session)
      if (url === '/api/drafts') return Response.json(draft)
      if (url === '/api/proposals') return Response.json({ id: 1 }, { status: 201 })
      return Response.json({}, { status: 404 })
    })
    mount(fetcher as typeof fetch)
    fireEvent.click(await screen.findByRole('button', { name: 'Entwurf erstellen' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Vorschlag senden' }))
    await waitFor(() => expect(fetcher).toHaveBeenCalledWith('/api/proposals', expect.objectContaining({ method: 'POST' })))
    expect(await screen.findByText(/Vorschlag wurde übermittelt/)).toBeVisible()
  })

  it.each(['SECRET_FOUND', 'NO_WRITE_RIGHTS', 'BASE_CHANGED', 'UNAUTHORIZED'])('retains the draft after submit failure %s', async (code) => {
    const fetcher = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/session') return Response.json(session)
      if (url === '/api/drafts') return Response.json(draft)
      if (url === '/api/proposals') return Response.json({ code, detail: 'blocked' }, { status: code === 'UNAUTHORIZED' ? 401 : 409 })
      return Response.json({}, { status: 404 })
    })
    mount(fetcher as typeof fetch)
    fireEvent.click(await screen.findByRole('button', { name: 'Entwurf erstellen' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Vorschlag senden' }))

    await waitFor(() => expect(screen.getByRole('textbox', { name: 'Inhalt' })).toHaveValue(draft.content))
    expect(JSON.parse(sessionStorage.getItem('open-brain-proposal-draft') ?? '{}').content).toBe(draft.content)
    expect(screen.queryByRole('button', { name: /freigeben|genehmigen|mergen/i })).not.toBeInTheDocument()
  })
})
