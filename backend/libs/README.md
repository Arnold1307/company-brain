# Mitgelieferte Bibliothek: Rulewright

[`maven-repo/`](maven-repo/) enthält Rulewright 0.6.0
(`rulewright-annotations`, `rulewright-starter`, `rulewright-test`).
Durch die Kopie laufen lokaler Build, CI und Docker-Build ohne weitere Einrichtung.

Neue Version übernehmen: in Rulewright `mvn clean install` ausführen,
die vier Artefakte aus `~/.m2/repository/io/github/arnold1307/` hierher kopieren
und `rulewright.version` in der [`pom.xml`](../pom.xml) anpassen.
