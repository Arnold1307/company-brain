# Open Brain – Einfacher Start, Demo, Doku aus Code, MCP-Brücke

Status: Entwurf, 2026-11-15. Ergänzt `2026-11-05-open-brain-design.md`; wo sich beide widersprechen, gilt dieses Dokument.

## 1. Warum

Open Brain soll sich ohne Vorwissen starten lassen und mehr können als Drift melden:

- **Einfacher Start:** wenige, verständliche Einstellungen ohne Präfix `OPEN_BRAIN_`, keine YAML-Datei als Pflicht. Fehlt etwas, fragt eine Einrichtungsseite genau das ab und speichert es.
- **KI-unabhängig:** jeder OpenAI-kompatible Anbieter über Base-URL und Key.
- **Ein PAT statt Projektliste:** Mit GitLab-Adresse und PAT zeigt die App alle lesbaren Projekte; man wählt eine Wissensbasis und beliebig viele Code-Projekte.
- **Demo-Profil:** läuft ohne GitLab und ohne KI mit Beispieldaten.
- **Doku aus Code:** Aus einem Code-Projekt Spezifikation und Dokumentation erzeugen, Zielformat wählbar (Obsidian, Markdown, company-wiki).
- **Änderungen → Doku:** Neue Code-Änderungen holen, die Doku dazu neu erzeugen und den Unterschied zur bisherigen Doku auf einen Blick sehen.
- **Brücke:** Open Brain bietet einen MCP-Server an (für company-mcp, contextchat, Coding-Agenten) und kann Doku an company-wiki geben. Es läuft aber auch eigenständig ohne beides.

## 2. Ziele, Nicht-Ziele, Anti-Ziele

**Ziele**
- `docker compose up` mit leerer `.env` führt in die Einrichtung im Browser; nach dem Ausfüllen läuft alles ohne Neustart.
- Alle Einstellungen aus §3 lassen sich per Umgebung **oder** Einrichtungsseite setzen; die Umgebung gewinnt und ist in der Oberfläche schreibgeschützt sichtbar.
- `SPRING_PROFILES_ACTIVE=demo` startet mit Vault, zwei Projekten, Befunden, Änderungen und einem Demo-Konto, ohne Netzwerk.
- Doku-Erzeugung liefert immer einen Vergleich alt gegen neu, bevor irgendetwas geschrieben wird.
- MCP-Server mit Lesewerkzeugen und Rechten nach dem PAT der aufrufenden Person.

**Nicht-Ziele**
- Kein Schreiben in Code-Projekte. Erzeugte Doku geht als Vorschlag (Branch + MR) ins Vault oder als Export/Übergabe an company-wiki. Spec 7.6 bleibt unverändert.
- Keine Mehrmandantenfähigkeit; eine Installation = eine GitLab-Instanz.
- Kein eigener KI-Anbieter-Code je Hersteller; nur die OpenAI-kompatible API.

**Anti-Ziele**
- Eine Einrichtungsseite, die jeder Fremde im Netz zuerst ausfüllen kann.
- Geheimnisse im Klartext in der Datenbank, im Log oder in API-Antworten.
- Erzeugte Doku, die ohne menschliche Freigabe irgendwo landet.

## 3. Einstellungen

| Variable | Pflicht | Bedeutung | Vorgabe |
| --- | --- | --- | --- |
| `GITLAB_URL` | ja | Adresse der GitLab-Instanz | `https://gitlab.com` |
| `GITLAB_PAT` | ja | PAT für Sync und Index, Scopes `read_api`, `read_repository` | – |
| `AI_BASE_URL` | ja | OpenAI-kompatible Base-URL | – |
| `AI_API_KEY` | ja | API-Key | – |
| `AI_CHAT_MODEL` | ja | Chat-Modell | – |
| `AI_EMBEDDING_MODEL` | ja | Embedding-Modell; Dimension wird bei der Prüfung gemessen | – |
| `GITLAB_WEBHOOK_SECRET` | nein | Ohne: Sync nur nach Zeitplan (alle 15 min) | erzeugt |
| `PUBLIC_URL` | nein | Basis für Einmal-Links und Webhooks | relativ |
| `ENCRYPTION_KEY` | nein | Base64, 32 Byte; ohne wird einer in `<data>/encryption.key` erzeugt | erzeugt |
| `DB_PASSWORD` | nein | Datenbank-Passwort | `openbrain` |

