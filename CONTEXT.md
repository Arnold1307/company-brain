# Open Brain: Domänenbegriffe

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
| **Vorschlag** | Ein Änderungsvorschlag fürs Vault. Geht immer über Branch und Merge Request (MR) und wird von einer Person freigegeben. | `proposals` |
| **Go-live** | Der Moment, in dem eine Änderung im `liveBranch` ankommt. Das System warnt davor, entscheidet aber nicht. | `changes`, `LiveStage` |
| **Live-Status** | Ob ein Eintrag **noch nicht live** ist (steht im `developBranch`, nicht im `liveBranch`) oder **live seit** einem Datum. Verglichen wird der Dateiinhalt, nicht die Commit-Historie. | `LiveStage` |
| **AccessScope** | Nachweis der Leseberechtigung. Kann nur die Rechteprüfung erzeugen und ist Pflichtparameter jeder Leseoperation. Der Filter sitzt in der SQL-Abfrage. | `identity.AccessScope` |
| **Einstellung** | Betriebskonfiguration (GitLab-URL, PAT, Webhook-Secret, KI-Endpunkt und -Modelle). Steht in der Datenbank (`app_setting`) oder kommt aus Umgebungsvariablen (ENV gewinnt). | `settings`, `Setting`, `Settings` |
| **Einrichtung** | Geführte Ersteinrichtung im Browser (Admin-Konto, GitLab-PAT, Quellenwahl, KI-Test), solange Pflichteinstellungen fehlen. | `setup`, `SetupState` |
| **Doku-Lauf** | Erzeugung von technischer Projektdokumentation direkt aus dem Code (Map-Reduce, inkrementelles Hashing, Diff gegen Vorlauf). | `docgen`, `DocRun` |
| **Wiki-Ref** | Commit-genaue Referenz auf eine Code-Wiki-Seite inkl. optionalem Anker und Commit-SHA (`[project/]openwiki/<seite>.md[#anker][@sha]`). | `wiki`, `WikiRef` |
| **Kontext-Zirkel** | Persönliche, gespeicherte Zusammenstellung aus Quellen, Dokumenten, Ad-hoc-Uploads, MCP-Ressourcen oder Freitext eines Kontos. | `context`, `ContextCircle` |
| **Ad-hoc-Upload** | Vom Konto hochgeladene Datei für Chat oder Zirkel; nach Secret-Maskierung geparst und als `adhoc_chunk` eingebettet. | `context`, `AdhocUpload` |
| **Context-Ring** | Sichtbare Aufteilung des verfügbaren Token-Budgets im Chat über System-Prompt, Zirkel, Uploads, Open-Brain-Suche, Websuche und Verlauf. | `chat`, `ContextRing` |
| **Agent** | Konfigurierbarer KI-Assistent eines Kontos mit System-Prompt, optionalem Kontext-Zirkel, Zeitplan oder Webhook unter dessen `AccessScope`. | `agent`, `Agent` |
| **MCP-Verbindung** | Registrierter externer MCP-Server (admin-seitig) bzw. persönlicher User-Token zur Nutzung fremder Tools/Ressourcen. | `mcp`, `mcpclient` |

Weitere feste Wörter: **MR** steht für GitLab Merge Request (nicht „Pull Request“). **Drift** bezeichnet das Auseinanderlaufen von Doku und Code.
