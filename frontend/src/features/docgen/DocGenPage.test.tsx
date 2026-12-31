import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import DocGenPage from './DocGenPage'

function renderDocGen(initialEntry = '/doku') {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <Routes>
          <Route path="/doku" element={<DocGenPage pollIntervalMs={10} />} />
          <Route path="/doku/:runId" element={<DocGenPage pollIntervalMs={10} />} />
          <Route path="/quellen" element={<div>Quellen-Ansicht</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('DocGenPage', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('starts a run, polls RUNNING to DONE, and renders diff summary and files', async () => {
    let pollCount = 0
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      const method = init?.method ?? 'GET'
      if (url.endsWith('/api/session')) {
        return jsonResponse({
          id: 1,
          name: 'Mara',
          email: 'mara@firma.de',
          role: 'ADMIN',
          gitlab: { state: 'CONNECTED', canPropose: true },
          onboarding: { completed: true, step: 5 },
          sso: null,
        })
      }
      if (url.endsWith('/api/me/sources')) {
        return jsonResponse({
          items: [
            { id: 1, name: 'Vault', kind: 'VAULT', canPropose: true },
            { id: 2, name: 'Shop Backend', kind: 'PROJECT', canPropose: true },
          ],
        })
      }
      if (url.endsWith('/api/doc-runs') && method === 'GET') {
        return jsonResponse(
          pollCount >= 2
            ? [
                {
                  id: 7,
                  sourceId: 2,
                  projectPath: 'firma/shop',
                  template: 'SPEC',
                  targetFolder: 'generiert/shop',
                  status: 'DONE',
                  commit: '1234567abcdef1234567abcdef1234567abcdef1',
                  baseRunId: 5,
                  error: null,
                  maskedSecrets: 1,
                  createdBy: 1,
                  createdAt: '2026-12-02T08:00:00Z',
                  finishedAt: '2026-12-02T08:00:05Z',
                },
              ]
            : [],
        )
      }
      if (url.endsWith('/api/doc-runs') && method === 'POST') {
        return jsonResponse({ id: 7 }, 202)
      }
      if (url.endsWith('/api/doc-runs/7/diff')) {
        return jsonResponse({
          base: 5,
          head: 7,
          baseCommit: '0000000abcdef',
          headCommit: '1234567abcdef',
          codeCommits: ['feat: rabattlogik', 'fix: preisrundung'],
          files: [
            {
              path: 'spezifikation/index.md',
              kind: 'CHANGED',
              before: '# Alt',
              after: '# Neu',
            },
            {
              path: 'spezifikation/order.md',
              kind: 'ADDED',
              before: null,
              after: '# Order',
            },
          ],
        })
      }
      if (url.endsWith('/api/doc-runs/7')) {
        pollCount += 1
        return jsonResponse({
          id: 7,
          sourceId: 2,
          projectPath: 'firma/shop',
          template: 'SPEC',
          targetFolder: 'generiert/shop',
          status: pollCount === 1 ? 'RUNNING' : 'DONE',
          commit: pollCount === 1 ? null : '1234567abcdef1234567abcdef1234567abcdef1',
          baseRunId: 5,
          error: null,
          maskedSecrets: pollCount === 1 ? 0 : 1,
          createdBy: 1,
          createdAt: '2026-12-02T08:00:00Z',
          finishedAt: pollCount === 1 ? null : '2026-12-02T08:00:05Z',
          files:
            pollCount === 1
              ? []
              : [
                  {
                    path: 'spezifikation/index.md',
                    content: '# Neu',
                    contentHash: 'h1',
                    sourcePaths: ['src/Order.java'],
                  },
                  {
                    path: 'spezifikation/order.md',
                    content: '# Order',
                    contentHash: 'h2',
                    sourcePaths: ['src/Order.java'],
                  },
                ],
        })
      }
      return jsonResponse({}, 404)
    })

    renderDocGen('/doku')

    const startButton = await screen.findByRole('button', { name: 'Doku erzeugen' })
    await waitFor(() => expect(startButton).toBeEnabled())
    await userEvent.click(startButton)

    await waitFor(() => {
      expect(screen.getByText('Fertig')).toBeInTheDocument()
    })
    expect(screen.getByText('1 erkannte Secrets vor dem Senden maskiert')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Als ZIP' })).toHaveAttribute('href', '/api/doc-runs/7/export.zip')

    await userEvent.click(screen.getByRole('button', { name: 'Änderungen' }))
    expect(
      await screen.findByText('Seit letztem Lauf: 2 Code-Commits · 1 geändert · 1 neu · 0 entfallen'),
    ).toBeInTheDocument()
  })

  it('shows DOCGEN_CODE_DISABLED alert with /quellen link for admins', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      const method = init?.method ?? 'GET'
      if (url.endsWith('/api/session')) {
        return jsonResponse({
          id: 1,
          name: 'Admin',
          email: 'admin@firma.de',
          role: 'ADMIN',
          gitlab: { state: 'CONNECTED', canPropose: true },
          onboarding: { completed: true, step: 5 },
          sso: null,
        })
      }
      if (url.endsWith('/api/me/sources')) {
        return jsonResponse({
          items: [{ id: 3, name: 'Ohne Code-Pfade', kind: 'PROJECT', canPropose: true }],
        })
      }
      if (url.endsWith('/api/doc-runs') && method === 'GET') {
        return jsonResponse([])
      }
      if (url.endsWith('/api/doc-runs') && method === 'POST') {
        return jsonResponse(
          { code: 'DOCGEN_CODE_DISABLED', detail: 'Code-Analyse ist für dieses Projekt nicht aktiviert.' },
          422,
        )
      }
      return jsonResponse({}, 404)
    })

    renderDocGen('/doku')

    const startButton = await screen.findByRole('button', { name: 'Doku erzeugen' })
    await waitFor(() => expect(startButton).toBeEnabled())
    await userEvent.click(startButton)

    expect(await screen.findByRole('alert')).toHaveTextContent('Code-Analyse ist für dieses Projekt nicht aktiviert.')
    expect(screen.getByRole('link', { name: 'Quellen öffnen' })).toHaveAttribute('href', '/quellen')
  })

  it('shows 409 DOCGEN_CONFLICT paths without showing a success message', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString()
      const method = init?.method ?? 'GET'
      if (url.endsWith('/api/session')) {
        return jsonResponse({
          id: 1,
          name: 'Mara',
          email: 'mara@firma.de',
          role: 'USER',
          gitlab: { state: 'CONNECTED', canPropose: true },
          onboarding: { completed: true, step: 5 },
          sso: null,
        })
      }
      if (url.endsWith('/api/me/sources')) {
        return jsonResponse({
          items: [{ id: 2, name: 'Shop', kind: 'PROJECT', canPropose: true }],
        })
      }
      if (url.endsWith('/api/doc-runs') && method === 'GET') {
        return jsonResponse([])
      }
      if (url.endsWith('/api/doc-runs/9/diff')) {
        return jsonResponse({
          base: null,
          head: 9,
          baseCommit: null,
          headCommit: 'abcdef1',
          codeCommits: [],
          files: [],
        })
      }
      if (url.endsWith('/api/doc-runs/9/publish') && method === 'POST') {
        return jsonResponse(
          {
            code: 'DOCGEN_CONFLICT',
            detail: 'Vorhandene Vault-Notizen wurden manuell erstellt.',
            conflicts: ['generiert/shop/spezifikation/order.md'],
          },
          409,
        )
      }
      if (url.endsWith('/api/doc-runs/9')) {
        return jsonResponse({
          id: 9,
          sourceId: 2,
          projectPath: 'firma/shop',
          template: 'SPEC',
          targetFolder: 'generiert/shop',
          status: 'DONE',
          commit: 'abcdef1234567890',
          baseRunId: null,
          error: null,
          maskedSecrets: 0,
          createdBy: 1,
          createdAt: '2026-12-02T08:00:00Z',
          finishedAt: '2026-12-02T08:00:03Z',
          files: [
            {
              path: 'spezifikation/order.md',
              content: '# Order',
              contentHash: 'h1',
              sourcePaths: ['src/Order.java'],
            },
          ],
        })
      }
      return jsonResponse({}, 404)
    })

    renderDocGen('/doku/9')

    const publishButton = await screen.findByRole('button', { name: 'Ins Vault vorschlagen' })
    await userEvent.click(publishButton)

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Vorhandene Vault-Notizen wurden manuell erstellt.')
    expect(alert).toHaveTextContent('generiert/shop/spezifikation/order.md')
    expect(screen.queryByText(/Vorschlag im Vault erstellt/i)).not.toBeInTheDocument()
  })
})