Wissensbasis und Code-Projekte werden **nicht** per Umgebung gesetzt, sondern in der Einrichtung aus der Projektliste des PAT gewählt und später unter „Quellen“ (nur Admin) geändert. `OPEN_BRAIN_CONFIG` (YAML) bleibt als optionaler Import erhalten: liegt eine Datei vor, wird sie beim ersten Start in die Datenbank übernommen.

Die alten Namen `OPEN_BRAIN_*` werden ein Release lang weiter gelesen und beim Start als veraltet gemeldet. **[Entscheidung Umsetzer]**

## 4. Einrichtung (Setup)

- Solange **kein Admin existiert** oder eine Pflichteinstellung fehlt, leitet jede Seite auf `/einrichtung`. Die API antwortet außerhalb von `/api/setup/**` mit `503` und Code `SETUP_REQUIRED`.
- **Schutz:** Beim Start im Einrichtungsmodus schreibt die App einen 8-stelligen Einrichtungscode ins Log (stdout). Ohne diesen Code nimmt `/api/setup/**` nichts an. Läuft die Einrichtung über `localhost`, ist der Code trotzdem nötig. **[Entscheidung Umsetzer, Muster wie Jenkins]**
- Schritte:
  1. Code eingeben, ersten Admin anlegen (E-Mail, Name, Passwort). Ersetzt `--create-admin`, das als Notweg bleibt.
  2. GitLab: Adresse und PAT, sofortige Prüfung (gültig, Scopes, Ablauf).
  3. Quellen: Liste aller lesbaren Projekte mit Suche; eine Wissensbasis (Pflicht) und beliebig viele Code-Projekte. Vorgaben je Projekt: Entwicklungs-Branch = Standard-Branch; Live-Branch = erster vorhandener aus `prod`, `production`, `live`, `release`, sonst Auswahl; Doku-Pfade `README.md`, `CHANGELOG.md`, `docs/**/*.md`. Feinheiten unter „Erweitert“.
  4. KI: Base-URL, Key, Chat- und Embedding-Modell; Prüfung durch einen Chat-Aufruf und ein Embedding, dabei wird die Dimension gemessen. Modellliste aus `GET {base}/models`, falls der Anbieter sie liefert; sonst Freitext.
  5. Fertig: Sync startet, Weiterleitung zur Anmeldung.
- Werte aus der Umgebung erscheinen vorausgefüllt und gesperrt.
- Nach der Einrichtung ändert nur ein Admin die Einstellungen unter „Einstellungen“ (gleiche Formulare, ohne Code).
- Änderungen wirken **ohne Neustart**: Katalog, GitLab- und KI-Zugang werden neu aufgebaut; laufende Jobs nutzen den Stand, mit dem sie gestartet sind.

## 5. Demo-Profil

- Aktiv mit `SPRING_PROFILES_ACTIVE=demo`. Kein GitLab, keine KI, kein Netzwerk nötig. **[Entscheidung Umsetzer; Frage nach Zielgruppe der Demo blieb offen]**
- Beim Start erzeugt die App aus `classpath:demo/` lokale Git-Repos unter `<data>/demo-remotes/` (Vault `demo/wissen`, Projekte `demo/shop-backend`, `demo/billing`) mit mehreren Commits, `main`/`prod`-Branches und absichtlichen Widersprüchen.
- GitLab wird durch `DemoGitLab` ersetzt (alle Demo-Quellen lesbar, PAT-Prüfung immer erfolgreich), die KI durch `DemoAi` (deterministische Antworten aus Vorlagen, Embeddings per Hash).
- Konto `demo@openbrain.local` / Passwort `demo-demo-demo`, Rolle Admin, Onboarding abgeschlossen. Die Login-Seite zeigt im Demo-Modus einen Hinweis mit diesen Daten.
- Einrichtung wird übersprungen. Ein Banner „Demo-Modus“ ist auf jeder Seite sichtbar.

## 6. Doku aus Code

Begriffe (in `CONTEXT.md` aufnehmen): **Doku-Lauf** = ein Erzeugungsvorgang für ein Projekt an einem Commit; **Doku-Ziel** = wohin das Ergebnis gehen kann; **Doku-Vorlage** = Art der Doku (Spezifikation, technische Doku, Changelog-Erklärung).

