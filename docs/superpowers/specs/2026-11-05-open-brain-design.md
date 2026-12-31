# Open Brain – Design

Stand: 2026-11-05 · Status: Entwurf zur Freigabe · Arbeitsordner: `company-brain`

Begriff: GitLab nennt Pull Requests „Merge Requests“. Dieses Dokument schreibt **MR**.

Kennzeichnung der Entscheidungen:
**[Vorgabe]** hat der Auftraggeber entschieden. **[Design]** ist eine Festlegung des Autors, die bei der Freigabe geändert werden kann. Alles ohne Kennzeichnung folgt direkt aus diesen beiden.

---

## 1. Warum es das geben soll

Code ändert sich schneller, als Menschen hinterherkommen. Entwickler und Nicht-Entwickler brauchen eine zentrale Stelle, an der sie sehen, **was gerade gilt und wann sich was geändert hat**, statt jemanden zu fragen oder alte Doku zu lesen.

Das fachliche Wissen liegt in einem Obsidian-Vault, das technische Wissen in den READMEs, Changelogs und Dokus der Projekte. Beide Seiten laufen auseinander, und heute merkt das niemand rechtzeitig.

**Primäres Ziel [Vorgabe]:** erkennen, wann sich was geändert hat, und den **Drift** zwischen Changelog und fachlichem Wissen im Vault finden und angehen, **bevor es live geht**.

**Zweites Ziel [Vorgabe]:** Fachliche und technische Fragen stellen, Fehler untersuchen und mit dem Wissen brainstormen. Dabei soll die Person nachvollziehen können, wie das System zu seinem Ergebnis kommt.

### Was Open Brain besonders macht

**Open Brain zeigt, wo Fachlichkeit und Technik auseinanderlaufen, bevor es live geht, und jede Aussage ist belegt.**

- **Fachwissen gegen Changelog:** verglichen wird das fachliche Wissen mit den technischen Änderungen, nicht nur Doku mit Code.
- **Bezug zum Go-live:** Das System zeigt, was noch nicht im `liveBranch` ist, solange man es noch ändern kann.
- **Wörtliche Belege:** Ein Befund ohne prüfbares Zitat wird verworfen.
- **Keine neue Arbeitsweise:** Obsidian und GitLab bleiben, auch die Rechte kommen aus GitLab.
- **Freie Wahl der KI:** Über die Base-URL ist auch ein eigenes Modell möglich, sodass das Wissen im Haus bleiben kann.

Rechtebewusste Suche allein ist kein Alleinstellungsmerkmal, das bieten auch Unternehmenssuchen. Eine kurze Marktsuche am 2026-11-05 fand dasselbe Gesamtpaket nicht; das ist kein Beweis. Der Nutzen hängt außerdem an gepflegten Changelogs und Notizen.

### Woran man den Erfolg erkennt

1. Vor einem Merge nach `prod` sieht man auf einer Seite, was live gehen wird und wo es dem Vault widerspricht.
2. Mindestens ein realer Drift wird gefunden und behoben, bevor er live geht.
3. Eine Nicht-Entwicklerin bekommt auf eine fachliche Frage eine Antwort mit prüfbaren Quellen und deren Stand.
4. Eine Erkenntnis aus dem Chat landet als geprüfter MR im Vault und ist danach in Obsidian sichtbar.

---

## 2. Ziele und Abgrenzung

### Ziele (Version 1)

- Zentrale Konfiguration von einem Vault-Repo und beliebig vielen Projekt-Repos
- Lesen und Verstehen des Vaults: Obsidian-Links, Backlinks, Frontmatter, Tags
- Anzeige von README, Changelog und Doku aller Projekte
- Zeitachse aller Änderungen, getrennt nach „live“ und „noch nicht live“
- Drift-Erkennung mit Befunden, Status und Go-live-Sicht je Projekt
- KI-Chat für Fragen, Fehleranalyse und Brainstorming mit Quellenangaben
- Vorschläge aus dem System als Branch und MR ins Vault
- Anzeige offener MRs und Branches des Vaults
- Rechte exakt wie in GitLab
- Eigene Konten zur Anmeldung, optional Entra ID, und ein geführtes Onboarding
- Verantwortliche je Notiz und Projekt, damit ein Befund bei der richtigen Person landet
- Benachrichtigungen bei neuem Befund und bei offenem Merge nach `liveBranch`
- Wissenslücken: Fragen ohne Beleg werden gesammelt
- Rückmeldung auf KI-Ergebnisse, damit die Fehlalarmquote messbar wird

### Nicht-Ziele (Version 1)

- **Kein Quellcode im Index [Vorgabe].** Nur README, Changelog und Doku.
- **Kein Schreiben in Projekt-Repos [Vorgabe].** Auch keine MR-Kommentare, Labels oder Statusmeldungen.
- Kein Ersatz für Obsidian. Die Hauptbearbeitung bleibt lokal.
- Keine eigene Rechteverwaltung für Inhalte. Eigene Konten regeln nur die Anmeldung, was jemand sehen darf, bestimmt weiter GitLab.
- Kein Freigeben oder Mergen im System. Das passiert in GitLab **[Design]**.
- Keine Vorgaben oder Steuerung, wie Code in den `liveBranch` kommt. Das regeln die Entwickler außerhalb **[Vorgabe]**. Das System funktioniert mit Merge, Squash, Cherry-Pick und Hotfixes gleichermaßen.
- Kein automatisches Blockieren eines Go-lives. Das System warnt, es entscheidet nicht **[Design]**.
- Kein anderer Git-Anbieter als GitLab. Die Trennung über Ports hält das später offen, gebaut wird es nicht.

### Anti-Ziele: Das wäre ein Fehlschlag, auch wenn alles technisch läuft

- Die KI verrät Inhalte, die die Person in GitLab nicht sehen darf.
- Das System schreibt in ein Projekt-Repo oder direkt auf den Hauptbranch des Vaults.
- Antworten klingen sicher, haben aber keine prüfbare Quelle.
- Die Drift-Liste ist so voll von Fehlalarmen, dass niemand mehr hinsieht. **Genauigkeit geht vor Vollständigkeit.**
- Das System verändert Notizen so, dass Obsidian-Nutzer Formatierungs- oder Merge-Chaos bekommen.

---

## 3. Bewusste Grenzen des Ansatzes

- **Doku gegen Doku:** Das System vergleicht Dokumente und sieht nicht, was der Code tut. Verhält sich der Code anders als der Changelog behauptet, bleibt das unentdeckt.
- **Fehlende Changelogs:** Ohne Eintrag gibt es nichts zu vergleichen. Das System sieht aber am Vergleich der Dateipfade beider Branches, dass sich etwas unterscheidet, ohne dass die Doku mitgezogen ist, und meldet das als eigenen Befund (Abschnitt 7.3). Die Dateiinhalte des Codes liest es dafür nicht.
- **Vault-Rechte:** Git kennt keine Rechte pro Ordner. Wer das Vault-Projekt sehen darf, sieht das ganze Vault. Vertrauliches Wissen gehört in ein anderes Repo.
- **KI-Anbieter:** Alles, was als Kontext an die KI geht, verlässt das System in Richtung der konfigurierten Base-URL. Bei externen Anbietern ist das eine Datenschutzentscheidung des Betreibers.

---

## 4. Nutzer und Rechte

| Rolle | Was sie tut | Wie sie erkannt wird |
| --- | --- | --- |
| Leser (Entwickler oder Fachbereich) | sieht Doku und Zeitachse, nutzt den Chat, bearbeitet Befunde | Sichtrecht am Projekt in GitLab |
| Autor | stellt Vorschläge fürs Vault ein | mindestens Rolle Developer im Vault-Projekt |
| Prüfer | gibt MRs frei und merged, in GitLab | Regeln des Vault-Projekts in GitLab |
| Administrator | lädt Personen ein, sperrt Konten, setzt Passwörter zurück | Rolle im System; gibt keinen Zugriff auf Inhalte oder PATs anderer |
| Betreiber | pflegt die Konfiguration, betreibt das System | Zugriff auf Konfiguration und Server |

**Wichtig für den Betrieb:** In GitLab können nur Rollen ab Developer Branches pushen. Nicht-Entwickler, die Vorschläge einstellen sollen, brauchen diese Rolle im Vault-Projekt.

**Zwei Wege ins Vault [Vorgabe]:** Obsidian-Nutzer pushen direkt auf den Hauptbranch, ohne Prüfung. Alles, was aus dem System kommt, geht immer über Branch und MR und wird von einer Person freigegeben. GitLab kann das deshalb nicht allein über einen gesperrten Hauptbranch erzwingen, die Regel für das System sichert Abschnitt 7.6 ab. Direkte Pushes erscheinen wie alle Änderungen in der Zeitachse und laufen durch die Drift-Prüfung.

