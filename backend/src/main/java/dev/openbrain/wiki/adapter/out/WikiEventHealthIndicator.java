package dev.openbrain.wiki.adapter.out;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * WS-25 A-4 / T8: Health-Anzeige „sdlcEvents“ für wiki.updated. Ist company-mcp nicht konfiguriert, meldet
 * der Indikator DOWN mit den Namen der fehlenden Einstellungen. Der Zähler nicht zugestellter Ereignisse
 * steht als Detail dabei. Die Readiness-Probe bleibt davon unberührt.
 */
@Component("sdlcEvents")
class WikiEventHealthIndicator implements HealthIndicator {

    private final WikiEventHttpAdapter adapter;

    WikiEventHealthIndicator(WikiEventHttpAdapter adapter) {
        this.adapter = adapter;
    }

    @Override
    public Health health() {
        Health.Builder builder = adapter.configured()
                ? Health.up()
                : Health.down().withDetail("missing", adapter.missingSettings());
        return builder.withDetail("undelivered", adapter.undeliveredCount()).build();
    }
}
