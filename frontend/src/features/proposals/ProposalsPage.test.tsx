import { render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import ProposalsPage from './ProposalsPage'

describe('ProposalsPage', () => {
  beforeEach(() => {
    sessionStorage.clear()
  })

  function mount(fetcher: typeof fetch) {
    vi.stubGlobal('fetch', fetcher)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/proposals']}>
          <ProposalsPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )
  }

  it('renders loading state initially', async () => {
    const fetcher = vi.fn(() => new Promise(() => {}))
    mount(fetcher as unknown as typeof fetch)
    expect(screen.getByRole('status')).toHaveTextContent(/Vorschläge werden geladen/)
  })

  it('renders error alert when loading fails', async () => {
    const fetcher = vi.fn(async () => Response.json({ message: 'GitLab down' }, { status: 502 }))
    mount(fetcher as unknown as typeof fetch)
    expect(await screen.findByRole('alert')).toHaveTextContent(/Vorschläge sind gerade nicht verfügbar/)
  })

  it('renders empty message when no open proposals exist', async () => {
    const fetcher = vi.fn(async () => Response.json({ mergeRequests: [], branches: [] }))
    mount(fetcher as unknown as typeof fetch)
    expect(await screen.findByText('Es gibt derzeit keine offenen Vorschläge.')).toBeVisible()
  })

  it('renders merge requests and proposal branches with GitLab links', async () => {
    const data = {
      mergeRequests: [
        {
          iid: 42,
          title: 'Versandart Express ergänzen',
          url: 'https://gitlab.example.test/vault/-/merge_requests/42',
          sourceBranch: 'open-brain/syilmaz/express-4f2',
          status: 'OPEN',
          author: 'syilmaz',
          createdAt: '2026-11-01T12:00:00Z',
          diff: [],
        },
      ],
      branches: [
        {
          name: 'open-brain/alex/draft-branch',
          url: 'https://gitlab.example.test/vault/-/tree/open-brain/alex/draft-branch',
          status: 'BRANCH',
          author: 'alex',
          createdAt: '2026-11-02T10:00:00Z',
          diff: [],
        },
      ],
    }
    const fetcher = vi.fn(async () => Response.json(data))
    mount(fetcher as unknown as typeof fetch)

    expect(await screen.findByText('Versandart Express ergänzen')).toBeVisible()
    const mrLink = screen.getByRole('link', { name: 'Versandart Express ergänzen' })
    expect(mrLink).toHaveAttribute('href', 'https://gitlab.example.test/vault/-/merge_requests/42')

    expect(screen.getByText('open-brain/alex/draft-branch')).toBeVisible()
    const branchLink = screen.getByRole('link', { name: 'open-brain/alex/draft-branch' })
    expect(branchLink).toHaveAttribute('href', 'https://gitlab.example.test/vault/-/tree/open-brain/alex/draft-branch')
  })

  it('renders saved draft resume link when draft exists in sessionStorage', async () => {
    sessionStorage.setItem('open-brain-proposal-draft', JSON.stringify({ origin: { kind: 'CHAT', id: 5 } }))
    const fetcher = vi.fn(async () => Response.json({ mergeRequests: [], branches: [] }))
    mount(fetcher as unknown as typeof fetch)

    const link = await screen.findByRole('link', { name: 'Gespeicherten Entwurf fortsetzen' })
    expect(link).toHaveAttribute('href', '/proposals/new?kind=CHAT&id=5')
  })
})
