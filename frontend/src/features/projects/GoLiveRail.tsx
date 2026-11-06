import { Link } from 'react-router-dom'
import type { StreamProject } from '../start/streamLayout'

export default function GoLiveRail({ projects }: { projects: StreamProject[] }) {
  const next = projects.find((project) => project.liveMergeRequestOpen)
  return <aside className="go-live-rail" aria-label="Nächster Go-live">
    <p className="eyebrow">ALS NÄCHSTES</p>
    {next ? <><h2>Go-live steht bevor</h2><p>{next.name}</p><Link to={`/projects/${next.id}?tab=go-live`}>Go-live ansehen</Link></> : <><h2>Kein Go-live vorgemerkt</h2><p>Aktuell steht kein Go-live bevor.</p></>}
  </aside>
}
