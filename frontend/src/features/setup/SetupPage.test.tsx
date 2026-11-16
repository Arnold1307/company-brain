import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import AppShell from '../../shared/ui/AppShell'
import SetupPage from './SetupPage'
import GitLabStep from './steps/GitLabStep'
import SourcesStep from './steps/SourcesStep'
import AiStep from './steps/AiStep'

function renderWithQuery(ui: React.ReactNode, initialEntries = ['/']) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={initialEntries}>{ui}</MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('SetupPage and Setup Steps', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('redirects to /einrichtung on SETUP_REQUIRED', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input.toString()
      if (url.includes('/api/session')) {
        return new Response(
          JSON.stringify({ code: 'SETUP_REQUIRED', detail: 'Einrichtung erforderlich', status: 503 }),
          { status: 503, headers: { 'Content-Type': 'application/problem+json' } },
        )
      }
      if (url.includes('/api/setup')) {
        return new Response(
          JSON.stringify({
            required: true,
            adminExists: false,
            missing: ['GITLAB_PAT', 'AI_BASE_URL', 'AI_API_KEY', 'AI_CHAT_MODEL', 'AI_EMBEDDING_MODEL'],
            vaultChosen: false,
            sources: {},
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response('{}', { status: 200 })
    })

    renderWithQuery(
      <Routes>
        <Route path="/" element={<AppShell><div>Start</div></AppShell>} />
        <Route path="/einrichtung" element={<SetupPage />} />
      </Routes>,
      ['/'],
    )

    expect(await screen.findByRole('heading', { name: 'Ersten Administrator anlegen' })).toBeInTheDocument()
  })

  it('locks fields that come from the environment', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          required: true,
          adminExists: true,
          missing: ['GITLAB_PAT'],
          vaultChosen: false,
          sources: { GITLAB_URL: 'ENV' },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )

    renderWithQuery(<SetupPage />, ['/einrichtung'])

    expect(await screen.findByLabelText('GitLab-Adresse')).toBeDisabled()
    expect(screen.getByText('aus der Umgebung')).toBeInTheDocument()
  })

  it('requires exactly one knowledge base', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          items: [
            { id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null },
            { id: 2, pathWithNamespace: 'firma/shop', name: 'Shop', defaultBranch: 'main', branches: ['main', 'prod'], suggestedLiveBranch: 'prod' },
          ],
          hasMore: false,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )

    renderWithQuery(<SourcesStep onCompleted={() => {}} />)

    const submitButton = await screen.findByRole('button', { name: 'Weiter' })
    expect(submitButton).toBeDisabled()

    await userEvent.click(screen.getByLabelText('Wissensbasis firma/wissen'))
    expect(submitButton).toBeEnabled()
  })

  it('falls back to free text when no model list', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ models: [] }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    )

    renderWithQuery(<AiStep onCompleted={() => {}} />)

    const chatInput = await screen.findByLabelText('Chat-Modell')
    expect(chatInput.tagName).toBe('INPUT')
    expect(chatInput).toHaveAttribute('type', 'text')
  })

  it('never renders the PAT after submit', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({ username: 'bot-user', expiresAt: '2099-12-31', scopes: ['read_api', 'read_repository'] }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )

    const { container } = renderWithQuery(<GitLabStep onCompleted={() => {}} />)

    const patInput = screen.getByLabelText('Personal Access Token (PAT)')
    await userEvent.type(patInput, 'glpat-super-secret-value')
    await userEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Verbunden als @bot-user')
    })
    expect(patInput).toHaveValue('')
    expect(container.innerHTML).not.toContain('glpat-super-secret-value')
  })
})
