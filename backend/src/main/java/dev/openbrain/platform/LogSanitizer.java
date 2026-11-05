package dev.openbrain.platform;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;
import java.util.regex.Pattern;

/** Removes credentials from log messages. Hooked into Logback as the message converter (logback-spring.xml). */
public final class LogSanitizer {

    private static final Pattern URL_CREDENTIALS = Pattern.compile("(?<=://)[^/\\s:@]+:[^/\\s@]+(?=@)");
    /** One-time links ({@code /konto-einrichten?token=...}) are credentials until used. */
    private static final Pattern LINK_TOKEN = Pattern.compile("(?i)(?<=\\btoken=)[^&\\s\"'<>]+");
    private static final SecretScanner SCANNER = new SecretScanner();

    private LogSanitizer() {}

    public static String clean(@Nullable String message) {
        if (message == null) {
            return "";
        }
        String withoutUrlCredentials = URL_CREDENTIALS.matcher(message).replaceAll(SecretScanner.REDACTED);
        String withoutLinkTokens = LINK_TOKEN.matcher(withoutUrlCredentials).replaceAll(SecretScanner.REDACTED);
        return SCANNER.mask(withoutLinkTokens);
    }

    /** Logback converter for the message words {@code m}, {@code msg} and {@code message}. */
    public static final class Converter extends MessageConverter {
        @Override
        public String convert(ILoggingEvent event) {
            return clean(super.convert(event));
        }
    }

    /** Logback converter for exceptions ({@code %wEx}): messages and stack traces can carry clone URLs with tokens. */
    public static final class ThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {
        @Override
        protected String throwableProxyToString(IThrowableProxy proxy) {
            return clean(super.throwableProxyToString(proxy));
        }
    }
}