Alle Nutzer haben einen GitLab-Account **[Vorgabe]**.

### Anmeldung [Vorgabe: eigene Benutzerdatenbank, Entra ID optional]

Anmeldung und GitLab-Verbindung sind getrennt. Das Konto sagt, **wer** jemand ist, der PAT sagt, **was** die Person sehen darf.

**Eigene Konten [Design: Details]:**

- **Einladung:** Administratoren legen Konten per E-Mail-Adresse an. Es gibt keine offene Registrierung. Das System erzeugt einen einmaligen Link, gültig 72 Stunden, über den die Person ihr Passwort setzt. Mit konfigurierter E-Mail wird er verschickt, sonst gibt der Administrator ihn weiter.
- **Erster Administrator:** Der Betreiber erzeugt ihn mit `java -jar app.jar --create-admin=<email>`. Das gibt einen einmaligen Link in der Konsole aus.
- **Passwort:** Mindestens 12 Zeichen, keine häufig genutzten Passwörter, gespeichert mit Argon2id. Vergessene Passwörter setzt in Version 1 ein Administrator per neuem Link zurück.
- **Schutz:** Nach 5 Fehlversuchen ist das Konto 15 Minuten gesperrt, je IP-Adresse gelten höchstens 20 Versuche pro Minute. Fehlermeldungen verraten nicht, ob es eine Adresse gibt.
- **Session:** Sie endet nach 12 Stunden ohne Nutzung, spätestens nach 7 Tagen. Ein neues Passwort oder das Sperren beendet alle Sessions der Person.
- **Sperren:** Ein gesperrtes Konto verliert sofort Sessions und gespeicherten PAT. Der letzte Administrator lässt sich nicht sperren.
- **Protokoll:** Anmeldungen, Einladungen, Sperren und PAT-Änderungen werden ohne Geheimnisse protokolliert.

**Entra ID (optional):** Über `auth.oidc` in der Konfiguration kommt die Anmeldung per OpenID Connect dazu. Ohne diese Angaben erscheint der Knopf nicht. Erlaubt ist nur der konfigurierte Mandant. Das Konto wird über `tid` und `oid` wiedererkannt, nicht über die E-Mail. Beim ersten Anmelden entsteht ein Konto, oder es wird mit einem noch nicht verknüpften Konto gleicher E-Mail verbunden. Mit `auth.local.enabled: false` lassen sich Passwörter ganz abschalten. Die Mehrfaktor-Anmeldung regelt dann Entra ID.

### GitLab verbinden: der PAT [Vorgabe]

1. Nach der Anmeldung führt das Onboarding zur Anleitung, mit Direktlink auf die GitLab-Seite und vorausgefülltem Namen und Scopes.
2. Die Person trägt den PAT ein. Das Backend prüft ihn sofort bei GitLab und zeigt Konto, Scopes und Ablaufdatum.
3. **Abgleich:** Die Haupt-E-Mail des GitLab-Kontos muss zur E-Mail des Kontos passen, damit niemand mit einem fremden PAT fremde Rechte nutzt. Weichen die Adressen ab, hinterlegt ein Administrator den GitLab-Benutzernamen am Konto **[Design]**. Jedes GitLab-Konto gehört zu höchstens einem Konto.
4. Das Backend speichert den PAT verschlüsselt. Er bleibt über das Abmelden hinaus gespeichert, damit man ihn nur einmal einträgt **[Design]**.
5. **Ablauf:** 14 Tage vorher warnt das System. Ist der PAT abgelaufen oder widerrufen, bleibt die Person angemeldet und landet wieder beim Schritt „GitLab verbinden“. Ein Entwurf geht dabei nicht verloren.
6. **Entfernen:** Die Person kann den PAT im Profil ersetzen oder löschen. Nach 90 Tagen ohne Anmeldung löscht das System ihn selbst **[Design]**.

Ohne gültigen PAT sind nur Anmeldung, Onboarding, Hilfe und Profil erreichbar. Alle Inhalte antworten mit dem Code `GITLAB_CONNECTION_REQUIRED`.

**Scopes [Design]:** `read_api` und `write_repository`. Der volle Scope `api` ist nicht nötig, weil das System nur liest und den MR beim Push über Git-Push-Optionen anlegt. Eine Person ohne Schreibwunsch kommt mit `read_api` aus und nutzt alles außer Vorschlägen.

**Sicherheitsregeln:**

- Verschlüsselung mit AES-256-GCM; der Schlüssel kommt aus der Umgebung und hat eine Schlüssel-ID für die Rotation.
- Der PAT erscheint nie im Frontend, in Logs, Fehlermeldungen, Git-URLs oder Prozessargumenten. Auch Administratoren sehen ihn nicht.
- Session als `HttpOnly`-, `Secure`-, `SameSite=Lax`-Cookie mit CSRF-Schutz für schreibende Aufrufe.
- Bei jeder Rechteprüfung wird der PAT mitgeprüft, ein Entzug in GitLab wirkt also innerhalb von Minuten.

### Onboarding [Vorgabe: Seite nach dem Login, dort PAT und Erklärung; Design: Ablauf]

Beim ersten Anmelden führt das System durch fünf Schritte. Vorlage ist `docs/superpowers/specs/mockups/onboarding.html`.

| Schritt | Inhalt | Pflicht |
| --- | --- | --- |
| 1. Willkommen | Beispiel für den Wissensstrom, die vier Farben, was man hier tun kann | nein |
| 2. GitLab verbinden | Warum ein PAT nötig ist, Anleitung, Eingabe, sofortige Prüfung mit klarer Meldung | **ja** |
| 3. Deine Quellen | Lesbares Vault und Projekte aus den eigenen Rechten, ob Vorschläge möglich sind, was bei fehlenden Projekten zu tun ist, was die KI bekommt | nein |
| 4. So arbeitest du | Fachbereich, Entwicklung oder Leitung/Support; Obsidian-Einrichtung bei Bedarf; Benachrichtigungen | nein |
| 5. Los geht's | Drei konkrete erste Schritte | nein |

- Der Fortschritt wird am Konto gespeichert und überlebt das Abmelden.
- Die Arbeitsweise ändert nur Reihenfolge und Fragevorschläge auf der Startseite, **nie Rechte**.
- Meldungen bei der Prüfung: ungültig, abgelaufen, nur Leserechte (erlaubt, ohne Vorschläge), fehlender Scope `read_api`, E-Mail passt nicht.
- Muss der PAT später erneuert werden, erscheint nur Schritt 2, danach geht es zur vorherigen Seite zurück.
- Unter „Hilfe“ lässt sich die Einführung jederzeit erneut öffnen, das Profil bündelt PAT, Passwort, Arbeitsweise und Benachrichtigungen.

### Sichtbarkeit: Filtern, bevor die KI etwas bekommt

- Mit dem PAT ermittelt das Backend die GitLab-Projekte, deren **Repository-Inhalt** die Person lesen darf, und hält sie 5 Minuten im Speicher **[Design]**. Dass ein Projekt nur als vorhanden sichtbar ist, reicht nicht. In privaten Projekten kann die Rolle Guest die Dateien normalerweise nicht lesen; Nicht-Entwickler brauchen dort mindestens die Rolle Reporter.
- Jede Leseoperation benötigt ein `AccessScope`-Objekt, das nur diese Prüfung erzeugen kann. Suche, Zeitachse, Dokumente und Befunde lassen sich ohne dieses Objekt nicht aufrufen. Der Filter sitzt in der SQL-Abfrage.
- Ist GitLab nicht erreichbar, gilt der letzte Stand noch höchstens 15 Minuten. Danach wird der Zugriff verweigert (fail closed) **[Design]**.
- Ein Befund ist nur sichtbar, wenn die Person **beide** beteiligten Quellen sehen darf.
- Antworten nennen nie, dass es gefilterte Treffer gab. Auch das wäre eine Auskunft.
- Chats sind privat pro Person. Jede Nachricht merkt sich die verwendeten Quellen. Hat die Person das Recht an einer dieser Quellen verloren, wird die ganze Antwort durch einen neutralen Hinweis ersetzt und nicht mehr als Kontext an die KI gegeben **[Design]**. Das Teilen von Chats ist nicht Teil von Version 1.

---

## 5. Zentrale Konfiguration

Eine Datei `open-brain.yaml` definiert, wo das Vault liegt und welche Projekte eingebunden sind **[Vorgabe: zentrale Stelle; Design: YAML-Datei]**. Sie enthält keine Geheimnisse, nur Namen von Umgebungsvariablen. Sie wird in einem eigenen Git-Repo versioniert und in den Container gemountet. Änderungen werden beim Neustart gelesen; ungültige Konfiguration verhindert den Start mit einer klaren Meldung.

