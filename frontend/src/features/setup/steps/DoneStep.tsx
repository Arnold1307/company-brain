import { useNavigate } from 'react-router-dom'

export default function DoneStep() {
  const navigate = useNavigate()
  return (
    <section>
      <p className="eyebrow">SCHRITT 5 VON 5</p>
      <h1>Einrichtung abgeschlossen</h1>
      <p className="page-lead">
        Open Brain ist vollständig eingerichtet und synchronisiert jetzt die gewählten Quellen im Hintergrund.
      </p>
      <button type="button" className="button primary" onClick={() => navigate('/login', { replace: true })}>
        Zur Anmeldung
      </button>
    </section>
  )
}
