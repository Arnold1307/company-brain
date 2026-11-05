package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.Role;
import dev.openbrain.identity.application.IdentityException;
import dev.openbrain.identity.application.Invitation;
import dev.openbrain.identity.application.InviteUser;
import java.io.PrintStream;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * {@code java -jar app.jar --create-admin=<email>} creates the first administrator and prints the one-time link on
 * the console (stdout, not the log: the log sanitizer removes {@code token=} values). Refuses an existing address.
 */
@Component("createAdminRunner")
class CreateAdminRunner implements ApplicationRunner {

    static final String OPTION = "create-admin";

    private final InviteUser inviteUser;

    CreateAdminRunner(InviteUser inviteUser) {
        this.inviteUser = inviteUser;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption(OPTION)) {
            return;
        }
        List<String> values = args.getOptionValues(OPTION);
        if (values == null || values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("Aufruf: --create-admin=<email>");
        }
        String email = values.getFirst().strip();
        Invitation invitation;
        try {
            invitation = inviteUser.invite(null, email, nameFrom(email), Role.ADMIN);
        } catch (IdentityException e) {
            throw new IllegalStateException(switch (e.code()) {
                case EMAIL_TAKEN -> "Ein Konto mit der E-Mail-Adresse " + email + " existiert bereits.";
                case EMAIL_INVALID -> "Keine gültige E-Mail-Adresse: " + email;
                default -> "Administrator konnte nicht angelegt werden: " + e.code();
            });
        }
        PrintStream console = System.out;
        console.println("Administrator " + invitation.user().email() + " angelegt.");
        console.println("Einmaliger Link zum Setzen des Passworts, 72 Stunden gültig:");
        console.println(invitation.link());
    }

    private static String nameFrom(String email) {
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email;
    }
}
