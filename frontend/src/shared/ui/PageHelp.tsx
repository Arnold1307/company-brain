import { useEffect, useId, useRef, useState } from 'react'
import { Outlet, useLocation } from 'react-router-dom'

type Help = { title: string; description: string; steps: string[] }

const pages: Array<{ matches: (path: string) => boolean; help: Help }> = [
  { matches: (p) => p === '/', help: { title: 'Start', description: 'Der Wissensstrom priorisiert aktuelle Änderungen, offene Befunde und bevorstehende Go-lives aus deinen zugänglichen Projekten.', steps: ['Öffne einen Punkt im Wissensstrom, um zur zugehörigen Quelle zu springen.', 'Nutze die Go-live-Leiste für Projekte, die besondere Aufmerksamkeit benötigen.'] } },
  { matches: (p) => p === '/login' || p === '/konto-einrichten', help: { title: 'Anmeldung', description: 'Melde dich an, um nur die Projektquellen zu sehen, die deinem Konto freigegeben sind.', steps: ['Nutze die E-Mail-Adresse und das Passwort deines Open-Brain-Kontos.', 'Bei einer Einladung kontrolliere zuerst, ob du den richtigen Einmal-Link geöffnet hast.'] } },
  { matches: (p) => p === '/einrichtung', help: { title: 'Ersteinrichtung', description: 'Die Ersteinrichtung konfiguriert die Verbindung zwischen Open Brain und den organisatorischen Systemen.', steps: ['Gib nur die von deiner Organisation freigegebenen Zugangsdaten ein.', 'Schließe die Schritte nacheinander ab; der Fortschritt wird nach jedem erfolgreichen Schritt gespeichert.'] } },
  { matches: (p) => p.startsWith('/onboarding'), help: { title: 'Einrichtung', description: 'Das Onboarding verbindet deinen persönlichen GitLab-Zugang und fragt deinen Arbeitsstil für passende Ansichten ab.', steps: ['Der persönliche Token bestimmt weiterhin, welche Repositories du lesen darfst.', 'Eine abgelaufene Verbindung kannst du später unter Profil erneuern.'] } },
  { matches: (p) => p === '/chat', help: { title: 'Wissens-Chat', description: 'Stelle Fragen an freigegebene Projektquellen und erhalte Antworten mit nachvollziehbaren Zitaten.', steps: ['Wähle bei Bedarf einen Kontext-Zirkel oder bis zu fünf Ad-hoc-Uploads aus.', 'Prüfe die Quellenlinks in der Antwort, bevor du Aussagen weiterverwendest.'] } },
  { matches: (p) => p === '/context', help: { title: 'Kontext-Zirkel', description: 'Kontext-Zirkel bündeln wiederverwendbare Prompts, Skills, Daten und MCP-Hinweise für den Wissens-Chat.', steps: ['„Privat“ begrenzt einen Zirkel auf dich; „Geteilt“ macht ihn im gemeinsamen Arbeitsraum verfügbar.', 'Ad-hoc-Uploads sind durchsuchbare Arbeitsdateien und können im Chat gezielt angehängt werden.'] } },
  { matches: (p) => p === '/agents', help: { title: 'Agenten', description: 'Agenten führen wiederkehrende Fragen manuell, zeitgesteuert oder durch einen signierten Webhook aus.', steps: ['Formuliere den ersten Agentenschritt als konkrete Frage oder Aufgabe.', 'Webhook-Secrets werden nur einmal angezeigt; rotiere ein kompromittiertes Secret sofort.'] } },
  { matches: (p) => p === '/wiki', help: { title: 'Code-Wiki', description: 'Das Code-Wiki erzeugt eine navigierbare Sicht auf technische Dokumentation und verlinkte Wissensinhalte.', steps: ['Suche zunächst nach einem Projekt oder Begriff und öffne dann die passende Dokumentseite.', 'Defekte oder veraltete Links werden durch die Anzeige kenntlich gemacht.'] } },
  { matches: (p) => p === '/vault', help: { title: 'Wissensraum', description: 'Der Wissensraum bündelt freigegebene Dokumente und zeigt ihre Beziehungen als Wissenskarte.', steps: ['Wähle links einen Eintrag, um dessen Inhalt zu lesen.', 'In der Karte öffnen verbundene Punkte das betreffende Dokument oder Projekt.'] } },
  { matches: (p) => /^\/projects\/[^/]+/.test(p), help: { title: 'Projekt', description: 'Die Projektansicht verbindet Dokumentation, Entwicklungsstand, Changelog, Befunde und Go-live-Status.', steps: ['Wechsle zwischen Live und Entwicklungsstand, um die freigegebene Dokumentation zu vergleichen.', 'Die Projektbereiche führen zu Änderungen, Befunden und automatisierter Dokumentation.'] } },
  { matches: (p) => p === '/projects', help: { title: 'Projekte', description: 'Die Projektübersicht listet die Repositories, auf die dein GitLab-Konto Zugriff hat.', steps: ['Öffne ein Projekt für Dokumentation und Go-live-Informationen.', 'Fehlt ein Projekt, prüfe zuerst dessen GitLab-Berechtigung und den verbundenen Zugang.'] } },
  { matches: (p) => p === '/changes', help: { title: 'Änderungen', description: 'Diese Ansicht zeigt relevante Repository-Änderungen in verständlicher Reihenfolge.', steps: ['Filtere oder wähle eine Änderung, um ihren Kontext und betroffene Quellen zu prüfen.', 'Verknüpfe eine Änderung mit Befunden und Dokumentation, bevor du Entscheidungen triffst.'] } },
  { matches: (p) => /^\/findings\/[^/]+/.test(p), help: { title: 'Befunddetails', description: 'Hier werden widersprüchliche oder auswirkungsreiche Aussagen mit ihren Originalquellen gegenübergestellt.', steps: ['Prüfe die markierten Belege und die Eigentümer vor einer Entscheidung.', 'Beim Akzeptieren dokumentierst du die gewählte Auflösung für die Nachverfolgung.'] } },
  { matches: (p) => p === '/findings', help: { title: 'Befunde', description: 'Befunde zeigen erkannte Widersprüche, Lücken und relevante Wissenskonflikte.', steps: ['Filtere nach Status, um offene Arbeit von bearbeiteten Befunden zu trennen.', 'Öffne einen Befund, um Belege zu prüfen, Verantwortliche zuzuordnen oder zu akzeptieren.'] } },
  { matches: (p) => p.startsWith('/proposals'), help: { title: 'Vorschläge', description: 'Vorschläge bereiten nachvollziehbare Dokument- und Codeänderungen für die Review vor.', steps: ['Prüfe den Vorschlag und den Diff gegen den freigegebenen Stand.', 'Erst die Annahme eines Vorschlags startet die nachgelagerte Änderungsstrecke.'] } },
  { matches: (p) => p.startsWith('/doku'), help: { title: 'Doku erzeugen', description: 'Erzeuge und prüfe Dokumentation aus ausgewählten Projektquellen.', steps: ['Wähle den richtigen Projektstand, bevor du einen Lauf startest.', 'Vergleiche den Diff und übernimm nur fachlich bestätigte Änderungen.'] } },
  { matches: (p) => p === '/status', help: { title: 'Systemstatus', description: 'Diese Seite zeigt den Zustand der wichtigsten Open-Brain-Dienste und Verbindungen.', steps: ['Nutze die angezeigte Prüfinformation zur Eingrenzung eines Ausfalls.', 'Bei abgelaufenen GitLab-Zugängen ist Profil der richtige Bereich für eine Erneuerung.'] } },
  { matches: (p) => p === '/profile', help: { title: 'Profil', description: 'Im Profil verwaltest du deine persönlichen Angaben und die GitLab-Verbindung.', steps: ['Erneuere einen ablaufenden GitLab-Zugang rechtzeitig, um deine Quellen weiter zu verwenden.', 'Ein Widerruf entfernt den Token; bereits erzeugte Inhalte bleiben davon unberührt.'] } },
  { matches: (p) => p === '/admin/users', help: { title: 'Benutzerverwaltung', description: 'Administratoren verwalten Konten und versenden Einladungen.', steps: ['Vergib Rollen nach dem Prinzip der geringsten Berechtigung.', 'Ein Einmal-Link ist zeitlich und für den eingeladenen Empfänger begrenzt.'] } },
  { matches: (p) => p === '/quellen', help: { title: 'Quellen', description: 'Die Quellenverwaltung steuert, welche organisatorischen Wissensquellen Open Brain indizieren darf.', steps: ['Füge nur freigegebene Quellen hinzu und dokumentiere ihren Zweck.', 'Persönliche Leserechte bleiben zusätzlich relevant; eine Quelle allein garantiert keinen Zugriff.'] } },
  { matches: (p) => p === '/einstellungen', help: { title: 'Einstellungen', description: 'Hier verwaltest du systemweite Konfiguration und Betriebsparameter.', steps: ['Prüfe Auswirkungen auf alle Benutzer, bevor du eine globale Einstellung änderst.', 'Speichere und kontrolliere den Erfolg über den Systemstatus.'] } },
  { matches: (p) => p === '/help', help: { title: 'Hilfe', description: 'Die Hilfeseite erklärt Berechtigungen und die grundsätzliche Nutzung von Open Brain.', steps: ['Für seitenspezifische Hinweise ist die ?-Schaltfläche oben rechts die schnellste Hilfe.', 'Bei Verbindungsproblemen beginne mit Profil und Systemstatus.'] } },
]

