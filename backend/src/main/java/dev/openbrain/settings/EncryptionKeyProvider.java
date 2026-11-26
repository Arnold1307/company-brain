package dev.openbrain.settings;

import dev.openbrain.catalog.EnvSource;
import dev.openbrain.platform.TokenCipher;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves the AES-256 {@link TokenCipher} in priority order: {@code ENCRYPTION_KEY} (Base64, 32 bytes), legacy
 * {@code OPEN_BRAIN_TOKEN_KEYS}, or a generated key stored in {@code <data-dir>/encryption.key}.
 */
public final class EncryptionKeyProvider {

    public static final String ENV_ENCRYPTION_KEY = "ENCRYPTION_KEY";

    private static final String DEFAULT_KEY_ID = "k1";
    private static final String KEY_FILE_NAME = "encryption.key";
    private static final int KEY_BYTES = 32;
    private static final Logger log = LoggerFactory.getLogger(EncryptionKeyProvider.class);

    private final EnvSource env;
    private final Path dataDir;
    private final boolean requireEnvKey;
    private final SecureRandom random = new SecureRandom();
    private final Set<String> warnedLegacy = ConcurrentHashMap.newKeySet();
    private volatile @Nullable TokenCipher cached;

    public EncryptionKeyProvider(EnvSource env, Path dataDir) {
        this(env, dataDir, false);
    }

    public EncryptionKeyProvider(EnvSource env, Path dataDir, boolean requireEnvKey) {
        this.env = env;
        this.dataDir = dataDir;
        this.requireEnvKey = requireEnvKey;
    }

    public TokenCipher cipher() {
        TokenCipher existing = cached;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = cached;
            if (existing != null) {
                return existing;
            }
            TokenCipher resolved = resolve();
            cached = resolved;
            return resolved;
        }
    }

    private TokenCipher resolve() {
        Map<String, String> vars = env.variables();
        String directKey = vars.get(ENV_ENCRYPTION_KEY);
        if (directKey != null && !directKey.isBlank()) {
            return fromBase64(directKey.strip(), "Environment variable " + ENV_ENCRYPTION_KEY);
        }
        String legacySpec = vars.get(TokenCipher.ENV_VAR);
        if (legacySpec != null && !legacySpec.isBlank()) {
            if (warnedLegacy.add(TokenCipher.ENV_VAR)) {
                log.warn(
                        "Umgebungsvariable {} ist veraltet, bitte {} verwenden",
                        TokenCipher.ENV_VAR,
                        ENV_ENCRYPTION_KEY);
            }
            return TokenCipher.fromEnvironment(vars);
        }
        if (requireEnvKey) {
            throw new IllegalStateException(
                    "Produktionsbetrieb erfordert " + ENV_ENCRYPTION_KEY + " (Base64, 32 Byte); lokale Schlüsseldatei ist im prod-Profil deaktiviert.");
        }
        return loadOrCreateKeyFile();
    }

    private TokenCipher loadOrCreateKeyFile() {
        Path keyFile = dataDir.resolve(KEY_FILE_NAME);
        try {
            if (Files.exists(keyFile)) {
                return fromBase64(Files.readString(keyFile, StandardCharsets.UTF_8).strip(), "Key file " + keyFile);
            }
            Files.createDirectories(dataDir);
            byte[] raw = new byte[KEY_BYTES];
            random.nextBytes(raw);
            String encoded = Base64.getEncoder().encodeToString(raw);
            try {
                Files.writeString(keyFile, encoded, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                restrictPermissions(keyFile);
                return TokenCipher.fromKey(DEFAULT_KEY_ID, raw);
            } catch (FileAlreadyExistsException concurrentCreate) {
                return fromBase64(Files.readString(keyFile, StandardCharsets.UTF_8).strip(), "Key file " + keyFile);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not initialize encryption key file at " + keyFile, e);
        }
    }

    private static void restrictPermissions(Path keyFile) throws IOException {
        PosixFileAttributeView view = Files.getFileAttributeView(keyFile, PosixFileAttributeView.class);
        if (view != null) {
            view.setPermissions(PosixFilePermissions.fromString("rw-------"));
        }
    }

    private static TokenCipher fromBase64(String encoded, String origin) {
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(origin + " is invalid: expected valid Base64 of 32 bytes");
        }
        if (raw.length != KEY_BYTES) {
            throw new IllegalStateException(origin + " is invalid: must be 32 bytes (AES-256)");
        }
        return TokenCipher.fromKey(DEFAULT_KEY_ID, raw);
    }
}