```yaml
auth:
  local:
    enabled: true
  oidc:                                    # optional, zum Beispiel Entra ID
    issuer: https://login.microsoftonline.com/<tenant-id>/v2.0
    clientId: <client-id>
    clientSecretEnv: OPEN_BRAIN_OIDC_SECRET
    displayName: Microsoft Entra ID

gitlab:
  baseUrl: https://gitlab.example.com
  serviceTokenEnv: OPEN_BRAIN_GITLAB_SERVICE_TOKEN   # nur Lesen
  webhookSecretEnv: OPEN_BRAIN_WEBHOOK_SECRET

vault:
  project: wissen/company-vault
  mainBranch: main
  include: ["**/*.md"]
  exclude: [".obsidian/**", ".trash/**", "templates/**"]
  proposalFolder: inbox/
  defaultOwners: [mweber]                  # wenn die Notiz kein Frontmatter-Feld owner hat

projects:
  - project: shop/backend
    displayName: Shop Backend
    developBranch: main
    liveBranch: prod
    changelog: CHANGELOG.md
    readme: README.md
    docs: ["docs/**/*.md"]
    vaultPaths: ["fachlich/checkout/**"]   # optionaler Hinweis für den Drift-Abgleich
    owners: [tlang]                        # GitLab-Benutzernamen
    notifyWebhookEnv: OPEN_BRAIN_NOTIFY_SHOP   # optionaler Teams- oder Slack-Kanal

ai:
  baseUrl: https://llm.example.com/v1
  apiKeyEnv: OPEN_BRAIN_AI_KEY
  chatModel: <modellname>
  embeddingModel: <modellname>
  embeddingDimensions: 1024
  dailyDriftCheckLimit: 200

notifications:
  bundleMinutes: 30
  mail:                                    # optional
    host: smtp.example.com
    from: open-brain@example.com
    passwordEnv: OPEN_BRAIN_SMTP_PASSWORD

sync:
  reconcileCron: "0 2 * * *"
```

**KI [Vorgabe: offen über Base-URL]:** Das System spricht die OpenAI-kompatible API an **[Design]**. Chat- und Embedding-Modell sind getrennt einstellbar. Wechselt das Embedding-Modell oder seine Dimension, stößt der Start eine vollständige Neuindizierung an. Der Index bleibt bis zu deren Abschluss auf dem alten Stand nutzbar.

**Service-Token [Design]:** Für Sync und Index nutzt das System ein eigenes GitLab-Token mit `read_api` und `read_repository`. Der Index ist dadurch für alle derselbe, die Sichtbarkeit regelt ausschließlich `AccessScope`.

---

## 6. Use Cases

| ID | Use Case | Wer | Ergebnis |
| --- | --- | --- | --- |
| UC-01 | Anmelden und GitLab verbinden | alle | Session, Onboarding, verschlüsselter PAT |
| UC-02 | Was gab es Neues? | alle | Zeitachse über alle sichtbaren Quellen, filterbar nach Projekt, Zeitraum, Art und Live-Status |
| UC-03 | Was geht als Nächstes live? | alle | Go-live-Sicht eines Projekts: noch nicht live, offene Befunde, zugehörige Vault-Notizen |
| UC-04 | Drift prüfen und bearbeiten | alle | Befund mit Belegen auf beiden Seiten; Status ändern, im Chat nachfragen oder Vault-Vorschlag erstellen |
| UC-05 | Projektdoku lesen | alle | README, Changelog, Doku mit Aktualitätsanzeige |
| UC-06 | Vault lesen | alle | Notiz mit aufgelösten Links, Backlinks und Tags |
| UC-07 | Fachliche oder technische Frage stellen | alle | Antwort mit Zitaten, Commit-Stand und sichtbaren Arbeitsschritten |
| UC-08 | Fehler untersuchen | alle | Einordnung, Hypothesen, betroffene Stellen, jüngste Änderungen im Umfeld, nächste Schritte |
| UC-09 | Brainstorming | alle | Ideen, klar getrennt in „belegt“ und „Idee“ |
| UC-10 | Erkenntnis vorschlagen | Autor | Bearbeiteter Entwurf wird Branch und MR im Vault |
| UC-11 | Offene MRs und Branches sehen | alle | Liste mit Status, Diff und Link nach GitLab |
| UC-12 | Betriebszustand sehen | alle | Letzter Sync je Quelle, Fehler, letzter guter Stand |
| UC-13 | Fehler oder gewollt? | Support | Geltende Regel, Änderungsdatum und Live-Status mit Quellen |
| UC-14 | Betroffene Regeln vor der Umsetzung finden | Entwickler | Passende Vault-Notizen zu einem Vorhaben |
| UC-15 | Was ändert sich beim nächsten Release? | Fachbereich | Noch nicht live gegangene Änderungen in Fachsprache |
| UC-16 | Können wir live gehen? | Projektleitung | Offene Befunde je Projekt und wer sie klären muss |
| UC-17 | Warum wurde das so entschieden? | alle | Entscheidung, Datum und Autor aus dem Vault |
| UC-18 | Einarbeiten | neue Kollegen | Fragen an das Wissen, im Rahmen der eigenen Rechte |
| UC-19 | Meine Befunde sehen | Verantwortliche | Gefilterte Liste und Benachrichtigung |
| UC-20 | Wissenslücken schließen | Vault-Pflege | Häufige Fragen ohne Beleg, daraus ein Vorschlag fürs Vault |
| UC-21 | Ergebnis bewerten | alle | „Stimmt“ oder „falscher Alarm“ auf Befunden, hilfreich oder nicht auf Antworten |

Spätere Ausbaustufen ergänzen: „Was galt am 3. März?“ (Zeitreise), „Passt mein Changelog-Eintrag?“ vor dem Commit (MCP oder Pipeline) und ein geführter Einstieg für neue Kollegen.

---

## 7. Workflows

### 7.1 Wissen synchronisieren

Webhook plus nächtlicher Abgleich, damit nichts verloren geht, wenn ein Webhook ausfällt.

```mermaid
flowchart LR
  P[Push in GitLab] --> W[Webhook prüfen]
  C[Nächtlicher Abgleich] --> J
  W --> J[Sync-Job einreihen]
  J --> F[Git fetch mit Service-Token]
  F --> D[Geänderte Doku-Dateien bestimmen]
  D --> X[Parsen, Abschnitte bilden, Embeddings]
  X --> S[Neuen Stand atomar aktivieren]
  S --> E[Änderungen in Zeitachse schreiben]
  E --> R[Drift-Prüfung einreihen]
  X -- Fehler --> L[Letzter guter Stand bleibt aktiv, Fehler sichtbar]
```

Regeln:

- **Zwei Stände je Projekt:** `developBranch` und `liveBranch` werden getrennt ausgewertet.
- **Idempotent:** Ein Job ist durch Quelle und Commit-SHA eindeutig. Unveränderte Abschnitte werden über einen Inhalts-Hash nicht neu eingebettet.
- **Webhook-Antwort:** Das Secret wird in konstanter Zeit geprüft, dann antwortet der Endpunkt sofort. Die Arbeit läuft im Job.
- **Absturz:** Jobs im Status `running` werden beim Start als fehlgeschlagen markiert und neu eingereiht.

### 7.2 Änderungen erfassen

- **Changelog:** Der Parser kennt das Format „Keep a Changelog“ und erkennt Versionen und Einträge. Bei anderen Formaten dient der Git-Diff der Datei als Eintrag **[Design]**.
- **Vault und Doku:** Jeder Commit mit betroffener Datei wird zu einem Änderungsereignis mit Autor, Datum, Commit und Pfad.
- **Live-Status [Design]:** Ein Eintrag gilt als **noch nicht live**, wenn sein Text im `developBranch`, aber nicht im `liveBranch` steht. Verglichen wird der Inhalt der Dateien, nicht die Commit-Historie, damit die Merge-Art keine Rolle spielt. Der Eintrag wechselt auf **live seit <Datum>**, sobald der Sync ihn im `liveBranch` findet.
- **Datum:** Maßgeblich ist das Commit-Datum aus Git. Datum und Version im Changelog-Text werden nur angezeigt.

### 7.3 Drift erkennen

```mermaid
flowchart TD
  T[Neue Änderung: Changelog, Doku oder Vault] --> K[Kandidaten suchen: vaultPaths, Frontmatter, Hybridsuche]
  K --> A[KI vergleicht und liefert strukturiertes Ergebnis]
  A --> V{Zitate wörtlich in den Quellen?}
  V -- nein --> Q[Verwerfen und zählen]
  V -- ja --> Fp{Fingerabdruck bekannt?}
  Fp -- ja --> U[Bestehenden Befund aktualisieren]
  Fp -- nein --> N[Neuer Befund: offen]
```

