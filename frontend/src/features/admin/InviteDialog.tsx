import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { OneTimeLinkResponse } from '../../shared/api/client'
import OneTimeLink from './OneTimeLink'

type Props = { onClose: () => void; onCreated: () => void }

export default function InviteDialog({ onClose, onCreated }: Props) {
  const [email, setEmail] = useState('')
  const [name, setName] = useState('')
  const [role, setRole] = useState<'USER' | 'ADMIN'>('USER')
  const [issued, setIssued] = useState<OneTimeLinkResponse | null>(null)
  const [error, setError] = useState('')
  async function invite(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    try {
      const result = await api<OneTimeLinkResponse>(apiPaths.adminUsers, { method: 'POST', body: JSON.stringify({ email, name, role }) })
      setIssued(result)
      onCreated()
    } catch {
      setError('Die Einladung konnte nicht erstellt werden.')
    }
  }
  if (issued) return <div role="dialog" aria-modal="true" aria-label="Einladung erstellt"><OneTimeLink link={issued.link} onClose={onClose} /></div>
  return <div role="dialog" aria-modal="true" aria-labelledby="invite-title" className="modal-backdrop">
    <form className="modal-card" onSubmit={(event) => void invite(event)}>
      <h2 id="invite-title">Benutzer einladen</h2>
      <label htmlFor="invite-email">E-Mail</label><input id="invite-email" type="email" required value={email} onChange={(event) => setEmail(event.target.value)} />
      <label htmlFor="invite-name">Name</label><input id="invite-name" required value={name} onChange={(event) => setName(event.target.value)} />
      <label htmlFor="invite-role">Rolle</label><select id="invite-role" value={role} onChange={(event) => setRole(event.target.value as 'USER' | 'ADMIN')}><option value="USER">Benutzer</option><option value="ADMIN">Administrator</option></select>
      {error && <p role="alert">{error}</p>}
      <div className="modal-actions"><button className="button primary" type="submit">Einladung erstellen</button><button className="button" type="button" onClick={onClose}>Abbrechen</button></div>
    </form>
  </div>
}
