import { useEffect, useState } from 'react'
import { api, apiPaths, ApiError } from '../../../shared/api/client'
import type { SetupGitLabProject, SetupGitLabProjectPage, SourcesSelection } from '../../../shared/api/client'

type Props = {
  mode?: 'setup' | 'admin'
  setupCode?: string
  initialSelection?: SourcesSelection | null
  onCompleted: () => void
}

export default function SourcesStep({
  mode = 'setup',
  setupCode = '',
  initialSelection = null,
  onCompleted,
}: Props) {
  const [projects, setProjects] = useState<SetupGitLabProject[]>([])
  const [search, setSearch] = useState('')
  const [loading, setLoading] = useState(true)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [vaultPath, setVaultPath] = useState<string>(initialSelection?.vault?.path ?? '')
  const [selectedProjects, setSelectedProjects] = useState<Record<string, { developBranch: string; liveBranch: string }>>(() => {
    const map: Record<string, { developBranch: string; liveBranch: string }> = {}
    for (const p of initialSelection?.projects ?? []) {
      map[p.path] = { developBranch: p.developBranch ?? 'main', liveBranch: p.liveBranch }
    }
    return map
  })

  useEffect(() => {
    let cancelled = false
    const loadAllPages = async () => {
      setLoading(true)
      setError(null)
      try {
        const headers: Record<string, string> = {}
        if (mode === 'setup' && setupCode) {
          headers['X-Setup-Code'] = setupCode
        }
        const baseEndpoint = mode === 'admin' ? '/api/admin/sources/gitlab-projects' : apiPaths.setupGitLabProjects
        const collected: SetupGitLabProject[] = []
        let page = 1
        let hasMore = true
        while (hasMore && page <= 10) {
          const url = `${baseEndpoint}?page=${page}&search=${encodeURIComponent(search)}`
          const res = await api<SetupGitLabProjectPage>(url, { headers })
          collected.push(...res.items)
          hasMore = res.hasMore
          page += 1
        }
        if (!cancelled) {
          setProjects(collected)
        }
      } catch (err) {
        if (!cancelled) {
          setError(err instanceof ApiError ? (err.problem.detail ?? 'Projekte konnten nicht geladen werden.') : 'Projekte konnten nicht geladen werden.')
        }
      } finally {
        if (!cancelled) {
          setLoading(false)
        }
      }
    }
    void loadAllPages()
    return () => {
      cancelled = true
    }
  }, [mode, search, setupCode])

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
        },
      }
    })
  }

  const updateLiveBranch = (path: string, liveBranch: string) => {
    setSelectedProjects((prev) => ({
      ...prev,
      [path]: { ...(prev[path] ?? { developBranch: 'main', liveBranch: 'prod' }), liveBranch },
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
            return {
              path,
              displayName: found?.name ?? path,
              developBranch: cfg.developBranch,
              liveBranch: cfg.liveBranch,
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
        Wähle genau ein Projekt als Wissensbasis (Vault) und beliebig viele Code-Projekte.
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
      {loading ? (
        <p role="status">Projekte werden geladen …</p>
      ) : (
        <form onSubmit={handleSubmit} className="stack">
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
                    <label>
                      Live-Branch ({proj.pathWithNamespace})
                      <input
                        type="text"
                        aria-label={`Live-Branch ${proj.pathWithNamespace}`}
                        value={selectedProjects[proj.pathWithNamespace]?.liveBranch ?? 'prod'}
                        onChange={(e) => updateLiveBranch(proj.pathWithNamespace, e.target.value)}
                      />
                    </label>
                  )}
                </li>
              )
            })}
          </ul>
          {error && <p role="alert">{error}</p>}
          <button
            type="submit"
            className="button primary"
            disabled={submitting || !vaultPath}
          >
            {mode === 'admin' ? 'Quellen speichern' : 'Weiter'}
          </button>
        </form>
      )}
    </section>
  )
}
