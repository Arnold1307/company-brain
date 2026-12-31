import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { AdminUser, AdminUsersPage as PageData, OneTimeLinkResponse, Session } from '../../shared/api/client'
import InviteDialog from './InviteDialog'
import OneTimeLink from './OneTimeLink'

export default function UsersPage() {
  const client = useQueryClient()
  const [inviteOpen, setInviteOpen] = useState(false)
  const [pending, setPending] = useState<AdminUser | null>(null)
  const [oneTimeLink, setOneTimeLink] = useState<string | null>(null)
  const session = useQuery({ queryKey: ['session'], queryFn: () => api<Session>(apiPaths.session) })
  const users = useQuery({ queryKey: ['admin-users'], queryFn: () => api<PageData>(apiPaths.adminUsers), enabled: session.data?.role === 'ADMIN' })
  const update = useMutation({ mutationFn: ({ id, status }: { id: number; status: AdminUser['status'] }) => api<AdminUser>(`${apiPaths.adminUsers}/${id}`, { method: 'PATCH', body: JSON.stringify({ status }) }), onSuccess: async () => { await client.invalidateQueries({ queryKey: ['admin-users'] }); setPending(null) } })
  const reset = useMutation({ mutationFn: (id: number) => api<OneTimeLinkResponse>(`${apiPaths.adminUsers}/${id}/reset-link`, { method: 'POST' }), onSuccess: (value) => setOneTimeLink(value.link) })

  if (session.isPending || (session.data?.role === 'ADMIN' && users.isPending)) return <p role="status">Benutzer werden geladen …</p>
  if (session.isError) return <p role="alert">Anmeldung konnte nicht geprüft werden.</p>
  if (session.data?.role !== 'ADMIN') return <section className="page"><h1>Benutzerverwaltung</h1><p role="alert">Dieser Bereich ist nur für Administratoren verfügbar.</p></section>
  if (users.isError) return <section className="page"><h1>Benutzerverwaltung</h1><p role="alert">Benutzer konnten nicht geladen werden.</p><button className="button" onClick={() => void users.refetch()}>Erneut versuchen</button></section>
  if (!users.data) return <p role="status">Benutzer werden geladen …</p>

  return <section className="page admin-users">
    <p className="eyebrow">ADMINISTRATION</p><div className="page-heading"><div><h1>Benutzerverwaltung</h1><p className="page-lead">Konten, Einladungen und Zugänge verwalten.</p></div><button className="button primary" onClick={() => setInviteOpen(true)}>Einladen</button></div>
    {users.data.items.length === 0 ? <div className="empty-state"><p>Noch keine Benutzer. Lade die erste Person ein.</p><button className="button primary" onClick={() => setInviteOpen(true)}>Einladen</button></div> : <div className="table-wrap"><table><thead><tr><th>Name</th><th>E-Mail</th><th>GitLab-Benutzername</th><th>Letzte Anmeldung</th><th>Rolle</th><th>Status</th><th>Aktionen</th></tr></thead><tbody>{users.data.items.map((user) => <tr key={user.id}><td>{user.name}</td><td>{user.email}</td><td>{user.gitlabUsername ?? '—'}</td><td>{user.lastLoginAt ? new Date(user.lastLoginAt).toLocaleString('de-DE') : '—'}</td><td>{user.role === 'ADMIN' ? 'Administrator' : 'Benutzer'}</td><td>{user.status === 'ACTIVE' ? 'Aktiv' : user.status === 'INVITED' ? 'Eingeladen' : 'Gesperrt'}</td><td><button className="button" onClick={() => reset.mutate(user.id)}>Einmal-Link erstellen</button>{user.status === 'DEACTIVATED' ? <button className="button" onClick={() => update.mutate({ id: user.id, status: 'ACTIVE' })}>Entsperren</button> : <button className="button" onClick={() => setPending(user)}>Sperren</button>}</td></tr>)}</tbody></table></div>}
    {reset.isError && <p role="alert">Einmal-Link konnte nicht erstellt werden.</p>}
    {pending && <div role="dialog" aria-modal="true" aria-labelledby="deactivate-title" className="modal-backdrop"><div className="modal-card"><h2 id="deactivate-title">Benutzer sperren?</h2><p>Sessions und gespeicherter Zugang werden entfernt. {pending.name} kann Open Brain danach nicht mehr verwenden.</p><button className="button primary" onClick={() => update.mutate({ id: pending.id, status: 'DEACTIVATED' })}>Sperren bestätigen</button><button className="button" onClick={() => setPending(null)}>Abbrechen</button></div></div>}
    {update.isError && <p role="alert">{(update.error instanceof Error && 'problem' in update.error && (update.error as { problem?: { code?: string } }).problem?.code === 'LAST_ADMIN') ? 'Der letzte Administrator kann nicht gesperrt werden.' : 'Status konnte nicht geändert werden.'}</p>}
    {oneTimeLink && <div role="dialog" aria-modal="true" aria-label="Einmal-Link"><OneTimeLink link={oneTimeLink} onClose={() => setOneTimeLink(null)} /></div>}
    {inviteOpen && <InviteDialog onClose={() => setInviteOpen(false)} onCreated={() => { void client.invalidateQueries({ queryKey: ['admin-users'] }) }} />}
  </section>
}
