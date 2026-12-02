import { useState } from 'react'
import type { DocDiff, DocFileChange } from '../../shared/api/client'
import { computeLineDiff } from '../../shared/diff'

function kindLabel(kind: DocFileChange['kind']): string {
  switch (kind) {
    case 'ADDED':
      return 'Neu'
    case 'CHANGED':
      return 'Geändert'
    case 'REMOVED':
      return 'Entfallen'
    case 'UNCHANGED':
      return 'Unverändert'
  }
}

function buildRows(file: DocFileChange): Array<{ left: string | null; leftKind?: 'deleted'; right: string | null; rightKind?: 'added' }> {
  if (file.kind === 'REMOVED') {
    return (file.before ?? '').split('\n').map((line) => ({ left: line, leftKind: 'deleted', right: null }))
  }
  const lines = computeLineDiff(file.before ?? '', file.after ?? '')
  return lines.map((entry) => {
    if (entry.type === 'deleted') {
      return { left: entry.line, leftKind: 'deleted', right: null }
    }
    if (entry.type === 'added') {
      return { left: null, right: entry.line, rightKind: 'added' }
    }
    return { left: entry.line, right: entry.line }
  })
}

export default function DocDiffView({ diff }: { diff: DocDiff }) {
  const [showUnchanged, setShowUnchanged] = useState(false)

  const changed = diff.files.filter((f) => f.kind === 'CHANGED').length
  const added = diff.files.filter((f) => f.kind === 'ADDED').length
  const removed = diff.files.filter((f) => f.kind === 'REMOVED').length
  const unchanged = diff.files.filter((f) => f.kind === 'UNCHANGED').length

  const visibleFiles = showUnchanged ? diff.files : diff.files.filter((f) => f.kind !== 'UNCHANGED')

  return (
    <div className="docgen-diff">
      <div className="docgen-diff-summary">
        <strong>
          Seit letztem Lauf: {diff.codeCommits.length} Code-Commits · {changed} geändert · {added} neu · {removed} entfallen
        </strong>
        {unchanged > 0 && (
          <label className="docgen-diff-toggle">
            <input
              type="checkbox"
              checked={showUnchanged}
              onChange={(e) => setShowUnchanged(e.target.checked)}
            />{' '}
            Unveränderte Dateien anzeigen ({unchanged})
          </label>
        )}
      </div>

      {diff.codeCommits.length > 0 && (
        <details className="docgen-commits">
          <summary>Code-Commits ({diff.codeCommits.length})</summary>
          <ul>
            {diff.codeCommits.map((subject, idx) => (
              <li key={`${idx}-${subject}`}>{subject}</li>
            ))}
          </ul>
        </details>
      )}

      {visibleFiles.length === 0 ? (
        <p className="page-lead">Keine Dateiänderungen gegenüber dem vorherigen Lauf.</p>
      ) : (
        <div className="docgen-diff-files">
          {visibleFiles.map((file) => {
            const rows = buildRows(file)
            return (
              <section key={file.path} className="docgen-diff-file">
                <header>
                  <code>{file.path}</code>
                  <span className={`docgen-badge kind-${file.kind.toLowerCase()}`}>{kindLabel(file.kind)}</span>
                </header>
                <table className="docgen-diff-table" aria-label={`Diff ${file.path}`}>
                  <thead>
                    <tr>
                      <th>Vorher</th>
                      <th>Nachher</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((row, idx) => (
                      <tr key={idx}>
                        <td className={row.leftKind === 'deleted' ? 'diff-del' : undefined}>
                          <code>{row.left ?? ''}</code>
                        </td>
                        <td className={row.rightKind === 'added' ? 'diff-add' : undefined}>
                          <code>{row.right ?? ''}</code>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </section>
            )
          })}
        </div>
      )}
    </div>
  )
}