**Befundarten:**

| Art | Bedeutung | Ermittlung |
| --- | --- | --- |
| `WIDERSPRUCH` | Changelog oder Doku und Vault sagen Gegensätzliches | KI |
| `FACHLICH_FEHLT` | Technische Änderung ohne Entsprechung im Vault | KI |
| `TECHNIK_FEHLT` | Fachliche Änderung im Vault ohne Entsprechung in Changelog oder Doku | KI |
| `DOKU_NICHT_GEPFLEGT` | `developBranch` und `liveBranch` unterscheiden sich außerhalb der Doku, Changelog und Doku sind aber identisch | deterministisch aus dem Pfadvergleich beider Branches |

**Regeln gegen Fehlalarme und Kosten:**

- **Belege bei `WIDERSPRUCH`:** Wörtliche Zitate aus beiden Quellen. Das System prüft sie per Textvergleich und verwirft Befunde ohne gültiges Zitat. Das ist die wichtigste Schutzmaßnahme.
- **Belege bei `FACHLICH_FEHLT` und `TECHNIK_FEHLT` [Design]:** Ein wörtliches Zitat der vorhandenen Seite, dazu die durchsuchten Bereiche der Gegenseite und die besten Kandidaten, die die KI als unpassend eingestuft hat. Das Fehlen ist damit nachvollziehbar, aber ausdrücklich als „nicht gefunden“ formuliert, nicht als sicher fehlend.
- **Wann etwas eine Entsprechung braucht [Design]:** Diese beiden Arten werden nur geprüft, wenn das Projekt über `vaultPaths` oder das Frontmatter-Feld `projects` einem Vault-Bereich zugeordnet ist. Changelog-Einträge der Kategorien `Added`, `Changed`, `Deprecated` und `Removed` werden geprüft, `Fixed` und `Security` nur auf Widersprüche. Die KI verwirft außerdem rein technische Einträge ohne fachliche Bedeutung, etwa Abhängigkeits-Updates.
- **Widersprüche** suchen `vaultPaths` und das Frontmatter-Feld `projects` zuerst ab. Ohne Zuordnung greift die Hybridsuche mit einer höheren Schwelle **[Design]**.
- **Fingerabdruck:** Art, beteiligte Quellen und normalisierte Zitate der vorhandenen Seiten. So kommen akzeptierte Befunde nicht wieder.
- **Sichtbarkeit:** Sichtbar ist ein Befund nur, wenn die Person alle genannten Quellen lesen darf, also auch die durchsuchte Gegenseite.
- **Kosten:** Mehrere Pushes auf ein Projekt werden 5 Minuten lang zusammengefasst. Nur Abschnitte mit geändertem Inhalts-Hash werden geprüft. Bei Erreichen von `dailyDriftCheckLimit` werden Prüfungen auf den nächsten Tag verschoben, nie verworfen, und das Limit wird sichtbar angezeigt. Neue Änderungen haben Vorrang vor dem Bestand.

**Welcher Stand wird verglichen [Design]:** Das Vault hat nur `main` und beschreibt den gewünschten fachlichen Stand. Verglichen wird deshalb mit dem `developBranch`, damit eine vorab korrekt gepflegte Notiz keinen falschen Widerspruch zum aktuellen Live-Stand auslöst. Zusätzlich werden Einträge geprüft, die nur im `liveBranch` stehen, zum Beispiel Hotfixes. Jeder Befund trägt den Live-Status seiner Änderung. Geht eine Änderung mit offenem Befund live, wird der Befund als „live gegangen mit offenem Befund“ hervorgehoben.

**Regeln für `DOKU_NICHT_GEPFLEGT` [Design]:** Es gibt höchstens einen Befund je Projekt. Er entsteht, wenn der Vergleich der Dateipfade beider Branches Unterschiede außerhalb von Changelog und Doku zeigt, aber keine in Changelog und Doku. Pfade wie Tests und CI-Dateien lassen sich per Konfiguration ausschließen. Eine einzige Doku-Änderung löst den Befund auf; das ist bewusst nur ein grober Hinweis. Der Fingerabdruck enthält Projekt und Commit des `liveBranch`. Ein akzeptierter Befund gilt also, bis sich der `liveBranch` ändert.

**Testdaten [Design]:** Die Eval-Suite arbeitet mit künstlichen, realitätsnahen Beispielen. Sie ist Teil der Abnahme von Schritt 3. Echte Inhalte können später ergänzt werden, sind aber keine Voraussetzung.

**Erster Sync eines Projekts [Design]:** Die Zeitachse wird 90 Tage rückwirkend gefüllt. Der vorhandene Bestand wird einmalig im Hintergrund mit niedriger Priorität geprüft, und nur für zugeordnete Vault-Bereiche. Die Ergebnisse erscheinen als Filter „Bestand“ getrennt von neuen Befunden, damit die Liste am ersten Tag nicht überläuft.

**Status eines Befunds:** `OFFEN` → `IN_BEARBEITUNG` → `BEHOBEN` oder `AKZEPTIERT` (mit Pflichtbegründung). Das System setzt `BEHOBEN` selbst, wenn eine erneute Prüfung den Befund nicht mehr findet, und `OFFEN` erneut, wenn er wieder auftritt. Jede Änderung wird mit Person und Zeit protokolliert.

**Priorität:** Befunde zu noch nicht live gegangenen Änderungen stehen immer oben. Ist ein MR nach `liveBranch` offen, zeigt die Go-live-Sicht das als Hinweis „Go-live steht bevor“. Das System liest den MR nur.

### 7.4 Frage stellen

1. Die Person wählt optional Quellen und einen Modus: Frage, Fehleranalyse oder Brainstorming. Die Modi sind derselbe Chat mit denselben Quellen, nur die Anweisung an die KI unterscheidet sich **[Design]**.
2. `AccessScope` wird erzeugt, die Hybridsuche läuft nur über erlaubte Quellen und beim Vault nur über den Hauptbranch. Bei Projekten gilt der `liveBranch` als das, was aktuell gilt. Abweichende Inhalte aus dem `developBranch` werden zusätzlich gefunden und im Zitat und in der Antwort als „noch nicht live“ markiert **[Design]**.
3. Die KI antwortet im Stream und zitiert die verwendeten Abschnitte.
4. Die Antwort zeigt Quellen mit Pfad, Commit und Aktualität, sowie die Arbeitsschritte: wonach gesucht wurde und welche Quellen verwendet wurden.
5. Gibt es keinen Beleg, sagt das System das und rät nicht. Im Brainstorming sind Ideen erlaubt, aber als solche gekennzeichnet.

**Inhalte offener MRs** nutzt die KI nicht, solange sie nicht freigegeben sind **[Design]**.

**Aktualität** erscheint als Hinweis, z. B. „README seit 34 Commits und 3 Monaten nicht geändert“.

### 7.4a Verantwortliche, Benachrichtigungen, Wissenslücken, Rückmeldung [Design]

**Verantwortliche:** Eine Vault-Notiz nennt sie im Frontmatter-Feld `owner`, sonst gilt `vault.defaultOwners`. Ein Projekt nennt sie in `owners`. Ein Befund erhält die Verantwortlichen aller beteiligten Quellen. Das System leitet daraus keine Rechte ab: Wer einen Befund nicht lesen darf, sieht ihn auch als Verantwortlicher nicht.

**Benachrichtigungen:**

- **Auslöser:** neuer oder wieder geöffneter Befund und ein neu geöffneter MR nach `liveBranch`. Befunde aus dem Bestand lösen nichts aus.
- **Kanäle:** E-Mail an die Verantwortlichen und ein optionaler Teams- oder Slack-Webhook je Projekt. Empfänger wird über den GitLab-Benutzernamen dem Konto zugeordnet; dessen E-Mail und Einstellung gelten. Wer abgewählt hat, bekommt nichts. Gibt es kein Konto, meldet die Statusseite das.
- **Keine Inhalte:** Eine Benachrichtigung nennt nur Projekt, Art und einen Link ins System, keine Zitate oder Titel, weil das System die Rechte des Empfängers oder Kanals dort nicht prüfen kann.
- **Bündelung:** Je Projekt und Empfänger höchstens eine Nachricht in `notifications.bundleMinutes`. Dasselbe Ereignis wird nur einmal gemeldet.
- **Ausfall:** Ein Versandfehler wird wiederholt und auf der Statusseite gezeigt, die Prüfung selbst läuft weiter.
- **Erkennen des MR:** Webhook-Ereignis `merge_request` und zusätzlich der nächtliche Abgleich. Das Lesen bleibt rein lesend.

**Wissenslücken:**

