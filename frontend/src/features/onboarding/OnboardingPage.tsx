import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { api, apiPaths } from '../../shared/api/client'
import type { GitLabConnection, OnboardingSettings } from '../../shared/api/client'
import GitLabStep from './GitLabStep'

type Sources = { items: Array<{ id: number; name: string; kind: string; canPropose: boolean }> }
const safeNext = (value: string | null) => value?.startsWith('/') && !value.startsWith('//') ? value : '/vault'

export default function OnboardingPage({ gitlabOnly = false }: { gitlabOnly?: boolean }) {
  const location = useLocation(); const navigate = useNavigate(); const client = useQueryClient()
  const [stepOverride, setStepOverride] = useState<number | null>(gitlabOnly ? 2 : null)
  const [workStyleOverride, setWorkStyleOverride] = useState<OnboardingSettings['workStyle'] | null>(null)
  const [usesObsidianOverride, setUsesObsidianOverride] = useState<boolean | null>(null)
  const heading = useRef<HTMLHeadingElement>(null)
  const settings = useQuery({ queryKey: ['onboarding'], queryFn: () => api<OnboardingSettings>(apiPaths.onboarding) })
  const connection = useQuery({ queryKey: ['gitlab-connection'], queryFn: () => api<GitLabConnection>(apiPaths.gitlabConnection) })
  const sources = useQuery({ queryKey: ['sources'], queryFn: () => api<Sources>(apiPaths.sources), enabled: connection.data?.state === 'CONNECTED', retry: false })
  const save = useMutation({ mutationFn: (patch: Partial<OnboardingSettings>) => api<OnboardingSettings>(apiPaths.onboarding, { method: 'PATCH', body: JSON.stringify(patch) }), onSuccess: (value) => { client.setQueryData(['onboarding'], value); setStepOverride(value.step) } })
  const currentStep = gitlabOnly ? 2 : stepOverride ?? settings.data?.step ?? 1
  const workStyle = workStyleOverride ?? settings.data?.workStyle ?? 'BUSINESS'
  const usesObsidian = usesObsidianOverride ?? settings.data?.usesObsidian ?? false
  useEffect(() => { heading.current?.focus() }, [currentStep])
  if (settings.isPending || connection.isPending) return <div role="status">Einrichtung wird geladen …</div>
  if (settings.isError || connection.isError) return <p role="alert">Die Einrichtung konnte nicht geladen werden. Bitte lade die Seite neu.</p>
  const advance = (next: number, patch: Partial<OnboardingSettings> = {}) => save.mutate({ ...patch, step: next })
  const connected = connection.data.state === 'CONNECTED'
  const nextPage = safeNext(new URLSearchParams(location.search).get('next'))
  return <main className="onboarding-page page">
    <div className="onboarding-progress" aria-label={`Schritt ${currentStep} von 5`}><span style={{ width: `${currentStep * 20}%` }} /></div>
    {currentStep === 1 && <section><p className="eyebrow">SCHRITT 1 VON 5</p><h1 ref={heading} tabIndex={-1}>Willkommen bei Open Brain</h1><p className="page-lead">Ein gemeinsamer Ort für das Wissen deiner Projekte. Dein Zugriff bleibt an deine GitLab-Berechtigungen gebunden.</p><p>Beispiel: Eine freigegebene Projektdokumentation kann später Fragen beantworten, ohne dass du durch Repositories suchen musst. Das ist ein Beispiel, keine echte Projektdaten.</p><button className="button primary" onClick={() => advance(2)}>Weiter</button></section>}
    {currentStep === 2 && <div><h1 ref={heading} tabIndex={-1} className="visually-hidden">GitLab verbinden</h1><GitLabStep baseUrl={connection.data.baseUrl} onConnected={(value) => { client.setQueryData(['gitlab-connection'], value); void client.invalidateQueries({ queryKey: ['sources'] }); if (gitlabOnly) navigate(nextPage, { replace: true }); else advance(3) }} />{connected && !gitlabOnly && <button className="button primary" onClick={() => advance(3)}>Weiter</button>}</div>}
    {currentStep === 3 && <section><p className="eyebrow">SCHRITT 3 VON 5</p><h1 ref={heading} tabIndex={-1}>Deine Quellen</h1><p className="page-lead">Nur Projekte, die dein GitLab-Zugang lesen darf, erscheinen hier.</p>{sources.isLoading ? <p role="status">Quellen werden geladen …</p> : sources.isError ? <p role="alert">Quellen konnten nicht geladen werden. Bitte versuche es erneut.</p> : <ul>{sources.data?.items.map((item) => <li key={item.id}>{item.name}{item.canPropose ? ' · Änderungen vorschlagen möglich' : ' · Lesen'}</li>)}</ul>}<button className="button primary" disabled={sources.isLoading || sources.isError} onClick={() => advance(4)}>Weiter</button></section>}
    {currentStep === 4 && <section><p className="eyebrow">SCHRITT 4 VON 5</p><h1 ref={heading} tabIndex={-1}>Wie arbeitest du?</h1><label className="field">Arbeitsweise<select value={workStyle} onChange={(event) => setWorkStyleOverride(event.target.value as OnboardingSettings['workStyle'])}><option value="BUSINESS">Business</option><option value="DEVELOPMENT">Entwicklung</option><option value="LEAD">Führung</option></select></label><label><input type="checkbox" checked={usesObsidian} onChange={(event) => setUsesObsidianOverride(event.target.checked)} /> Ich nutze Obsidian</label>{usesObsidian && <p>Du kannst später deinen Vault mit Open Brain verbinden. Deine lokalen Notizen bleiben bei dir.</p>}<button className="button primary" onClick={() => advance(5, { workStyle, usesObsidian })}>Weiter</button></section>}
    {currentStep === 5 && <section><p className="eyebrow">SCHRITT 5 VON 5</p><h1 ref={heading} tabIndex={-1}>Alles bereit</h1><p className="page-lead">Dein Konto und der GitLab-Zugang sind eingerichtet.</p><button className="button primary" disabled={!connected || save.isPending} onClick={() => save.mutate({ step: 5, completed: true, workStyle, usesObsidian }, { onSuccess: () => navigate(gitlabOnly ? nextPage : '/vault', { replace: true }) })}>Open Brain öffnen</button></section>}
    {save.isError && <p role="alert">Deine Auswahl konnte nicht gespeichert werden. Bitte versuche es erneut.</p>}
    {!gitlabOnly && currentStep > 1 && <button className="button" onClick={() => advance(Math.max(1, currentStep - 1))}>Zurück</button>}
  </main>
}
