import { useEffect, useRef, useState } from 'react'
import { api, apiPaths, ApiError } from '../../../shared/api/client'
import type { SetupGitLabProject, SetupGitLabProjectPage, SourcesSelection } from '../../../shared/api/client'

type Props = {
  mode?: 'setup' | 'admin'
  setupCode?: string
  codeRequired?: boolean
  initialSelection?: SourcesSelection | null
  onCompleted: () => void
}

async function fetchGitLabProjects(
  mode: 'setup' | 'admin',
  setupCode: string,
  search: string,
  page: number,
  signal?: AbortSignal,
): Promise<SetupGitLabProjectPage> {
  const headers: Record<string, string> = {}
  if (mode === 'setup' && setupCode) {
    headers['X-Setup-Code'] = setupCode
  }
  const endpoint = mode === 'admin' ? apiPaths.adminGitLabProjects : apiPaths.setupGitLabProjects
  return api<SetupGitLabProjectPage>(
    `${endpoint}?page=${page}&search=${encodeURIComponent(search)}`,
    { headers, signal },
  )
}

type SelectedProject = {
  developBranch: string
  liveBranch: string
  codePathsText: string
}

export default function SourcesStep({
  mode = 'setup',
  setupCode = '',
  codeRequired = false,
  initialSelection = null,
  onCompleted,
}: Props) {
  const [projects, setProjects] = useState<SetupGitLabProject[]>([])
  const [search, setSearch] = useState('')
  const [loading, setLoading] = useState(!(mode === 'setup' && codeRequired))
  const [loadingMore, setLoadingMore] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [reloadCount, setReloadCount] = useState(0)
  const [page, setPage] = useState(1)
  const [hasMoreProjects, setHasMoreProjects] = useState(false)
  const loadMoreController = useRef<AbortController | null>(null)
  const [vaultPath, setVaultPath] = useState<string>(initialSelection?.vault?.path ?? '')
  const [selectedProjects, setSelectedProjects] = useState<Record<string, SelectedProject>>(() => {
    const map: Record<string, SelectedProject> = {}
    for (const p of initialSelection?.projects ?? []) {
      map[p.path] = {
        developBranch: p.developBranch ?? 'main',
        liveBranch: p.liveBranch,
        codePathsText: p.codePaths?.join(', ') ?? '',
      }
    }
    return map
  })

  useEffect(() => {
    if (mode === 'setup' && codeRequired) {
      return
    }
    const controller = new AbortController()
    loadMoreController.current?.abort()
    loadMoreController.current = null
    const loadFirstPage = async () => {
      setLoading(true)
      setLoadingMore(false)
      setError(null)
      setProjects([])
      setPage(1)
      setHasMoreProjects(false)
      try {
        const res = await fetchGitLabProjects(mode, setupCode, search, 1, controller.signal)
        if (!controller.signal.aborted) {
          setProjects(res.items)
          setHasMoreProjects(res.hasMore)
        }
      } catch (err) {
        if (!controller.signal.aborted) {
          setError(err instanceof ApiError ? (err.problem.detail ?? 'Projekte konnten nicht geladen werden.') : 'Projekte konnten nicht geladen werden.')
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      }
    }
    void loadFirstPage()
    return () => {
      controller.abort()
      loadMoreController.current?.abort()
    }
  }, [codeRequired, mode, reloadCount, search, setupCode])

  const loadMoreProjects = async () => {
    if (loadingMore || !hasMoreProjects) return
    const nextPage = page + 1
    const controller = new AbortController()
    loadMoreController.current = controller
    setLoadingMore(true)
    setError(null)
    try {
      const res = await fetchGitLabProjects(mode, setupCode, search, nextPage, controller.signal)
      if (!controller.signal.aborted) {
        setProjects((current) => [...current, ...res.items])
        setPage(nextPage)
        setHasMoreProjects(res.hasMore)
      }
    } catch (err) {
      if (!controller.signal.aborted) {
        setError(err instanceof ApiError ? (err.problem.detail ?? 'Weitere Projekte konnten nicht geladen werden.') : 'Weitere Projekte konnten nicht geladen werden.')
      }
    } finally {
      if (!controller.signal.aborted) {
        setLoadingMore(false)
        loadMoreController.current = null
      }
    }
  }

  const toggleProject = (proj: SetupGitLabProject, checked: boolean) => {
    setSelectedProjects((prev) => {
      if (!checked) {
        return Object.fromEntries(
          Object.entries(prev).filter(([key]) => key !== proj.pathWithNamespace),
        )
      }
      return {
        ...prev,
        [proj.pathWithNamespace]: {
          developBranch: proj.defaultBranch || 'main',
          liveBranch: proj.suggestedLiveBranch || 'prod',
          codePathsText: '',
        },
      }
    })
  }

  const updateLiveBranch = (path: string, liveBranch: string) => {
    setSelectedProjects((prev) => ({
      ...prev,
      [path]: { ...(prev[path] ?? { developBranch: 'main', liveBranch: 'prod', codePathsText: '' }), liveBranch },
    }))
  }

  const updateCodePaths = (path: string, codePathsText: string) => {
    setSelectedProjects((prev) => ({
      ...prev,
      [path]: { ...(prev[path] ?? { developBranch: 'main', liveBranch: 'prod', codePathsText: '' }), codePathsText },
    }))
  }

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!vaultPath) return
    setError(null)
    setSubmitting(true)
    try {
      const headers: Record<string, string> = {}
      if (mode === 'setup' && setupCode) {
        headers['X-Setup-Code'] = setupCode
      }
      const endpoint = mode === 'admin' ? apiPaths.adminSources : apiPaths.setupSources
      const vaultProj = projects.find((p) => p.pathWithNamespace === vaultPath)
      const body: SourcesSelection = {
        vault: { path: vaultPath, mainBranch: vaultProj?.defaultBranch ?? 'main' },
        projects: Object.entries(selectedProjects)
          .filter(([path]) => path !== vaultPath)
          .map(([path, cfg]) => {
            const found = projects.find((p) => p.pathWithNamespace === path)
            const codePaths = cfg.codePathsText
              .split(',')
              .map((entry) => entry.trim())
              .filter(Boolean)
            return {
              path,
              displayName: found?.name ?? path,
              developBranch: cfg.developBranch,
              liveBranch: cfg.liveBranch,
              ...(codePaths.length > 0 ? { codePaths } : {}),
            }
          }),
      }
      await api(endpoint, {
        method: 'PUT',
        headers,
        body: JSON.stringify(body),
      })
      onCompleted()
    } catch (err) {
      setError(err instanceof ApiError ? (err.problem.detail ?? 'Quellen konnten nicht gespeichert werden.') : 'Quellen konnten nicht gespeichert werden.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section>
      {mode === 'setup' && <p className="eyebrow">SCHRITT 3 VON 5</p>}
      <h1>Quellen auswählen</h1>
      <p className="page-lead">
        Wähle genau ein Wissensprojekt als Wissensbasis. Dort sucht Open Brain in Spezifikationen und Notizen. Füge darunter die Codeprojekte hinzu, die mit diesem Wissen verglichen werden sollen.
      </p>
      <label className="field">
        Projekte suchen
        <input
          type="search"
          aria-label="Projekte suchen"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Name oder Pfad …"
        />
      </label>
      {mode === 'setup' && codeRequired ? (
        <p role="status">Bitte zuerst den Einrichtungscode oben übernehmen.</p>
      ) : loading ? (
        <p role="status">Projekte werden geladen …</p>
      ) : projects.length === 0 ? (
        <div className="empty-card" role={error ? undefined : 'status'}>
          {error ? (
            <>
              <p role="alert">{error}</p>
              <button type="button" className="button" onClick={() => setReloadCount((count) => count + 1)}>
                Erneut versuchen
              </button>
            </>
          ) : (
            <>
              <h2>Keine Projekte gefunden</h2>
              <p>Prüfe den Suchbegriff oder ob dein GitLab-Zugriffstoken Leserechte auf mindestens ein Projekt hat.</p>
            </>
          )}
        </div>
      ) : (
        <form onSubmit={handleSubmit} className="stack">
          {error && (
            <div>
              <p role="alert">{error}</p>
              {hasMoreProjects && (
                <button type="button" className="button" onClick={() => void loadMoreProjects()}>
                  Weitere Projekte erneut laden
                </button>
              )}
            </div>
          )}
          {hasMoreProjects && !error && (
            <p className="status-note" role="status">
              Weitere Projekte sind verfügbar. Lade sie nach oder verfeinere die Suche.
            </p>
          )}
          <ul className="project-selection-list">
            {projects.map((proj) => {
              const isVault = vaultPath === proj.pathWithNamespace
              const isCodeProject = Boolean(selectedProjects[proj.pathWithNamespace]) && !isVault
              return (
                <li key={proj.id}>
                  <label>
                    <input
                      type="radio"
                      name="vault"
                      aria-label={`Wissensbasis ${proj.pathWithNamespace}`}
                      checked={isVault}
                      onChange={() => setVaultPath(proj.pathWithNamespace)}
                    />
                    Wissensbasis: <b>{proj.pathWithNamespace}</b>
                  </label>
                  <label>
                    <input
                      type="checkbox"
                      aria-label={`Code-Projekt ${proj.pathWithNamespace}`}
                      checked={isCodeProject}
                      disabled={isVault}
                      onChange={(e) => toggleProject(proj, e.target.checked)}
                    />
                    Code-Projekt
                  </label>
                  {isCodeProject && (
                    <>
                      <label>
                        Live-Branch ({proj.pathWithNamespace})
                        <input
                          type="text"
                          aria-label={`Live-Branch ${proj.pathWithNamespace}`}
                          value={selectedProjects[proj.pathWithNamespace]?.liveBranch ?? 'prod'}
                          onChange={(e) => updateLiveBranch(proj.pathWithNamespace, e.target.value)}
                        />
                      </label>
                      <details>
                        <summary>Erweitert</summary>
                        <label>
                          Code-Pfade für Doku ({proj.pathWithNamespace})
                          <input
                            type="text"
                            aria-label={`Code-Pfade ${proj.pathWithNamespace}`}
                            placeholder="z. B. src/**, app/**"
                            value={selectedProjects[proj.pathWithNamespace]?.codePathsText ?? ''}
                            onChange={(e) => updateCodePaths(proj.pathWithNamespace, e.target.value)}
                          />
                        </label>
                      </details>
                    </>
                  )}
                </li>
              )
            })}
          </ul>
          {hasMoreProjects && (
            <button type="button" className="button" onClick={() => void loadMoreProjects()} disabled={loadingMore}>
              {loadingMore ? 'Weitere Projekte werden geladen …' : 'Weitere Projekte laden'}
            </button>
          )}
          <button
            type="submit"
            className="button primary"
            disabled={submitting || !vaultPath || (mode === 'setup' && codeRequired)}
          >
            {mode === 'admin' ? 'Quellen speichern' : 'Weiter'}
          </button>
        </form>
      )}
    </section>
  )
}
