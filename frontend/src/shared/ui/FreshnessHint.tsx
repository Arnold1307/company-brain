type Props = { commitsBehind: number; lastChangedAt: string }

export default function FreshnessHint({ commitsBehind, lastChangedAt }: Props) {
  const changed = new Date(lastChangedAt)
  const date = Number.isNaN(changed.getTime()) ? 'Zeitpunkt unbekannt' : changed.toLocaleDateString('de-DE')
  return <p className="freshness-hint" aria-label={`Dokument aktualisiert ${date}`}>
    {commitsBehind === 0 ? 'Aktuell' : `seit ${commitsBehind} Commits nicht geändert`} · zuletzt {date}
  </p>
}
