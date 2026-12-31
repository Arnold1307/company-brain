package dev.openbrain.identity.domain;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Password rules: at least {@value #MIN_LENGTH} characters, not a commonly used password. Length counts characters
 * after Unicode normalization (NFC), so umlauts count once however they were typed. A password is also rejected when
 * it is a common password with digits or symbols around it ({@code passwort12345}, {@code !Sommer2024}).
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 256;

    private static final String BUNDLED_LIST = "/common-passwords.txt";

    public enum Problem {
        TOO_SHORT,
        TOO_LONG,
        TOO_COMMON
    }

    public record Result(@Nullable Problem problem) {
        public boolean ok() {
            return problem == null;
        }
    }

    private final Set<String> common;

    public PasswordPolicy(Set<String> commonPasswords) {
        Set<String> lower = new HashSet<>();
        commonPasswords.forEach(p -> lower.add(normalize(p).toLowerCase(Locale.ROOT)));
        this.common = Set.copyOf(lower);
    }

    /** The policy with the list shipped in {@code common-passwords.txt}. */
    public static PasswordPolicy withBundledList() {
        try (InputStream in = PasswordPolicy.class.getResourceAsStream(BUNDLED_LIST)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + BUNDLED_LIST);
            }
            Set<String> entries = new HashSet<>();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String entry = line.strip();
                if (!entry.isEmpty() && !entry.startsWith("#")) {
                    entries.add(entry);
                }
            }
            return new PasswordPolicy(entries);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The form in which passwords are checked and hashed. */
    public static String normalize(String password) {
        return Normalizer.normalize(password, Normalizer.Form.NFC);
    }

    public Result check(String password) {
        String normalized = normalize(password);
        int length = normalized.codePointCount(0, normalized.length());
        if (length < MIN_LENGTH) {
            return new Result(Problem.TOO_SHORT);
        }
        if (length > MAX_LENGTH) {
            return new Result(Problem.TOO_LONG);
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (common.contains(lower) || common.contains(lettersCore(lower)) || isOneRepeatedCharacter(lower)) {
            return new Result(Problem.TOO_COMMON);
        }
        return new Result(null);
    }

    /** The password without leading and trailing digits and symbols. */
    private static String lettersCore(String password) {
        int start = 0;
        int end = password.length();
        while (start < end && !Character.isLetter(password.codePointAt(start))) {
            start += Character.charCount(password.codePointAt(start));
        }
        while (end > start && !Character.isLetter(password.codePointBefore(end))) {
            end -= Character.charCount(password.codePointBefore(end));
        }
        return password.substring(start, end);
    }

    private static boolean isOneRepeatedCharacter(String password) {
        return password.codePoints().distinct().count() == 1;
    }
}