- Findet die Suche bei einer Frage in den Modi Frage oder Fehler keinen Beleg, entsteht ein Eintrag. Brainstorming zählt nicht.
- Erfasst wird nur, wenn die Person das Vault lesen darf; sonst wäre das Fehlen oft nur eine Folge ihrer Rechte.
- Gespeichert wird der Fragetext **ohne Person**, mit maskierten Secrets. Ähnliche Fragen werden zusammengezählt.
- Sichtbar ist die Liste für alle, die das Vault lesen dürfen. Daraus lässt sich direkt ein Vault-Vorschlag entwerfen oder der Eintrag verwerfen. Einträge verfallen nach 180 Tagen ohne neue Frage.

**Rückmeldung:**

- **Befund:** „Stimmt“ oder „falscher Alarm“. Ein falscher Alarm setzt den Befund auf `AKZEPTIERT` mit dieser Begründung und kommt damit nicht wieder.
- **Antwort:** hilfreich oder nicht hilfreich, optional mit Kommentar. Gespeichert wird das bei der privaten Nachricht.
- **Auswertung:** Die Statusseite zeigt die Fehlalarmquote je Befundart ab zehn Bewertungen, ohne Inhalte.
- **Eval:** Der Betreiber kann bewertete Befunde lokal als Testfälle exportieren. Der Export enthält Inhalte, bleibt außerhalb von Git und wird vor der Übernahme geprüft.

### 7.5 Vorschlag ins Vault [Vorgabe]

```mermaid
sequenceDiagram
  actor A as Autor
  participant S as Open Brain
  participant G as GitLab
  actor P as Prüfer
  A->>S: "Als Vorschlag speichern" im Chat oder Befund
  S->>A: Entwurf im Editor mit Zielordner und Diff
  A->>S: bearbeitet und bestätigt
  S->>S: Prüfen: Zielrepo, Pfad, Secret-Scan
  S->>G: Branch pushen mit PAT der Person, MR per Push-Option
  G-->>S: Webhook: MR geöffnet
  S->>A: MR im System sichtbar
  P->>G: Freigeben und mergen
  G-->>S: Push auf main
  S->>S: Sync, Notiz ist jetzt geprüftes Wissen
```

Regeln:

- **Immer menschlich ausgelöst:** Die KI schlägt nur vor. Nichts wird ohne Bestätigung gepusht. Die KI hat keine Werkzeuge mit Schreibrechten.
- **Branch-Name:** `open-brain/<gitlab-username>/<slug>-<kurz-id>`.
- **Commit:** Autor ist die Person; ein Trailer verweist auf den Ursprung, z. B. Chat oder Befund.
- **Neue Notiz:** Ablage standardmäßig in `proposalFolder`, mit Frontmatter.
- **Bestehende Notiz:** Der Vorschlag merkt sich den Basis-Commit. Hat sich die Notiz inzwischen geändert, sieht die Person das und entscheidet neu.
- **Obsidian-Treue:** Das System ändert nur die vorgeschlagenen Zeilen, formatiert nichts um und fasst `.obsidian/` nicht an.
- **Freigabe:** Passiert in GitLab. Die Regel „Autor gibt nicht selbst frei“ wird dort eingestellt. Der Betreiber muss sie auf der eingesetzten GitLab-Instanz und Lizenz prüfen. Weil Obsidian-Nutzer direkt pushen dürfen, ist die Freigabe von MRs eine Team-Regel und kein technischer Zwang für alle Wege.
- **Secret-Scan:** Ein Treffer blockiert den Push, mit Hinweis auf die Fundstelle.

### 7.6 Read-only technisch absichern

Das PAT der Person kann auf GitLab-Seite auch in Projekt-Repos schreiben. Deshalb reicht das Token nicht als Schutz. Drei Schichten sichern das ab:

1. **Es gibt nur einen Schreibweg:** Der Port `VaultProposalPublisher` ist die einzige Stelle mit Push-Code und kennt keine Repo-Auswahl. Das Ziel kommt aus `vault.project` in der Konfiguration.
2. **Der Adapter prüft vor dem Push:** Stimmt das Remote nicht mit dem Vault-Projekt überein oder ist der Zielbranch der Hauptbranch, bricht er ab.
3. **Ein Architekturtest sichert es ab:** ArchUnit lässt Git-Schreibbefehle nur in diesem Adapter zu. Ein Integrationstest beweist, dass kein Weg zu einem Projekt-Repo existiert.

---

## 8. Architektur

**Gesamtbild:** ein modularer Monolith als ein Container, dazu PostgreSQL. Getrennte Dienste oder ein Message-Broker bringen für diese Größe mehr Betrieb als Nutzen **[Design]**.

```mermaid
flowchart LR
  B[Browser: React SPA] -->|REST und SSE| API
  subgraph App[Open Brain: Spring Boot]
    API[Web-Adapter] --> UC[Use Cases je Modul]
    UC --> DOM[Domäne]
    UC --> PORTS[Ports]
    JOB[Job-Worker] --> UC
  end
  PORTS --> PG[(PostgreSQL und pgvector)]
  PORTS --> GL[GitLab REST]
  PORTS --> GIT[Git CLI und lokale Klone]
  PORTS --> AI[KI über Base-URL]
  GL -->|Webhook| API
```

### 8.1 Backend [Vorgabe: Spring Boot; Rest Design]

- Java LTS und aktuelle Spring-Boot-Linie, Maven oder Gradle nach Wahl des Umsetzers
- Spring Modulith für Modulgrenzen, hexagonale Struktur innerhalb der Module
- PostgreSQL mit pgvector und `tsvector` (deutsch und englisch), Flyway für Migrationen
- Git: native `git`-CLI als Adapter, weil Partial Clone, Sparse Checkout und Push-Optionen gebraucht werden. Tokens werden über `GIT_ASKPASS` übergeben, nie über URL oder Argumente.
- Jobs: Tabelle in PostgreSQL mit `FOR UPDATE SKIP LOCKED`, Worker auf Virtual Threads
- KI: Spring AI hinter dem eigenen Port, damit der Rest nicht an die Bibliothek gekoppelt ist
- Streaming: Server-Sent Events für den Chat

**Module:**

| Modul | Verantwortung | Wichtige Use Cases |
| --- | --- | --- |
| `identity` | Konten, Anmeldung, PAT, Onboarding, `AccessScope` | `SignIn`, `InviteUser`, `ConnectGitLab`, `ResolveAccessScope` |
| `catalog` | Konfiguration, Quellen | `LoadCatalog`, `GetSourceStatus` |
| `ingestion` | Sync, Parser, Abschnitte, Embeddings | `SyncSource`, `HandleWebhook`, `ReconcileAll` |
| `knowledge` | Dokumente, Links, Hybridsuche, Aktualität | `ReadDocument`, `SearchKnowledge` |
| `changes` | Zeitachse, Changelog, Live-Status | `ListChanges`, `GetGoLiveView` |
| `drift` | Prüfung und Befunde | `CheckDrift`, `ChangeFindingStatus` |
| `assistant` | Chat, Modi, Zitate | `AskQuestion`, `DraftNote` |
| `proposals` | Vorschläge, MR- und Branch-Anzeige | `PublishProposal`, `ListOpenProposals` |
| `notifications` | Empfänger, Bündelung, Versand | `NotifyFindingOpened`, `NotifyGoLiveSoon` |
| `platform` | Querschnitt: Verschlüsselung, Log-Bereinigung, Metriken | – |

**Paketstruktur je Modul:**

```text
drift/
  domain/        Finding, FindingStatus, Evidence (reines Java, kein Spring)
  application/   CheckDrift, ChangeFindingStatus, Ports (FindingRepository, DriftAnalyzer)
  adapter/
    in/web/      FindingController, DTOs
    in/job/      DriftCheckJobHandler
    out/persistence/
    out/ai/
```

**Wichtige Ports:** `GitRepositoryReader`, `VaultProposalPublisher`, `GitLabGateway`, `ChatModelGateway`, `EmbeddingGateway`, `KnowledgeStore`, `JobQueue`.

### 8.2 Datenmodell (Kern)

