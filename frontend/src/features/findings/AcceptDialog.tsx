import { useState } from 'react'

type Props = { onCancel: () => void; onAccept: (reason: string) => void; busy?: boolean }

export default function AcceptDialog({ onCancel, onAccept, busy = false }: Props) {
  const [reason, setReason] = useState('')
  const [error, setError] = useState(false)
  return <div className="dialog-backdrop" role="presentation">
    <section className="accept-dialog" role="dialog" aria-modal="true" aria-labelledby="accept-title">
      <h2 id="accept-title">Befund begründet akzeptieren</h2>
      <p>Die Begründung wird in der Änderungshistorie gespeichert.</p>
      <label htmlFor="accept-reason">Begründung</label>
      <textarea id="accept-reason" value={reason} onChange={(event) => setReason(event.target.value)} rows={4} autoFocus />
      {error && <p role="alert">Bitte gib eine Begründung an.</p>}
      <div className="dialog-actions">
        <button type="button" onClick={onCancel} disabled={busy}>Abbrechen</button>
        <button type="button" className="primary-button" disabled={busy} onClick={() => {
          if (!reason.trim()) { setError(true); return }
          onAccept(reason.trim())
        }}>Akzeptieren</button>
      </div>
    </section>
  </div>
}
