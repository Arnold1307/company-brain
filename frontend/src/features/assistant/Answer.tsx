import ReactMarkdown from 'react-markdown'
import rehypeSanitize from 'rehype-sanitize'
import { Link } from 'react-router-dom'
import type { ChatCitation } from './types'

type Props = { text: string; citations: ChatCitation[] }

export default function Answer({ text, citations }: Props) {
  return <div className="assistant-answer">
    <ReactMarkdown rehypePlugins={[rehypeSanitize]}>{text}</ReactMarkdown>
    {citations.length > 0 && <ol className="assistant-citations">{citations.map((citation, index) => {
      const source = typeof citation.source === 'number' ? citation.source : citation.source?.value
      const label = `${citation.path}${citation.anchor ? `#${citation.anchor}` : ''} · ${citation.commit?.slice(0, 8) ?? 'Stand unbekannt'}`
      return <li key={`${citation.id ?? index}-${citation.commit ?? ''}`}>
      {source === undefined ? <span>{label}</span> : <Link to={`/projects/${source}?tab=document&path=${encodeURIComponent(citation.path)}&ref=${encodeURIComponent(citation.ref ?? '')}`}>{label}</Link>}
      {citation.notLive && <small>noch nicht live</small>}
    </li>})}</ol>}
  </div>
}
