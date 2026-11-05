package dev.openbrain.platform;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.regex.Pattern;

/** Removes credentials from log messages. Hooked into Logback as the message converter (logback-spring.xml). */
public final class LogSanitizer {

    private static final Pattern URL_CREDENTIALS = Pattern.compile("(?<=://)[^/\\s:@]+:[^/\\s@]+(?=@)");
    private static final SecretScanner SCANNER = new SecretScanner();

    private LogSanitizer() {}

    public static String clean(String message) {
        return SCANNER.mask(URL_CREDENTIALS.matcher(message).replaceAll(SecretScanner.REDACTED));
    }

    /** Logback converter for the message words {@code m}, {@code msg} and {@code message}. */
    public static final class Converter extends MessageConverter {
        @Override
        public String convert(ILoggingEvent event) {
            return clean(super.convert(event));
        }
    }
}
