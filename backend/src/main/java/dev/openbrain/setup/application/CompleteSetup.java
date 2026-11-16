package dev.openbrain.setup.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.application.CreateFirstAdmin;
import dev.openbrain.setup.SetupCode;
import dev.openbrain.setup.application.SetupException.Code;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates the initial setup steps: verifies the setup code (or an existing administrator session) and creates the
 * first administrator account.
 */
public class CompleteSetup {

    private final SetupCode setupCode;
    private final CreateFirstAdmin createFirstAdmin;

    public CompleteSetup(SetupCode setupCode, CreateFirstAdmin createFirstAdmin) {
        this.setupCode = setupCode;
        this.createFirstAdmin = createFirstAdmin;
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
}
