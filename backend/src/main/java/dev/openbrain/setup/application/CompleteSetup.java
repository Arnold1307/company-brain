package dev.openbrain.setup.application;

import dev.openbrain.catalog.StoredSource;
import dev.openbrain.catalog.application.SaveSources;
import dev.openbrain.catalog.application.SaveSources.ProjectInput;
import dev.openbrain.catalog.application.SaveSources.VaultInput;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.application.CreateFirstAdmin;
import dev.openbrain.setup.SetupCode;
import dev.openbrain.setup.application.SetupException.Code;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates the initial setup steps: verifies the setup code (or an existing administrator session), creates the
 * first administrator account, and saves sources.
 */
public class CompleteSetup {

    private final SetupCode setupCode;
    private final CreateFirstAdmin createFirstAdmin;
    private final SaveSources saveSources;

    public CompleteSetup(
            SetupCode setupCode, CreateFirstAdmin createFirstAdmin, SaveSources saveSources) {
        this.setupCode = setupCode;
        this.createFirstAdmin = createFirstAdmin;
        this.saveSources = saveSources;
    }

    public void verifyCode(@Nullable String candidate, String clientIp) {
        SetupCode.CheckResult result = setupCode.check(candidate, clientIp);
        if (result == SetupCode.CheckResult.LOCKED_OUT) {
            throw new SetupException(Code.TOO_MANY_ATTEMPTS, "Zu viele Fehlversuche. Bitte in 15 Minuten erneut versuchen.");
        }
        if (result != SetupCode.CheckResult.MATCHED) {
            throw new SetupException(Code.SETUP_CODE_INVALID, "Der Einrichtungscode ist ungültig.");
        }
    }

    public void verifyCodeOrAdmin(@Nullable String candidate, @Nullable CurrentUser user, String clientIp) {
        if (user != null && user.role() == Role.ADMIN) {
            return;
        }
        verifyCode(candidate, clientIp);
    }

    public CurrentUser createAdmin(
            @Nullable String candidateCode,
            String clientIp,
            String email,
            String name,
            String password) {
        verifyCode(candidateCode, clientIp);
        return createFirstAdmin
                .create(email, name, password)
                .orElseThrow(() -> new SetupException(Code.SETUP_DONE, "Ein Administrator-Konto existiert bereits."));
    }

    public void saveSources(@Nullable VaultInput vault, @Nullable List<ProjectInput> projects) {
        try {
            saveSources.save(vault, projects);
        } catch (IllegalArgumentException e) {
            throw new SetupException(Code.SOURCES_INVALID, e.getMessage() == null ? "Ungültige Quellenauswahl." : e.getMessage());
        }
    }

    public List<StoredSource> listActiveSources() {
        return saveSources.listActive();
    }
}
