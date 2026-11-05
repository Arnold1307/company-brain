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

Weitere feste Wörter: **MR** steht für GitLab Merge Request (nicht „Pull Request“). **Drift** bezeichnet das Auseinanderlaufen von Doku und Code.
