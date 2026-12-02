import { useState } from 'react'
import { ApiError, api, apiPaths } from '../../shared/api/client'
import type { DocDiff, DocPublishResponse, DocRunDetail, DocRunStatus } from '../../shared/api/client'
import DocDiffView from './DocDiffView'

function statusLabel(status: DocRunStatus): string {
  switch (status) {
    case 'QUEUED':
      return 'Warteschlange'
    case 'RUNNING':
      return 'Läuft'
    case 'DONE':
      return 'Fertig'
    case 'FAILED':
      return 'Fehlgeschlagen'
  }
}

export default function DocRunView({
  run,
  diff,
  onPublished,
}: {
  run: DocRunDetail
  diff: DocDiff | null
  onPublished?: (res: DocPublishResponse) => void
}) {
  const [tab, setTab] = useState<'files' | 'diff'>('files')
  const [selectedPath, setSelectedPath] = useState<string | null>(null)
  const [publishing, setPublishing] = useState(false)
  const [publishResult, setPublishResult] = useState<DocPublishResponse | null>(null)
  const [publishError, setPublishError] = useState<string | null>(null)
  const [conflicts, setConflicts] = useState<string[]>([])

  const activeFile = run.files.find((f) => f.path === selectedPath) ?? run.files[0] ?? null

  const handlePublish = async () => {
    setPublishing(true)
    setPublishError(null)
    setConflicts([])
    setPublishResult(null)
    try {
      const res = await api<DocPublishResponse>(`${apiPaths.docRuns}/${run.id}/publish`, {
        method: 'POST',
        body: JSON.stringify({ target: 'VAULT' }),
      })
      setPublishResult(res)
      onPublished?.(res)
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 409 || err.problem.code === 'DOCGEN_CONFLICT') {
          setConflicts(err.problem.conflicts ?? [])
          setPublishError(
            err.problem.detail ??
              'Im Vault liegen manuell gepflegte Notizen auf diesen Pfaden. Bitte Konflikte zuerst im Vault prüfen.',
          )
        } else {
          setPublishError(err.problem.detail ?? 'Veröffentlichung ins Vault ist fehlgeschlagen.')
        }
      } else {
        setPublishError('Veröffentlichung ins Vault ist fehlgeschlagen.')
      }
    } finally {
      setPublishing(false)
    }
  }

  return (
    <article className="docgen-run-view" aria-label={`Doku-Lauf ${run.id}`}>
      <header className="docgen-run-header">
        <div>
          <p className="eyebrow">
            LAUF #{run.id} · {run.projectPath}
          </p>
          <h2>Zielordner: {run.targetFolder}</h2>
          <p className="finding-meta">
            <span>Vorlage: {run.template}</span>
            <span>Commit: {run.commit ? run.commit.slice(0, 7) : '—'}</span>
            {run.maskedSecrets > 0 && <span>{run.maskedSecrets} erkannte Secrets vor dem Senden maskiert</span>}
          </p>
        </div>
        <span className={`docgen-status status-${run.status.toLowerCase()}`}>{statusLabel(run.status)}</span>
      </header>

      {(run.status === 'QUEUED' || run.status === 'RUNNING') && (
        <p role="status" className="status-note">
          Dokumentation wird aus dem Code-Stand erzeugt …
        </p>
      )}

      {run.status === 'FAILED' && (
        <p role="alert" className="status-error">
          {run.error ?? 'Die Dokumentationserzeugung ist fehlgeschlagen.'}
        </p>
      )}

      {run.status === 'DONE' && (
        <>
          <div className="docgen-actions">
            <a className="button" href={`${apiPaths.docRuns}/${run.id}/export.zip`}>
              Als ZIP
            </a>
            <button type="button" className="button primary" disabled={publishing} onClick={handlePublish}>
              {publishing ? 'Wird vorgeschlagen …' : 'Ins Vault vorschlagen'}
            </button>
          </div>

          {publishResult && (
            <div role="status" className="status-note">
              Vorschlag im Vault erstellt: Branch <code>{publishResult.branch}</code>
              {publishResult.url && (
                <>
                  {' '}
                  ·{' '}
                  <a href={publishResult.url} target="_blank" rel="noreferrer">
                    Merge Request öffnen
                  </a>
                </>
              )}
            </div>
          )}

          {(publishError || conflicts.length > 0) && (
            <div role="alert" className="docgen-conflict-box">
              <p>{publishError ?? 'Konflikt im Vault erkannt.'}</p>
              {conflicts.length > 0 && (
                <ul>
                  {conflicts.map((path) => (
                    <li key={path}>
                      <code>{path}</code>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <nav className="project-tabs" aria-label="Lauf-Ansicht">
            <button type="button" aria-pressed={tab === 'files'} onClick={() => setTab('files')}>
              Dateien ({run.files.length})
            </button>
            <button type="button" aria-pressed={tab === 'diff'} onClick={() => setTab('diff')}>
              Änderungen
            </button>
          </nav>

          {tab === 'files' && (
            <div className="docgen-files-layout">
              <ul className="docgen-file-list">
                {run.files.map((file) => (
                  <li key={file.path}>
                    <button
                      type="button"
                      className={activeFile?.path === file.path ? 'active' : undefined}
                      onClick={() => setSelectedPath(file.path)}
                    >
                      <span>{file.path}</span>
                      <small>{file.sourcePaths.length} Quellen</small>
                    </button>
                  </li>
                ))}
              </ul>
              {activeFile && (
                <div className="docgen-file-preview">
                  <header>
                    <strong>{activeFile.path}</strong>
                    {activeFile.sourcePaths.length > 0 && (
                      <small>Code-Quellen: {activeFile.sourcePaths.join(', ')}</small>
                    )}
                  </header>
                  <pre>{activeFile.content}</pre>
                </div>
              )}
            </div>
          )}

          {tab === 'diff' && (diff ? <DocDiffView diff={diff} /> : <p role="status">Diff wird geladen …</p>)}
        </>
      )}
    </article>
  )
}
