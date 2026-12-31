# Open Brain: Domänenbegriffe

Einstieg: [README](README.md) · [INTRODUCTION](INTRODUCTION.md) ·
[Architekturübersicht](docs/overview.svg).

Diese Begriffe gelten einheitlich in Code, API und Oberfläche (Spec Abschnitte 4 und 7, Clean-Code-Regeln in Abschnitt 10). Neue Begriffe kommen hier zuerst hinein.

| Begriff | Bedeutung | Im Code |
| --- | --- | --- |
| **Konto** | Die Person im System: Anmeldung, Rolle, Fortschritt. Sagt, **wer** jemand ist. Eigene Benutzerdatenbank, optional Entra ID. | `identity`, `UserId` |
| **GitLab-Verbindung** | Der Personal Access Token (PAT) einer Person, verschlüsselt gespeichert und gegen GitLab geprüft. Sagt, **was** die Person sehen darf. Jedes GitLab-Konto gehört zu höchstens einem Konto. | `identity`, `gitlab_connection` |
| **Vault** | Das GitLab-Projekt mit den fachlichen Notizen. Hat nur den Branch `main`, der den gewünschten fachlichen Stand beschreibt. | `SourceKind.VAULT` |
| **Projekt** | Ein Code-Projekt in GitLab mit `developBranch`, `liveBranch`, Changelog, README und Doku. | `SourceKind.PROJECT`, `ProjectSource` |
| **Quelle** | Vault oder Projekt, das der Katalog kennt und das gelesen und indiziert wird. | `SourceId`, `SourceRef` |
| **Stand** | Ein bestimmter, aktiver Zustand einer Quelle an einem Ref (`main`, `develop`, `live`) und Commit. Der letzte gute Stand bleibt aktiv, wenn ein Sync fehlschlägt. | `source_snapshot`, `RefKind`, `CommitSha` |
| **Befund** | Von der Drift-Prüfung gefundener Widerspruch oder eine Lücke zwischen Vault und Projekt, mit wörtlichen Zitaten als Beleg. Ohne prüfbares Zitat wird er verworfen. | `DriftFinding` |
| **Prüfzustand** | Ob die letzte Prüfung eines Befunds den Vault wirklich durchsuchen konnte. `GEPRUEFT`: die Prüfung hat gesucht und entschieden. `NICHT_PRUEFBAR`: nichts war durchsuchbar (Projekt oder Vault nicht mehr konfiguriert). Der Befund bleibt dann offen und wird nicht als behoben gewertet. Unabhängig vom Status. | `FindingCheckState`, `drift_finding.check_state` |
| **Dateiprämisse** | Eine von einer Person festgelegte Annahme, dass ein bestimmter Repository-Pfad an einem Ref existiert. `HOLDS`: im erfolgreichen Stand vorhanden; `BROKEN`: zuvor vorhanden, jetzt sicher abwesend; `DORMANT`: noch nie vorhanden; `UNCHECKABLE`: kein aktueller erfolgreicher Stand. Ein fehlgeschlagener Sync beweist keine Abwesenheit. | `FilePremise`, `FilePremiseState`, `file_premise` |
| **Merge-Request-Prüfung** | Prüfung eines Diffs gegen gefundene Spezifikationen und Fachnotizen. `ok` nur, wenn Wissen gefunden wurde und kein belegtes Konfliktzitat vorliegt. Der Dienst-Token steht im Header `X-Company-Brain-Token`. | `review`, `ReviewMergeRequest` |
| **Vorschlag** | Ein Änderungsvorschlag fürs Vault. Geht immer über Branch und Merge Request (MR) und wird von einer Person freigegeben. | `proposals` |
| **Go-live** | Der Moment, in dem eine Änderung im `liveBranch` ankommt. Das System warnt davor, entscheidet aber nicht. | `changes`, `LiveStage` |
| **Live-Status** | Ob ein Eintrag **noch nicht live** ist (steht im `developBranch`, nicht im `liveBranch`) oder **live seit** einem Datum. Verglichen wird der Dateiinhalt, nicht die Commit-Historie. | `LiveStage` |
| **AccessScope** | Nachweis der Leseberechtigung. Kann nur die Rechteprüfung erzeugen und ist Pflichtparameter jeder Leseoperation. Der Filter sitzt in der SQL-Abfrage. | `identity.AccessScope` |
| **Einstellung** | Betriebskonfiguration (GitLab-URL, PAT, Webhook-Secret, KI-Endpunkt und -Modelle). Steht in der Datenbank (`app_setting`) oder kommt aus Umgebungsvariablen (ENV gewinnt). | `settings`, `Setting`, `Settings` |
| **Einrichtung** | Geführte Ersteinrichtung im Browser (Admin-Konto, GitLab-PAT, Quellenwahl, KI-Test), solange Pflichteinstellungen fehlen. Nach Admin-Anlage bleibt `/api/setup` erreichbar und fordert bei Reload ohne Sitzung explizit den Setup-Code (`adminAuthenticated`). | `setup`, `SetupState` |
| **Doku-Lauf** | Erzeugung von technischer Projektdokumentation (`SPEC`, `TECH_DOCS`, `CHANGE_EXPLAINER`) direkt aus Code-Repositories mit Diff-Ansicht, ZIP-Export und Vault-MR-Vorschlag ohne Überschreiben manueller Notizen (`generated: true`). | `docgen`, `DocRun`, `RunDocGeneration` |
| **Wiki-Ref** | Commit-genaue Referenz auf eine Code-Wiki-Seite inkl. optionalem Anker und Commit-SHA (`[project/]wiki/<seite>.md[#anker][@sha]`). | `wiki`, `WikiRef` |
| **Kontext-Zirkel** | Persönliche, gespeicherte Zusammenstellung aus Freitext, Elementen (Skill, Hook, MCP, Prompt, Daten, RAG) und Verweisen eines Kontos; Sichtbarkeit privat oder geteilt. Enthält nie Zugangsdaten. | `context`, `CircleService`, `CircleView` |
| **Ad-hoc-Upload** | Vom Konto hochgeladene Datei (Text, Markdown, JSON oder PDF mit Text-Extraktion über Apache PDFBox; Secret-Maskierung und PostgreSQL-Volltext-Chunks in `upload_chunk`), nutzbar als Chat-Anhang und in der Upload-Suche (nur eigenes Konto). | `context`, `UploadService`, `UploadChunker`, `PdfBoxTextExtractor` |
| **Context-Ring** | Sichtbare Anzeige des Kontextbudgets im Chat. | `frontend/src/features/chat/ContextRing.tsx` |
| **Agent** | Gespeicherter Ablauf eines Kontos aus Schritten (`ASK`: Frage an die Wissensbasis unter dem `AccessScope` des Kontos). Auslöser manuell, per Cron-Zeitplan oder über einen HMAC-SHA256-signierten Webhook (`POST /hooks/agents/{token}`, `X-Agent-Signature-256`, Secret-Rotation und Rate-Limit). | `agent`, `AgentService`, `AgentWebhookController`, `RunAgentExecution` |
| **MCP-Token** | Persönlicher, verschlüsselt gespeicherter Token für einen externen MCP-Server eines Kontos. | `mcpclient`, `McpTokenService` |

Weitere feste Wörter: **MR** steht für GitLab Merge Request (nicht „Pull Request“). **Drift** bezeichnet das Auseinanderlaufen von Doku und Code.
