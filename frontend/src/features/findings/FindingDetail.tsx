import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../../shared/api/client'
import type { Session } from '../../shared/api/client'
import AcceptDialog from './AcceptDialog'
import Clash from './Clash'
import { idValue, searchedAreas, type Finding, type FindingPage } from './types'

const statusLabels: Record<Finding['status'], string> = { OFFEN: 'Offen', IN_BEARBEITUNG: 'In Bearbeitung', BEHOBEN: 'Behoben', AKZEPTIERT: 'Akzeptiert' }

export default function FindingDetail() {
  const { id } = useParams()
  const queryClient = useQueryClient()
  const [acceptOpen, setAcceptOpen] = useState(false)
  const query = useQuery({ queryKey: ['findings', 'detail', id], queryFn: () => api<FindingPage>('/api/findings?size=100') })
  const session = useQuery({ queryKey: ['session'], queryFn: () => api<Session>('/api/session') })
  const finding = query.data?.items.find((item) => String(idValue(item.id)) === id)
  const mutation = useMutation({
    mutationFn: (reason: string) => api<undefined>(`/api/findings/${id}`, { method: 'PATCH', body: JSON.stringify({ status: 'AKZEPTIERT', reason }) }),
    onSuccess: async () => { setAcceptOpen(false); await queryClient.invalidateQueries({ queryKey: ['findings'] }) },
  })

  if (query.isPending) return <section className="page"><p role="status">Befund wird geladen …</p></section>
  if (query.isError || !finding) return <section className="page"><h1>Befund nicht verfügbar</h1><p role="alert">Dieser Befund ist nicht vorhanden oder nicht lesbar.</p><Link to="/findings">Zur Befundliste</Link></section>

  const areas = searchedAreas(finding.evidence)
  const canAct = finding.status === 'OFFEN' || finding.status === 'IN_BEARBEITUNG'
  return <section className="page finding-detail">
    <Link to="/findings" className="back-link">← Alle Befunde</Link>
    <p className="eyebrow">{finding.origin === 'BESTAND' ? 'BESTAND' : 'NEUER BEFUND'} · {finding.stage === 'LIVE' ? 'LIVE' : 'NOCH NICHT LIVE'}</p>
    {finding.stage === 'LIVE' && canAct && <p className="went-live-notice" role="status">Live gegangen mit offenem Befund</p>}
    <h1>{finding.title}</h1>
    <p className="page-lead">{finding.text}</p>
    <Clash evidence={finding.evidence} />
    {session.data?.gitlab?.canPropose && <Link className="button" to={`/proposals/new?kind=FINDING&id=${encodeURIComponent(id ?? '')}`}>Notizentwurf aus Befund erstellen</Link>}
    {areas.length > 0 && <section className="searched-areas"><h2>Durchsuchte Bereiche</h2>{areas.map((area, index) => <article key={`${area.source}-${index}`}><p>Im Vault nicht gefunden</p><ul>{area.paths.map((path) => <li key={path}><code>{path}</code></li>)}</ul></article>)}</section>}
    <section className="finding-meta"><span>Status: {statusLabels[finding.status]}</span><span>Erstellt: {new Date(finding.createdAt).toLocaleDateString('de-DE')}</span></section>
    {finding.history.length > 0 && <section><h2>Verlauf</h2><ol>{finding.history.map((event, index) => <li key={index}>{event.from} → {event.to}{event.reason ? ` · ${event.reason}` : ''}</li>)}</ol></section>}
    {canAct && <div className="finding-actions"><button type="button" onClick={() => mutation.mutate('Zur Bearbeitung vorgemerkt')}>In Bearbeitung</button><button type="button" onClick={() => setAcceptOpen(true)}>Akzeptieren</button></div>}
    {mutation.isError && <p role="alert">Der Status konnte nicht geändert werden.</p>}
    {acceptOpen && <AcceptDialog onCancel={() => setAcceptOpen(false)} busy={mutation.isPending} onAccept={(reason) => mutation.mutate(reason)} />}
  </section>
}
