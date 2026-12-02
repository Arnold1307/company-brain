import { useEffect, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { ApiError, api, apiPaths } from '../../shared/api/client'
import type { DocDiff, DocRunDetail, DocRunSummary, DocTemplate, Session, UserSource } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'
import DocRunView from './DocRunView'

const TEMPLATE_LABELS: Array<{ value: DocTemplate; label: string }> = [
  { value: 'SPEC', label: 'Spezifikation' },
  { value: 'TECH_DOCS', label: 'Technische Doku' },
  { value: 'CHANGE_EXPLAINER', label: 'Änderungs-Erklärung' },
]

export default function DocGenPage({ pollIntervalMs = 2000 }: { pollIntervalMs?: number }) {
  const { runId: routeRunId } = useParams<{ runId?: string }>()
  const [searchParams] = useSearchParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()

  const initialSourceParam = Number(searchParams.get('source') ?? 0)
  const [selectedSourceId, setSelectedSourceId] = useState<number>(initialSourceParam > 0 ? initialSourceParam : 0)
  const [template, setTemplate] = useState<DocTemplate>('SPEC')
  const [targetFolder, setTargetFolder] = useState('')
  const [codeDisabled, setCodeDisabled] = useState(false)
  const [startError, setStartError] = useState<string | null>(null)

  const sessionQuery = useQuery({
    queryKey: ['session'],
    queryFn: () => api<Session>(apiPaths.session),
  })
  const sourcesQuery = useQuery({
    queryKey: ['sources'],
    queryFn: () => api<{ items: UserSource[] }>(apiPaths.sources),
  })
  const runsQuery = useQuery({
    queryKey: ['doc-runs'],
    queryFn: () => api<DocRunSummary[]>(apiPaths.docRuns),
  })

  const projects = (sourcesQuery.data?.items ?? []).filter((s) => s.kind === 'PROJECT')
  const effectiveSourceId =
    selectedSourceId > 0
      ? selectedSourceId
      : initialSourceParam > 0
        ? initialSourceParam
        : (projects[0]?.id ?? 0)

  const parsedRouteId = routeRunId ? Number(routeRunId) : null
  const activeRunId =
    parsedRouteId && Number.isFinite(parsedRouteId) ? parsedRouteId : (runsQuery.data?.[0]?.id ?? null)

  const activeRunQuery = useQuery({
    queryKey: ['doc-run', activeRunId],
    queryFn: () => api<DocRunDetail>(`${apiPaths.docRuns}/${activeRunId}`),
    enabled: activeRunId !== null,
    refetchInterval: (query) => {
      const status = query.state.data?.status
      return status === 'QUEUED' || status === 'RUNNING' ? pollIntervalMs : false
    },
  })

  const lastSyncedTerminalRef = useRef<string | null>(null)
  useEffect(() => {
    const run = activeRunQuery.data
    if (!run || (run.status !== 'DONE' && run.status !== 'FAILED')) return
    const key = `${run.id}:${run.status}`
    if (lastSyncedTerminalRef.current === key) return
    lastSyncedTerminalRef.current = key
    void queryClient.invalidateQueries({ queryKey: ['doc-runs'] })
  }, [activeRunQuery.data, queryClient])

  const diffQuery = useQuery({
    queryKey: ['doc-run-diff', activeRunId],
    queryFn: () => api<DocDiff>(`${apiPaths.docRuns}/${activeRunId}/diff`),
    enabled: activeRunId !== null && activeRunQuery.data?.status === 'DONE',
  })

  const startMutation = useMutation({
    mutationFn: (mode: 'start' | 'refresh') => {
      const path = mode === 'refresh' ? `${apiPaths.docRuns}/refresh` : apiPaths.docRuns
      return api<{ id: number }>(path, {
        method: 'POST',
        body: JSON.stringify({
          source: effectiveSourceId,
          template,
          targetFolder: targetFolder.trim() || undefined,
        }),
      })
    },
    onMutate: () => {
      setCodeDisabled(false)
      setStartError(null)
    },
    onSuccess: (res) => {
      void queryClient.invalidateQueries({ queryKey: ['doc-runs'] })
      navigate(`/doku/${res.id}`)
    },
    onError: (err) => {
      if (err instanceof ApiError && err.problem.code === 'DOCGEN_CODE_DISABLED') {
        setCodeDisabled(true)
        setStartError(err.problem.detail ?? 'Für dieses Projekt sind keine Code-Pfade konfiguriert.')
      } else if (err instanceof ApiError) {
        setStartError(err.problem.detail ?? 'Dokumentationslauf konnte nicht gestartet werden.')
      } else {
        setStartError('Dokumentationslauf konnte nicht gestartet werden.')
      }
    },
  })

  const isAdmin = sessionQuery.data?.role === 'ADMIN'
  const runs = runsQuery.data ?? []

  return (
    <section className="page docgen-page">
      <p className="eyebrow">WISSENSWERKZEUG</p>
      <h1>{texts.docgenTitle}</h1>
      <p className="page-lead">
        Erzeuge Fachspezifikationen, technische Dokumentationen oder Änderungserklärungen direkt aus Code-Repositories.
      </p>

      <form
        className="docgen-form"
        onSubmit={(e) => {
          e.preventDefault()
          if (effectiveSourceId > 0) startMutation.mutate('start')
        }}
      >
        <label className="field">
          Projekt
          <select
            value={effectiveSourceId || ''}
            onChange={(e) => setSelectedSourceId(Number(e.target.value))}
            disabled={projects.length === 0 || startMutation.isPending}
          >
            {projects.length === 0 && <option value="">Keine Code-Projekte verfügbar</option>}
            {projects.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </label>

        <label className="field">
          Vorlage
          <select
            value={template}
            onChange={(e) => setTemplate(e.target.value as DocTemplate)}
            disabled={startMutation.isPending}
          >
            {TEMPLATE_LABELS.map((item) => (
              <option key={item.value} value={item.value}>
                {item.label}
              </option>
            ))}
          </select>
        </label>

        <label className="field">
          Zielordner (optional)
          <input
            type="text"
            placeholder="generiert/<projekt>"
            value={targetFolder}
            onChange={(e) => setTargetFolder(e.target.value)}
            disabled={startMutation.isPending}
          />
        </label>

        <div className="docgen-actions">
          <button
            type="submit"
            className="button primary"
            disabled={effectiveSourceId <= 0 || startMutation.isPending}
          >
            Doku erzeugen
          </button>
          <button
            type="button"
            className="button"
            disabled={effectiveSourceId <= 0 || startMutation.isPending}
            onClick={() => startMutation.mutate('refresh')}
          >
            Aktualisieren &amp; neu erzeugen
          </button>
        </div>
      </form>

      {(startError || codeDisabled) && (
        <div role="alert" className="status-note">
          <p>{startError}</p>
          {codeDisabled && isAdmin && (
            <p>
              <Link to="/quellen">Quellen öffnen</Link>
            </p>
          )}
        </div>
      )}

      <div className="docgen-workspace">
        <aside className="docgen-history" aria-label="Bisherige Läufe">
          <h2>Läufe</h2>
          {runs.length === 0 ? (
            <p className="page-lead">Noch keine Doku-Läufe vorhanden.</p>
          ) : (
            <ul>
              {runs.map((run) => (
                <li key={run.id}>
                  <Link to={`/doku/${run.id}`} className={activeRunId === run.id ? 'active' : undefined}>
                    <strong>
                      #{run.id} · {run.projectPath}
                    </strong>
                    <span>
                      {run.template} · {run.status}
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </aside>

        <div className="docgen-detail">
          {activeRunQuery.isPending && activeRunId !== null && <p role="status">Lauf wird geladen …</p>}
          {activeRunQuery.isError && <p role="alert">Lauf konnte nicht geladen werden.</p>}
          {activeRunQuery.data && (
            <DocRunView
              run={activeRunQuery.data}
              diff={diffQuery.data ?? null}
              onPublished={() => {
                void queryClient.invalidateQueries({ queryKey: ['doc-run', activeRunQuery.data.id] })
              }}
            />
          )}
        </div>
      </div>
    </section>
  )
}