| Tabelle | Inhalt |
| --- | --- |
| `app_user` | E-Mail, Name, Passwort-Hash, Rolle, Status, Fehlversuche, Sperrzeit |
| `user_identity` | Konto, Mandant und Objekt-ID aus Entra ID |
| `gitlab_connection` | Konto, GitLab-ID und -Benutzername, verschlüsselter PAT, Schlüssel-ID, Scopes, Ablaufdatum |
| `user_token` | Gehashter Einmal-Link für Einladung oder Zurücksetzen, Ablauf, verbraucht |
| `user_settings` | Onboarding-Schritt, abgeschlossen am, Arbeitsweise, Obsidian, Benachrichtigung |
| `auth_event` | Art, Konto, Zeit, ohne Geheimnisse |
| `source` | Vault oder Projekt, GitLab-Projekt-ID, Konfiguration |
| `source_snapshot` | Quelle, Ref (develop, live, main), Commit, Status, Zeit; verweist auf den aktiven Stand |
| `document` | Stand, Pfad, Typ (`README`, `CHANGELOG`, `DOC`, `NOTE`), Titel, Frontmatter als JSONB, letzter Änderungs-Commit |
| `chunk` | Dokument, Überschriftenpfad, Text, Inhalts-Hash, Embedding, `tsvector` |
| `doc_link` | Von, Ziel, aufgelöst ja/nein; Grundlage für Backlinks |
| `change_event` | Quelle, Art, Commit, Autor, Zeit, Pfad, Version, Text, Live-Status und `live_since` |
| `drift_finding` | Art, Quellen, Zitate, Fingerabdruck, Status, Begründung, `first_seen`, `last_seen` |
| `finding_history` | Statuswechsel mit Person und Zeit |
| `proposal` | Autor, Branch, MR-IID, Status, Ursprung, Basis-Commit |
| `chat`, `message`, `citation` | Chatverlauf pro Person, Zitat mit Dokument, Commit und Anker |
| `job` | Art, Schlüssel für Idempotenz, Status, Versuche, nächster Lauf |
| `finding_owner` | Befund, GitLab-Benutzername |
| `notification` | Ereignis, Empfänger, Kanal, Status, Zeit; verhindert doppelte Meldungen |
| `knowledge_gap` | Maskierter Fragetext, Anzahl, zuletzt gefragt, Status; ohne Person |
| `finding_feedback`, `message_feedback` | Bewertung mit Person und Zeit, optional Kommentar |

Die Hybridsuche kombiniert Volltext und Vektor per Reciprocal Rank Fusion. Der Filter auf die erlaubten Quellen ist immer Teil der Abfrage.

### 8.3 Obsidian verstehen

Der Parser versteht: YAML-Frontmatter, Tags, `[[Wikilinks]]` inklusive Alias und `#Überschrift`, Einbettungen `![[...]]` und Callouts. Links werden wie in Obsidian aufgelöst, also auch per Kurzname. Mehrdeutige oder tote Links werden markiert, nicht verworfen. Abschnitte orientieren sich an Überschriften statt an fester Zeichenlänge. Anhänge werden angezeigt, in Version 1 aber nicht inhaltlich indiziert **[Design]**.

Optionales Frontmatter verbessert den Drift-Abgleich, ist aber nie Pflicht:

```yaml
projects: [shop/backend]
```

### 8.4 Frontend [Design: vom Auftraggeber freigestellt]

- React, TypeScript und Vite
- TanStack Query für Serverdaten, React Router für Navigation
- CodeMirror 6 für den Markdown-Editor
- `remark` und `rehype` mit eigenem Wikilink-Plugin; `rehype-sanitize` für jede Darstellung, auch für KI-Antworten
- TypeScript-Typen werden aus der OpenAPI-Beschreibung des Backends erzeugt
- Auslieferung durch Spring Boot unter derselben Domain, damit das Session-Cookie einfach bleibt
- Struktur nach Fachlichkeit: `features/changes`, `features/drift`, `features/chat`, `features/vault`, `features/projects`, `features/proposals`, `features/auth`, dazu `shared/`

**Grundaufbau [Vorgabe: Variante „Cockpit“, in den Entwürfen bestätigt]:** Links steht die Navigation, in der Mitte der Inhalt, rechts auf jeder Seite der KI-Assistent. Der Start zeigt sofort Änderungen und Drift. Der klickbare Entwurf `docs/superpowers/specs/mockups/prototype.html` ist die Vorlage für Aufbau, Grafiken und visuelle Richtung; alle Inhalte darin sind erfunden. `layout.html` und `screens-ai.html` sind ältere Zwischenstände.

**Bild statt Liste, wo es hilft [Design]:** Der Auftraggeber möchte die Oberfläche modern und anschaulich. Vier Grafiken tragen das:

- **Wissensstrom (Start):** Eine Zeitachse je Vault und Projekt, mit `prod`-Marke pro Projekt. Punkte sind Änderungen, Linien verbinden sie mit dem Vault. Rosa heißt Widerspruch oder Lücke, eine gestrichelte Linie führt zu einem leeren Ring für „nicht gefunden“. Jeder Punkt ist per Maus und Tastatur erreichbar und führt zum Detail.
- **Go-live-Schiene (Projekt):** Zeigt, was zwischen `liveBranch` und `developBranch` liegt.
- **Gegenüberstellung (Befund):** Beide Belege nebeneinander, in der Mitte der Unterschied, soweit er sich knapp benennen lässt.
- **Wissenslandkarte (Vault):** Graph aus Notizen und Projekten, Notizen mit offenem Befund haben einen rosa Ring.

**Logo [Design]:** Ein offener Ring aus zwei Hälften, Lila für Fachwissen und Türkis für Technik, verbunden durch eine rosa S-Linie. Die Dateien liegen unter `docs/superpowers/specs/mockups/brand/`, die Übersicht in `mockups/logo.html`. Eingesetzt wird es als Favicon, App-Icon, auf der Login-Seite, im Onboarding, in der Navigation, beim KI-Assistenten und im Kopf der E-Mails. Helle Flächen nutzen `logo-mark.svg`, dunkle `logo-mark-dark.svg`, Favicon und App-Icon eine dunkle Kachel.

**Farben haben feste Bedeutung:** Lila ist Vault, Türkis ist Technik und live, Bernstein ist noch nicht live, Rosa ist Drift. Der KI-Assistent hebt sich als dunkle Spalte ab.

**Seiten:**

| Seite | Inhalt |
| --- | --- |
| Start | „Geht bald live“ je Projekt mit offenen Befunden, danach die neuesten Änderungen |
| Änderungen | Zeitachse über alle Quellen, mit Filtern; Befunde hängen an der jeweiligen Änderung |
| Projekt | Reiter: Go-live, Changelog, README, Doku, Befunde. Go-live zeigt noch nicht live gegangene Einträge, Hinweis auf offenen MR nach `liveBranch`, Doku-Stand |
| Vault | Ordnerbaum, Notiz wie in Obsidian, Backlinks, Tags, Befunde und passende Änderungen aus Projekten |
| Befunde | Liste; im Detail beide Belege nebeneinander mit Pfad, Commit und Alter, dazu die Aktionen Vault-Vorschlag, In Bearbeitung, Akzeptieren mit Begründung |
| Vorschläge | Entwurf als Vergleich alt gegen neu mit Prüfergebnissen; offene MRs und Branches des Vaults, Link nach GitLab |
| Wissenslücken | Häufige Fragen ohne Beleg, Aktionen Vorschlag entwerfen und Verwerfen |
| Status | Letzter Sync je Quelle, Fehler, KI-Limit, Fehlalarmquote, Versandfehler |
| Login | E-Mail und Passwort, optional Entra ID |
| Konto einrichten | Passwort setzen über den Einmal-Link |
| Onboarding | Fünf Schritte laut Abschnitt 4 |
| Profil | PAT ersetzen oder entfernen, Passwort, Arbeitsweise, Benachrichtigungen |
| Hilfe | Einführung erneut öffnen, Erklärung der Begriffe und Farben |
| Benutzerverwaltung | Nur Administratoren: einladen, sperren, zurücksetzen, GitLab-Benutzername |

**KI-Assistent rechts:** Kennt die aktuelle Seite, zum Beispiel Befund oder Notiz. Das Frontend schickt dafür nur die ID; das Backend lädt den Inhalt selbst und prüft die Rechte über `AccessScope`. Die Antwort zeigt Modus, Arbeitsschritte, Quellen und Stand. Eine eigene Chat-Seite ist nicht nötig; der Assistent lässt sich breit aufziehen **[Design]**.

Die Sprache der Oberfläche ist Deutsch; die Texte liegen von Anfang an getrennt vom Code **[Design]**.

### 8.5 Rolle der KI [in den Entwürfen bestätigt]

| Rolle | Was sie tut | Wann | Wer entscheidet |
| --- | --- | --- | --- |
| Antworten | Fragen, Fehleranalyse, Brainstorming mit Quellen; kennt die aktuelle Seite | wenn jemand fragt | Mensch bewertet |
| Übersetzen | Erklärt Changelog-Einträge in Fachsprache, sichtbar als „KI“ markiert | beim ersten Öffnen, danach gespeichert | Original bleibt immer sichtbar |
| Prüfen | Sucht Drift und erstellt Befunde mit Belegen | automatisch nach Änderungen | Mensch bearbeitet den Befund |
| Entwerfen | Schreibt Entwürfe für Vault-Notizen | auf Anfrage | Mensch reicht ein, Mensch gibt in GitLab frei |

