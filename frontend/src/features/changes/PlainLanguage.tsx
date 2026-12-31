import { useQuery } from '@tanstack/react-query'
import { api } from '../../shared/api/client'

type Props = { changeId: number; original: string }
type Translation = { text: string; generatedByAi: boolean }

export default function PlainLanguage({ changeId, original }: Props) {
  const query = useQuery({ queryKey: ['translation', changeId], queryFn: () => api<Translation>(`/api/changes/${changeId}/translation`) })
  return <section className="plain-language" aria-label="Einfache Sprache">
    <h3>Original</h3><p className="plain-language-original">{original}</p>
    {query.data && <div className="plain-language-translation"><h3>{query.data.generatedByAi ? 'KI-Übersetzung' : 'Übersetzung'}</h3><p>{query.data.text}</p></div>}
    {query.isPending && <p role="status">Übersetzung wird erstellt …</p>}
    {query.isError && <p role="alert">Übersetzung gerade nicht verfügbar. Das Original bleibt sichtbar.</p>}
  </section>
}