export function helpForPath(path: string): Help {
  return pages.find((page) => page.matches(path))?.help ?? {
    title: 'Open-Brain-Hilfe',
    description: 'Open Brain verbindet freigegebenes Projektwissen und macht Quellen nachvollziehbar.',
    steps: ['Nutze die Navigation links, um einen Arbeitsbereich auszuwählen.', 'Öffne Einträge, um Details und verfügbare nächste Schritte zu sehen.'],
  }
}

export function GlobalHelpLayout() {
  return <><Outlet /><PageHelp /></>
}

export default function PageHelp() {
  const { pathname } = useLocation()
  const [open, setOpen] = useState(false)
  // Beim Seitenwechsel schließen: Zustand während des Renderns anpassen statt im Effekt setzen.
  const [openPath, setOpenPath] = useState(pathname)
  if (openPath !== pathname) {
    setOpenPath(pathname)
    setOpen(false)
  }
  const panelRef = useRef<HTMLDivElement>(null)
  const closeRef = useRef<HTMLButtonElement>(null)
  const titleId = useId()
  const descriptionId = useId()
  const help = helpForPath(pathname)

  useEffect(() => {
    if (!open) return
    const previous = document.activeElement as HTMLElement | null
    closeRef.current?.focus()
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') { event.preventDefault(); setOpen(false); return }
      if (event.key !== 'Tab') return
      const focusable = panelRef.current?.querySelectorAll<HTMLElement>('button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])')
      if (!focusable?.length) return
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus() }
      if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus() }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('keydown', onKeyDown)
      previous?.focus()
    }
  }, [open])

  return <>
    <button type="button" className="global-help-trigger" onClick={() => setOpen(true)} aria-label={`Hilfe zu ${help.title}`} aria-haspopup="dialog" aria-expanded={open}>?</button>
    {open && <div className="page-help-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget) setOpen(false) }}>
      <div ref={panelRef} role="dialog" aria-modal="true" aria-labelledby={titleId} aria-describedby={descriptionId} className="page-help-dialog">
        <div className="page-help-heading"><div><p className="eyebrow">SEITENHILFE</p><h2 id={titleId}>{help.title}</h2></div><button ref={closeRef} className="page-help-close" type="button" onClick={() => setOpen(false)} aria-label="Hilfe schließen">×</button></div>
        <p id={descriptionId}>{help.description}</p>
        <ul>{help.steps.map((step) => <li key={step}>{step}</li>)}</ul>
        <button type="button" className="button primary" onClick={() => setOpen(false)}>Schließen</button>
      </div>
    </div>}
  </>
}