**Die KI darf nie:** in Projekt-Repos schreiben, selbst pushen oder mergen, Befunde akzeptieren oder Inhalte außerhalb der GitLab-Rechte der Person sehen. Sie setzt `BEHOBEN` auch nicht selbst; das macht die Prüflogik des Systems anhand der erneuten Prüfung.

**Übersetzungen speichern [Design]:** Eine Übersetzung wird je Inhalts-Hash und Prompt-Version einmal erzeugt und für alle wiederverwendet. Sichtbar ist sie nur für Personen, die auch die Quelle lesen dürfen. Dafür kommt die Tabelle `ai_translation` hinzu.

### 8.6 API (Auszug)

| Methode und Pfad | Zweck |
| --- | --- |
| `POST /api/session`, `GET /api/session`, `DELETE /api/session` | Anmelden, Status, Abmelden |
| `GET /oauth2/authorization/oidc` | Anmeldung über Entra ID, falls eingerichtet |
| `GET /api/auth-options` | Welche Anmeldewege die Login-Seite zeigt |
| `POST /api/account/activate` | Passwort über Einmal-Link setzen |
| `PUT /api/account/password` | Passwort ändern |
| `GET`, `PUT`, `DELETE /api/gitlab-connection` | PAT-Status, eintragen und prüfen, entfernen |
| `GET`, `PATCH /api/onboarding` | Fortschritt und Einstellungen |
| `GET`, `POST`, `PATCH /api/admin/users`, `POST /api/admin/users/{id}/reset-link` | Benutzerverwaltung |
| `GET /api/changes?project=&from=&to=&stage=` | Zeitachse |
| `GET /api/projects`, `GET /api/projects/{id}/go-live` | Projekte, Go-live-Sicht |
| `GET /api/documents?source=&path=&ref=` | Dokument mit Aktualität. `ref` ist `live` (Standard) oder `develop`; die Oberfläche bietet dafür einen Umschalter |
| `GET /api/vault/tree`, `GET /api/vault/backlinks?path=` | Vault-Navigation |
| `GET /api/search?q=` | Suche |
| `GET /api/findings`, `PATCH /api/findings/{id}` | Befunde lesen und Status ändern |
| `POST /api/chats`, `POST /api/chats/{id}/messages` | Chat; Antwort als SSE |
| `POST /api/proposals`, `GET /api/proposals` | Vorschlag einstellen, MRs und Branches anzeigen |
| `POST /api/findings/{id}/feedback`, `POST /api/chats/{id}/messages/{mid}/feedback` | Rückmeldung |
| `GET /api/knowledge-gaps`, `DELETE /api/knowledge-gaps/{id}` | Wissenslücken lesen und verwerfen |
| `GET /api/status` | Betriebszustand |
| `POST /hooks/gitlab` | Webhook, per Secret geschützt |
| `GET /actuator/health` | Health-Check, nur intern |

### 8.7 Betrieb

- Docker Compose mit App und PostgreSQL. Lokale Klone liegen in einem Volume und sind aus Git jederzeit neu aufbaubar.
- Partial Clone (`--filter=blob:none`) mit Sparse Checkout auf die konfigurierten Doku-Pfade, damit kein Quellcode auf der Platte landet **[Design]**.
- Das System muss für die Webhooks aus GitLab erreichbar sein und läuft hinter TLS.
- Backup: PostgreSQL. Inhalt lässt sich aus Git neu aufbauen; Befund-Status, Chats und Verschlüsselungsschlüssel nicht.
- Metriken und strukturierte Logs ohne Inhalte und Tokens. Zur Beobachtung: Sync-Dauer, Fehler, verworfene Drift-Befunde, KI-Kosten und Laufzeit.

---

## 9. Sicherheit: die wichtigsten Risiken

| Risiko | Gegenmaßnahme |
| --- | --- |
| KI gibt fremde Inhalte preis | Filter vor der Suche, `AccessScope` als Pflichtparameter, Tests pro Lesefunktion |
| Prompt Injection über Notizen oder Doku | Quelltexte gelten als Daten; die KI hat keine Schreibwerkzeuge; Pushes nur durch menschliche Bestätigung; Ausgabe wird bereinigt |
| PAT-Diebstahl | Verschlüsselung, Scopes klein halten, Rotation, keine Ausgabe, regelmäßige Prüfung bei GitLab, Löschen nach 90 Tagen ohne Anmeldung |
| Fremder PAT am eigenen Konto | Abgleich der E-Mail, jedes GitLab-Konto gehört zu höchstens einem Konto |
| Passwort-Angriffe | Argon2id, Sperre nach Fehlversuchen, Begrenzung je IP, keine Auskunft über Adressen |
| Geklautes Konto öffnet gespeicherten PAT | Kurze Sessions, Protokoll, Mehrfaktor über Entra ID; eigene Konten haben in Version 1 keinen zweiten Faktor |
| Administrator erweitert seine Rechte | Die Rolle gibt keinen Zugriff auf Inhalte oder fremde PATs; die Sichtbarkeit bleibt an GitLab gebunden |
| Gefälschter Webhook | Secret-Prüfung; der Webhook löst nur einen Sync aus und vertraut seinem Inhalt nicht |
| Unbeabsichtigtes Schreiben in Projekte | Drei Schichten aus Abschnitt 7.6 |
| Secrets im Vault oder in der Doku gehen an die KI | Secret-Scan bei der Indizierung; Treffer werden maskiert und auf der Statusseite gemeldet |
| Pfad-Tricks bei Vorschlägen | Pfade normalisieren und auf das Vault begrenzen; `.obsidian/`, `.git/` und CI-Dateien sind gesperrt |
| Hohe KI-Kosten | Inhalts-Hash, Zusammenfassen von Pushes, Tageslimit |
| Benachrichtigung verrät Inhalte | Nur Projekt, Art und Link; Webhook-URLs nur aus Umgebungsvariablen und nie im Log |
| Wissenslücke verrät, wer was gefragt hat | Keine Person gespeichert, Secrets maskiert, nur für Vault-Leser sichtbar |

---

## 10. Clean-Code-Regeln

Verbindlich, möglichst automatisch geprüft:

- **Abhängigkeiten zeigen nach innen:** Die Domäne kennt weder Spring noch JPA, GitLab oder KI. Geprüft durch ArchUnit und Spring Modulith.
- **Ein Use Case, eine Klasse, eine öffentliche Methode.** Controller und Job-Handler enthalten keine Fachlogik.
- **Sprache der Domäne:** Namen wie `DriftFinding`, `LiveStage` und `AccessScope` werden im Code, in der API und in der Oberfläche einheitlich verwendet. Ein `CONTEXT.md` hält sie fest.
- **Unmögliche Zustände verhindern:** Records und Sealed Types statt Strings und Null; `AccessScope` lässt sich nur über die Prüfung erzeugen.
- **Keine Abkürzungen über Module:** Module sprechen über veröffentlichte Schnittstellen oder Events.
- **Fehler:** Einheitlich als RFC 9457 Problem Details, ohne interne Details; eigene Fehlerarten für GitLab nicht erreichbar, PAT abgelaufen, KI nicht verfügbar.
- **Prompts als Artefakte:** Versionierte Dateien, keine Strings im Code.
- **Frontend:** Serverdaten nur über TanStack Query; Komponenten ohne Geschäftslogik; keine Feature-Importe quer durcheinander.
- **Qualität im Build:** Formatierung, Linting, Typprüfung und Tests in der CI. Conventional Commits, kleine MRs.

### Teststrategie

| Ebene | Was | Werkzeug |
| --- | --- | --- |
| Domäne und Use Cases | Regeln, Statuswechsel, Fingerabdruck, Live-Status | JUnit, Fakes für Ports |
| Parser | Obsidian und Changelog mit realistischen Beispieldateien | JUnit |
| Adapter | SQL mit Filter, Git-Befehle auf echten Test-Repos | Testcontainers, lokales Git |
| Extern | GitLab und KI | WireMock, ein fester Fake für KI |
| Sicherheit | Jede Leseoperation mit fremdem Projekt; Push-Versuch auf Projekt-Repo | Integrationstests |
| KI-Qualität | Feste Sammlung aus Drift-Beispielen und Fragen, gemessen an Treffern und Fehlalarmen; läuft separat und nicht in jedem Build | Eval-Suite |
| Frontend | Komponenten und Hauptabläufe | Vitest, Playwright |

---

### Qualität und Robustheit [Vorgabe: muss ordentlich und fehlerfrei laufen; Werte: Design]

Keine Software lässt sich als völlig fehlerfrei beweisen. Deshalb gilt: Fehler werden durch verbindliche Prüfungen abgefangen, und wenn doch etwas ausfällt, bleibt das System bedienbar und verliert keine Daten.