- **Code lesen:** Heute klont Open Brain bewusst keinen Quellcode. Für Doku aus Code wird das je Projekt freigeschaltet (`codePaths`, Vorgabe leer = aus). Nur diese Pfade kommen per Sparse Checkout auf die Platte. Der Secret-Scan läuft über Code, bevor er an die KI geht.
- **Ablauf:** Projekt + Vorlage + Ziel wählen → Doku-Lauf als Job → KI fasst Dateien in Abschnitten zusammen (Map) und schreibt daraus die Doku (Reduce) → Ergebnis gespeichert als Satz Markdown-Dateien mit Quellenangaben (Pfad, Commit).
- **Änderungen → Doku:** „Änderungen holen“ startet einen Sync; danach erzeugt ein Doku-Lauf nur die Abschnitte neu, deren Quelldateien sich seit dem letzten Lauf geändert haben. Die Ansicht „Unterschied“ zeigt je Datei alt gegen neu nebeneinander (Zeilen-Diff wie bei Vorschlägen), oben eine Zusammenfassung: welche Code-Commits, welche Doku-Dateien geändert, hinzugekommen, entfallen.
- **Ziele:**
  - *Obsidian-Vault:* als Vorschlag (Branch + MR) über den bestehenden `VaultProposalPublisher`, mehrere Dateien in einem Commit, Ordner wählbar, Wikilinks und Frontmatter (`source`, `commit`, `generated: true`).
  - *Markdown-Export:* ZIP zum Herunterladen.
  - *company-wiki:* über einen MCP-Client-Aufruf (§7).
- Nichts wird ohne Klick auf „Übernehmen“ geschrieben.

## 7. MCP-Brücke

- **MCP-Server** unter `/mcp` (Streamable HTTP). Authentifizierung per `Authorization: Bearer <GitLab-PAT>` der aufrufenden Person; daraus entsteht wie im Web ein `AccessScope`. Werkzeuge: `search_knowledge`, `read_document`, `list_findings`, `get_finding`, `list_changes`, `generate_docs` (startet Doku-Lauf, liefert Lauf-ID), `get_doc_run`.
- **MCP-Clients (Verbindungen):** Admin trägt unter „Verbindungen“ MCP-Server ein (Name, URL, optionaler Bearer-Token verschlüsselt). Open Brain listet deren Werkzeuge. Ein Doku-Ziel kann eine Verbindung + Werkzeugname sein (z. B. company-wiki `create_or_update_page`); die Argumente werden aus Titel, Pfad und Inhalt nach einer einstellbaren Zuordnung gebaut.
- **Eigenständig:** Ohne Verbindungen fehlen nur die zusätzlichen Ziele; alles andere läuft.
- company-mcp und company-wiki liegen nicht in diesem Workspace. Angenommen wird, dass beide per MCP erreichbar sind. Bietet company-wiki nur REST, kommt ein eigener `DocTarget`-Adapter dazu. **[Annahme, vor Plan 4 prüfen]**

## 8. Bekannte Fehler, die vorab behoben werden

- Das Backend liefert `index.html` nur unter `/`; alle anderen SPA-Routen geben 404.
- Der Einmal-Link zeigt auf `/konto-einrichten`, das Frontend nutzt `/activate`.
- `npm ci` scheitert am Peer-Konflikt `openapi-typescript` ↔ TypeScript 6 (behoben per `overrides`).
- `docker-compose.yml` setzt Konfiguration und Pflichtvariablen nicht.

## 9. Ansätze

| Ansatz | Vorteil | Nachteil | Wahl |
| --- | --- | --- | --- |
| Einstellungen in DB + `CatalogHolder`, Beans lesen `current()` | Wirkt ohne Neustart, testbar | Umbau an ~30 Stellen | **gewählt** |
| Nach Einrichtung Prozess beenden, Compose startet neu | Wenig Code | Abhängig von `restart:`-Policy, schlechte UX, Fehler unsichtbar | verworfen |
| Weiter YAML, Einrichtung schreibt Datei | Bestehende Logik bleibt | Datei im Container beschreibbar machen, Geheimnisse in Datei | verworfen |

## 10. Dem Umsetzer überlassen

Layout der Einrichtungsseiten im Stil der bestehenden Onboarding-Seite; Texte der Demo-Inhalte; Prompt-Wortlaut der Doku-Vorlagen; Aufteilung der Map-Reduce-Blöcke nach Tokenbudget.
