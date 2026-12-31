import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { GitLabConnection, OnboardingSettings } from '../../shared/api/client'
import PersonalMcpTokens from './PersonalMcpTokens'

export default function ProfilePage() {
  const client = useQueryClient(); const [confirm, setConfirm] = useState(false)
  const connection = useQuery({ queryKey: ['gitlab-connection'], queryFn: () => api<GitLabConnection>(apiPaths.gitlabConnection) })
  const settings = useQuery({ queryKey: ['onboarding'], queryFn: () => api<OnboardingSettings>(apiPaths.onboarding) })
  const disconnect = useMutation({ mutationFn: () => api<undefined>(apiPaths.gitlabConnection, { method: 'DELETE' }), onSuccess: async () => { await client.invalidateQueries({ queryKey: ['gitlab-connection'] }); setConfirm(false) } })
  const notification = useMutation({ mutationFn: (notifyByEmail: boolean) => api<OnboardingSettings>(apiPaths.onboarding, { method: 'PATCH', body: JSON.stringify({ notifyByEmail }) }), onSuccess: (value) => client.setQueryData(['onboarding'], value) })
  if (connection.isPending || settings.isPending) return <p role="status">Profil wird geladen …</p>
  if (connection.isError || settings.isError) return <p role="alert">Profil konnte nicht geladen werden.</p>
  return <section className="page"><p className="eyebrow">KONTO</p><h1>Profil</h1><h2>GitLab-Zugang</h2><p>{connection.data.username ?? 'Nicht verbunden'}</p>{connection.data.state === 'CONNECTED' && <button className="button" onClick={() => setConfirm(true)}>Zugang entfernen</button>}
    <h2>Benachrichtigungen</h2><label><input type="checkbox" checked={settings.data.notifyByEmail} disabled={notification.isPending} onChange={(event) => notification.mutate(event.target.checked)} /> E-Mail-Benachrichtigungen erlauben</label>
    <PersonalMcpTokens />
    {confirm && <div role="dialog" aria-modal="true" aria-labelledby="disconnect-title"><h2 id="disconnect-title">Zugang wirklich entfernen?</h2><p>Open Brain kann danach keine GitLab-Projekte für dich lesen. Du kannst den Zugang später neu verbinden.</p><button className="button primary" onClick={() => disconnect.mutate()}>Entfernen bestätigen</button><button className="button" onClick={() => setConfirm(false)}>Abbrechen</button></div>}
    {disconnect.isError && <p role="alert">Der Zugang konnte nicht entfernt werden.</p>}
  </section>
}