**Harte Prüfungen, die jeden Merge blockieren:**

| Prüfung | Grenze |
| --- | --- |
| Alle Tests im Backend und Frontend | 100 % grün, ohne automatische Wiederholung instabiler Tests |
| Testabdeckung `domain` und `application` | mindestens 85 % Zeilen |
| Mutationstests für `identity`, `drift.domain`, `proposals` | mindestens 80 % |
| Statische Analyse | keine Fehler; Java mit Error Prone und NullAway, TypeScript `strict` mit ESLint |
| Abhängigkeiten und Container-Image | keine bekannte Lücke mit Schwere hoch oder kritisch |
| Datenbank-Migrationen | laufen auf leerer Datenbank und vom vorherigen Stand |
| Barrierefreiheit der Hauptseiten | keine schweren Befunde in axe |
| End-to-End-Tests | alle Hauptabläufe grün |
| Review | ein unabhängiger Reviewer je Task und einer über den ganzen Branch |

**Verhalten bei Fehlern:**

- **Zeitlimits:** GitLab 10 Sekunden, Embeddings 60 Sekunden, Chat 120 Sekunden. Kein externer Aufruf ohne Zeitlimit.
- **Wiederholungen:** Nur bei lesenden oder idempotenten Aufrufen, mit Backoff. Fällt ein Dienst wiederholt aus, pausieren weitere Aufrufe kurz (Circuit Breaker).
- **Teilausfall:** Ohne KI bleiben Doku, Zeitachse, Befunde und Volltextsuche nutzbar. Ohne GitLab bleibt der letzte Stand lesbar, solange die Rechteprüfung aus Abschnitt 4 gilt.
- **Neustart:** Laufende Anfragen und Jobs werden sauber beendet. Kein bestätigter Schreibvorgang geht verloren, und jeder Job ist wiederholbar.
- **Gleichzeitigkeit:** Statuswechsel an Befunden nutzen eine Versionsprüfung. Wer einen veralteten Stand ändern will, bekommt eine klare Meldung.
- **Grenzen:** Dateien über 2 MB werden nicht indiziert und auf der Statusseite genannt. Listen sind seitenweise. Je Person höchstens 30 Chat-Nachrichten pro Minute.
- **Nachvollziehbarkeit:** Jede Anfrage und jeder Job hat eine Korrelations-ID in Logs und Fehlermeldungen. Der Person wird nur die ID gezeigt, nie interne Details.
- **Oberfläche:** Jede Seite hat Lade-, Leer- und Fehlerzustände. Ein Fehler in einem Bereich reißt nicht die ganze Seite mit.

**Leistungsziele bei 5.000 Notizen, 50 Projekten und 100 gleichzeitigen Personen:**

| Vorgang | Ziel (95 % der Fälle) |
| --- | --- |
| Seiten und Listen | unter 500 ms |
| Suche | unter 1 Sekunde |
| Erste Reaktion im Chat (Arbeitsschritt) | unter 1 Sekunde |
| Geänderte Notiz nach Webhook sichtbar | unter 60 Sekunden, ohne Wartezeit auf die KI |

**Probeläufe vor der Abnahme:** Lasttest mit den Zielen oben, Dauerlauf über 2 Stunden ohne wachsenden Speicher oder Fehler, Ausfalltests für GitLab, KI und Datenbank sowie ein Neustart mitten im Sync und ein geprüftes Wiederherstellen aus dem Backup.

---

## 11. Umsetzung in Schritten [Design]

Jeder Schritt ist einzeln nutzbar. Die Reihenfolge folgt dem primären Ziel: Änderungen und Drift kommen vor dem Chat.

| Schritt | Inhalt | Nutzen danach |
| --- | --- | --- |
| 1. Fundament | Konfiguration, Konten, Anmeldung, Onboarding, PAT, `AccessScope`, Sync, Parser, Doku- und Vault-Anzeige, Statusseite | Alle Doku an einer Stelle, mit richtigen Rechten |
| 2. Änderungen | Zeitachse, Changelog-Parser, Live-Status, Go-live-Sicht, `DOKU_NICHT_GEPFLEGT` | Man sieht, wann sich was geändert hat und was noch nicht live ist |
| 3. Drift | Suche und Embeddings, KI-Port, Prüfung, Befunde, Eval-Suite | Primäres Ziel erreicht |
| 4. KI-Assistent | Seitenkontext, Fragen, Fehleranalyse, Brainstorming, Zitate, Arbeitsschritte, Übersetzen | Zweites Ziel erreicht |
| 5. Vorschläge | Editor, Secret-Scan, Branch und MR, MR-Anzeige | Der Kreislauf ist geschlossen |
| 6. Verantwortung und Rückkanal | Verantwortliche, Benachrichtigungen, Wissenslücken, Rückmeldung, optional Entra ID | Befunde erreichen die richtigen Personen, Qualität wird messbar |
| 7. Robustheit und Abnahme | Ausfall-, Last- und Dauerläufe, Backup-Probe, Container, Betriebsanleitung | Betriebsbereit und unter Last geprüft |

Die harten Prüfungen aus „Qualität und Robustheit“ gelten ab Schritt 1 für jeden Merge.

---

## 12. Mögliche Verbesserungen nach Version 1

**Als Nächstes:**

- **Zeitreise:** Stand von Vault und Changelog zu einem Datum anzeigen und abfragen. Git hat die Historie schon, es fehlt vor allem die Oberfläche.
- **Prüfschritt in der Pipeline:** Ein Lese-Endpunkt `GET /api/projects/{id}/readiness`, den das Projekt in der eigenen CI abfragt. Das System bleibt read-only, jedes Team entscheidet selbst, ob es warnen oder blockieren will.
- **MCP-Schnittstelle:** Suchen und Lesen für Coding-Agenten, mit Rechten nach PAT.
- **Release-Zusammenfassungen:** Über die Übersetzung einzelner Einträge hinaus fasst die KI einen ganzen Go-live mit den zugehörigen Notizen zu Hinweisen fürs Team zusammen.

**Mittlerer Nutzen:**

- **Zweiter Faktor für eigene Konten:** Eine Authenticator-App als Option. Wer Entra ID nutzt, hat das schon.
- **Passwort selbst zurücksetzen:** Per E-Mail, wenn ein Versand eingerichtet ist.
- **GitLab-OAuth statt PAT:** Das nimmt Nicht-Entwicklern die größte Einstiegshürde. Entscheidung erst nach ersten Erfahrungen mit dem PAT.
- **Kostenübersicht:** KI-Kosten je Funktion und Projekt.
- **Geführter Einstieg:** Lernpfad für neue Kollegen, zugeschnitten auf ihre Rechte.
- **Pflegehinweise fürs Vault:** Tote Links, verwaiste Notizen, lange nicht geänderte Inhalte.
- **Geteilte Chats:** Mit Rechteprüfung auf den Empfänger.
- **Fehlerwissen:** Gelöste Fehleranalysen als eigener Notiztyp, der bei ähnlichen Fragen auffindbar ist.
- **Konfiguration in der Oberfläche:** Projekte hinzufügen, mit Git-Commit in das Konfigurations-Repo.

**Später prüfen:**

- Anhänge wie PDFs indizieren
- Weitere Git-Anbieter
- Commit-Nachrichten und MR-Titel als zusätzliche Quelle für den Drift-Abgleich

**Bewusst nicht:** Quellcode-Analyse, automatisches Blockieren von Go-lives und ein eigener Notiz-Editor als Ersatz für Obsidian.

---

## 13. Aus dem externen Code-Wiki übernommene Muster

Das externe Code-Wiki ist ein eigenes Programm und wird weder eingebunden noch geforkt. Übernommen werden nur diese Muster:

- Stand je Commit und sichtbarer Abstand zum aktuellen Stand
- Aussagen mit Quellenbeleg statt freier Behauptung
- Webhook plus nächtlicher Abgleich
- Letzter guter Stand bleibt bei einem Fehler sichtbar; Jobs im Status `running` werden beim Neustart als fehlgeschlagen markiert
- Suchen und dann gezielt Abschnitte lesen
- Secrets nur über den Variablennamen benennen, nie den Wert
- Unveränderte Inhalte verursachen keine KI-Kosten

**Bewusst anders:** Anmeldung im System selbst, Rechte aus GitLab, Wissen wird von Menschen geschrieben statt generiert, Spring Boot statt Node.

---

## 14. Dem Umsetzer überlassen

Build-Tool, konkrete Bibliotheksversionen, Feinschliff der visuellen Gestaltung auf Basis des Entwurfs, Tabellen-Details, Abschnittsgrößen und Suchschwellen (per Eval-Suite festlegen), Retry-Werte, Bibliothek für den Secret-Scan.
