import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'
import OwnerList from './OwnerList'
import { idValue, type FindingPage } from './types'

export default function FindingsPage() {
  const [origin, setOrigin] = useState<'NEU' | 'BESTAND'>('NEU')
  const [mine, setMine] = useState(false)
  const [file, setFile] = useState('')
  const path = file.trim()
  const query = useQuery({ queryKey: ['findings', origin, mine, path], queryFn: () => api<FindingPage>(`/api/findings?origin=${origin}${mine ? '&owner=me' : ''}${path ? `&path=${encodeURIComponent(path)}` : ''}&size=100`) })
  return <section className="page findings-page">
    <p className="eyebrow">PRÜFUNG</p><h1>Befunde</h1>
    <div className="finding-filters" role="group" aria-label="Befundherkunft">
      <button type="button" aria-pressed={origin === 'NEU'} onClick={() => setOrigin('NEU')}>Neue Befunde</button>
      <button type="button" aria-pressed={origin === 'BESTAND'} onClick={() => setOrigin('BESTAND')}>Bestand</button>
      <button type="button" aria-pressed={mine} onClick={() => setMine((value) => !value)}>Meine Befunde</button>
    </div>
    <label className="finding-file-filter">{texts.findingsFileLabel}<input type="text" value={file} placeholder="z. B. fachlich/retoure.md" onChange={(event) => setFile(event.target.value)} /></label>
    {query.isPending && <p role="status">Befunde werden geladen …</p>}
    {query.isError && <p role="alert">Befunde sind gerade nicht verfügbar.</p>}
    {query.data && (query.data.items.length === 0 ? (path ? <div className="empty-next-step"><p>{texts.findingsFileEmpty}</p></div> : <div className="empty-next-step"><h2>Keine {origin === 'NEU' ? 'neuen' : 'bestehenden'} Befunde</h2><p>Neue geprüfte Befunde erscheinen hier.</p><Link to="/changes">Änderungen ansehen</Link></div>) : <ul className="finding-list">{query.data.items.map((finding) => <li key={idValue(finding.id)} className={`finding-card ${finding.type.toLowerCase()}`}>
      <Link to={`/findings/${idValue(finding.id)}`}><span className="finding-card-title">{finding.title}</span><span>{finding.text}</span><small>{finding.stage === 'LIVE' ? 'Live' : 'Noch nicht live'} · {finding.status === 'OFFEN' ? 'Offen' : finding.status}</small>{finding.owners.length > 0 && <small><OwnerList owners={finding.owners} /></small>}</Link>
    </li>)}</ul>)}
  </section>
}
