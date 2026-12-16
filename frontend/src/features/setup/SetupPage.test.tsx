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
          adminAuthenticated: true,
          missing: ['GITLAB_PAT'],
          vaultChosen: false,
          sources: { GITLAB_URL: 'ENV' },
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      ),
    )

    renderWithQuery(<SetupPage />, ['/einrichtung'])

    expect(await screen.findByText('Schritt 2 von 5: GitLab verbinden')).toBeInTheDocument()
    expect(screen.getByRole('progressbar', { name: 'Einrichtungsfortschritt' })).toHaveAttribute('aria-valuenow', '2')
    expect(await screen.findByLabelText('GitLab-Adresse')).toBeDisabled()
    expect(screen.getByLabelText('GitLab-Adresse')).toHaveValue('')
    expect(screen.getByText(/aus der Umgebung/)).toBeInTheDocument()
  })

  it('asks for setup code on reload when admin exists without active session and sends X-Setup-Code after confirm', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      if (url.includes('/api/setup/gitlab/projects')) {
        return new Response(
          JSON.stringify({
            items: [{ id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null }],
            hasMore: false,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      if (url.includes('/api/setup/gitlab')) {
        expect(new Headers(init?.headers).get('X-Setup-Code')).toBe('ABCD-1234')
        return new Response(
          JSON.stringify({ username: 'bot-user', expiresAt: '2099-12-31', scopes: ['read_api', 'read_repository'] }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response(
        JSON.stringify({
          required: true,
          adminExists: true,
          adminAuthenticated: false,
          missing: ['GITLAB_PAT'],
          vaultChosen: false,
          sources: {},
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    renderWithQuery(<SetupPage />, ['/einrichtung'])

    const continueButton = await screen.findByRole('button', { name: 'Weiter' })
    expect(continueButton).toBeDisabled()
    expect(screen.getByText('Bitte zuerst den Einrichtungscode oben übernehmen.')).toBeInTheDocument()

    const codeInput = screen.getByLabelText('Einrichtungscode')
    await userEvent.type(codeInput, 'ABCD-1234')
    await userEvent.type(screen.getByLabelText('GitLab-Zugriffstoken'), 'glpat-test-token')
    expect(continueButton).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Mit diesem Code fortfahren' }))
    expect(continueButton).toBeEnabled()

    await userEvent.click(continueButton)
    await waitFor(() => {
      expect(fetchSpy).toHaveBeenCalledWith('/api/setup/gitlab', expect.anything())
    })
  })

  it('does not fetch GitLab projects on step 3 until setup code is confirmed', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      if (url.includes('/api/setup/gitlab/projects')) {
        expect(new Headers(init?.headers).get('X-Setup-Code')).toBe('EFGH-5678')
        return new Response(
          JSON.stringify({
            items: [{ id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null }],
            hasMore: false,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response(
        JSON.stringify({
          required: true,
          adminExists: true,
          adminAuthenticated: false,
          missing: [],
          vaultChosen: false,
          sources: {},
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    renderWithQuery(<SetupPage />, ['/einrichtung'])

    expect(await screen.findByRole('heading', { name: 'Quellen auswählen' })).toBeInTheDocument()
    expect(screen.getByText('Bitte zuerst den Einrichtungscode oben übernehmen.')).toBeInTheDocument()
    expect(fetchSpy.mock.calls.some(([u]) => String(u).includes('/api/setup/gitlab/projects'))).toBe(false)

    await userEvent.type(screen.getByLabelText('Einrichtungscode'), 'EFGH-5678')
    await userEvent.click(screen.getByRole('button', { name: 'Mit diesem Code fortfahren' }))

    expect(await screen.findByLabelText('Wissensbasis firma/wissen')).toBeInTheDocument()
  })

  it('offers retry button when loading setup status fails once', async () => {
    let calls = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => {
      calls += 1
      if (calls === 1) {
        return new Response('Service Unavailable', { status: 503 })
      }
      return new Response(
        JSON.stringify({
          required: true,
          adminExists: false,
          adminAuthenticated: false,
          missing: ['GITLAB_PAT'],
          vaultChosen: false,
          sources: {},
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    renderWithQuery(<SetupPage />, ['/einrichtung'])

    expect(await screen.findByText('Der Einrichtungsstatus konnte nicht geladen werden.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Erneut versuchen' }))

    expect(await screen.findByRole('heading', { name: 'Ersten Administrator anlegen' })).toBeInTheDocument()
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

  it('explains when project search has no matches', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ items: [], hasMore: false }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    )

    renderWithQuery(<SourcesStep onCompleted={() => {}} />)

    expect(await screen.findByRole('heading', { name: 'Keine Projekte gefunden' })).toBeInTheDocument()
    expect(screen.getByText(/Prüfe den Suchbegriff oder ob dein GitLab-Zugriffstoken Leserechte/)).toBeInTheDocument()
  })

  it('offers a retry if loading projects fails', async () => {
    let calls = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => {
      calls += 1
      if (calls === 1) {
        return new Response(JSON.stringify({ detail: 'GitLab ist nicht erreichbar' }), {
          status: 503,
          headers: { 'Content-Type': 'application/problem+json' },
        })
      }
      return new Response(
        JSON.stringify({
          items: [{ id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null }],
          hasMore: false,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    renderWithQuery(<SourcesStep onCompleted={() => {}} />)

    expect(await screen.findByRole('alert')).toHaveTextContent('GitLab ist nicht erreichbar')
    await userEvent.click(screen.getByRole('button', { name: 'Erneut versuchen' }))
    expect(await screen.findByLabelText('Wissensbasis firma/wissen')).toBeInTheDocument()
  })

  it('loads more projects only when requested', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = new URL(typeof input === 'string' ? input : input.toString(), 'http://localhost')
      if (url.searchParams.get('page') === '1') {
        return new Response(
          JSON.stringify({
            items: [{ id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null }],
            hasMore: true,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      return new Response(
        JSON.stringify({
          items: [{ id: 2, pathWithNamespace: 'firma/shop', name: 'Shop', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: 'prod' }],
          hasMore: false,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      )
    })

    renderWithQuery(<SourcesStep onCompleted={() => {}} />)

    expect(await screen.findByLabelText('Wissensbasis firma/wissen')).toBeInTheDocument()
    expect(fetchSpy).toHaveBeenCalledTimes(1)
    await userEvent.click(screen.getByRole('button', { name: 'Weitere Projekte laden' }))

    expect(await screen.findByLabelText('Wissensbasis firma/shop')).toBeInTheDocument()
    expect(fetchSpy).toHaveBeenCalledTimes(2)
    expect(screen.queryByRole('button', { name: 'Weitere Projekte laden' })).not.toBeInTheDocument()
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

    const patInput = screen.getByLabelText('GitLab-Zugriffstoken')
    await userEvent.type(patInput, 'glpat-super-secret-value')
    await userEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Verbunden als @bot-user')
    })
    expect(patInput).toHaveValue('')
    expect(container.innerHTML).not.toContain('glpat-super-secret-value')
  })

  it('keeps the token available after a failed validation and explains missing scopes', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({
        code: 'GITLAB_SCOPE_MISSING',
        detail: 'required scopes missing',
      }), {
        status: 422,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    )

    renderWithQuery(<GitLabStep onCompleted={() => {}} />)

    const tokenInput = screen.getByLabelText('GitLab-Zugriffstoken')
    await userEvent.type(tokenInput, 'glpat-test-token')
    await userEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Aktiviere in GitLab die Berechtigungen read_api und read_repository')
    expect(tokenInput).toHaveValue('glpat-test-token')
  })

  it('reuses saved GitLab credentials when the fields are left empty', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ username: 'stored-user' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    )

    renderWithQuery(
      <GitLabStep
        mode="setup"
        sources={{ GITLAB_URL: 'DB', GITLAB_PAT: 'DB' }}
        onCompleted={() => {}}
      />,
    )

    expect(screen.getByLabelText('GitLab-Adresse')).toHaveValue('')
    expect(screen.getByLabelText('GitLab-Zugriffstoken')).toHaveValue('')
    await userEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    await waitFor(() => {
      expect(fetchSpy).toHaveBeenCalledWith(
        '/api/setup/gitlab',
        expect.objectContaining({
          body: JSON.stringify({ url: '', pat: '' }),
        }),
      )
    })
  })

  it('sends parsed codePaths for selected code projects', async () => {
    const requests: Array<{ url: string; method?: string; body?: string }> = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      requests.push({ url, method: init?.method, body: typeof init?.body === 'string' ? init.body : undefined })
      if (url.includes('/api/setup/gitlab/projects')) {
        return new Response(
          JSON.stringify({
            items: [
              { id: 1, pathWithNamespace: 'firma/wissen', name: 'Wissen', defaultBranch: 'main', branches: ['main'], suggestedLiveBranch: null },
              { id: 2, pathWithNamespace: 'firma/shop', name: 'Shop', defaultBranch: 'main', branches: ['main', 'prod'], suggestedLiveBranch: 'prod' },
            ],
            hasMore: false,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        )
      }
      if (url.includes('/api/setup/sources') && init?.method === 'PUT') {
        return new Response(null, { status: 204 })
      }
      return new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } })
    })

    const onCompleted = vi.fn()
    renderWithQuery(<SourcesStep onCompleted={onCompleted} />)

    await userEvent.click(await screen.findByLabelText('Wissensbasis firma/wissen'))
    await userEvent.click(screen.getByLabelText('Code-Projekt firma/shop'))
    await userEvent.click(screen.getByText('Erweitert'))
    await userEvent.type(screen.getByLabelText('Code-Pfade firma/shop'), 'src/**, lib/**')
    await userEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    await waitFor(() => {
      expect(onCompleted).toHaveBeenCalled()
    })
    const put = requests.find((r) => r.url.includes('/api/setup/sources') && r.method === 'PUT')
    expect(put?.body).toBeDefined()
    const payload = JSON.parse(put?.body ?? '{}')
    expect(payload.projects).toEqual([
      {
        path: 'firma/shop',
        displayName: 'Shop',
        developBranch: 'main',
        liveBranch: 'prod',
        codePaths: ['src/**', 'lib/**'],
      },
    ])
  })
})
