package dev.openbrain.identity;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.ActivateAccount;
import dev.openbrain.identity.application.AssignGitLabUsername;
import dev.openbrain.identity.application.ChangePassword;
import dev.openbrain.identity.application.ConnectGitLab;
import dev.openbrain.identity.application.DisconnectGitLab;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.IssueResetLink;
import dev.openbrain.identity.application.ListUsers;
import dev.openbrain.identity.application.PurgeInactivePats;
import dev.openbrain.identity.application.PersonalMcpTokens;
import dev.openbrain.identity.application.ResumeSession;
import dev.openbrain.identity.application.SetAccountStatus;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.UpdateOnboarding;
import dev.openbrain.identity.application.SignIn;
import dev.openbrain.identity.application.SignOut;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository;
import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.identity.application.port.UserSettingsRepository;
import dev.openbrain.identity.domain.AttemptLimit;
import dev.openbrain.identity.domain.PasswordPolicy;
import dev.openbrain.platform.TokenCipher;
import dev.openbrain.settings.EncryptionKeyProvider;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionOperations;

/** Wires the identity use cases. Sign-in attempts are limited to 20 per minute and client address. */
@Configuration(proxyBeanMethods = false)
class IdentityConfig {

    static final int ATTEMPTS_PER_ADDRESS = 20;
    static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(1);

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final Clock clock;
    private final TransactionOperations tx;
    private final String publicUrl;

    IdentityConfig(
            AccountRepository accounts,
            AuthEventLog log,
            Clock clock,
            TransactionOperations tx,
            @Value("${open-brain.public-url:}") String publicUrl) {
        this.accounts = accounts;
        this.log = log;
        this.clock = clock;
        this.tx = tx;
        this.publicUrl = publicUrl;
    }

    @Bean
    PasswordPolicy passwordPolicy() {
        return PasswordPolicy.withBundledList();
    }

    @Bean
    SignIn signIn(PasswordHasher hasher, CatalogHolder catalogHolder) {
        return new SignIn(
                accounts,
                log,
                hasher,
                new AttemptLimit(ATTEMPTS_PER_ADDRESS, ATTEMPT_WINDOW),
                catalogHolder,
                clock,
                tx);
    }

    @Bean
    SignOut signOut() {
        return new SignOut(log);
    }

    @Bean
    ResumeSession resumeSession() {
        return new ResumeSession(accounts, clock);
    }

    @Bean
    PersonalMcpTokens personalMcpTokens(PersonalMcpTokenRepository tokens) {
        return new PersonalMcpTokens(tokens, accounts, clock);
    }

    @Bean
    InviteUser inviteUser() {
        return new InviteUser(accounts, log, publicUrl, clock, tx);
    }

    @Bean
    IssueResetLink issueResetLink() {
        return new IssueResetLink(accounts, log, publicUrl, clock, tx);
    }

    @Bean
    ActivateAccount activateAccount(PasswordHasher hasher, PasswordPolicy policy, CatalogHolder catalogHolder) {
        return new ActivateAccount(accounts, log, hasher, policy, catalogHolder, clock, tx);
    }

    @Bean
    dev.openbrain.identity.application.CreateFirstAdmin createFirstAdmin(PasswordHasher hasher, PasswordPolicy policy) {
        return new dev.openbrain.identity.application.CreateFirstAdmin(accounts, log, hasher, policy, clock, tx);
    }

    @Bean
    ChangePassword changePassword(PasswordHasher hasher, PasswordPolicy policy, CatalogHolder catalogHolder) {
        return new ChangePassword(accounts, log, hasher, policy, catalogHolder, clock, tx);
    }

    @Bean
    SetAccountStatus setAccountStatus(ApplicationEventPublisher events, PersonalMcpTokenRepository tokens) {
        return new SetAccountStatus(accounts, log, events, clock, tx, tokens);
    }

    @Bean
    ListUsers listUsers() {
        return new ListUsers(accounts);
    }

    @Bean
    AssignGitLabUsername assignGitLabUsername(GitLabConnections connections) {
        return new AssignGitLabUsername(accounts, connections, log, clock, tx);
    }

    /** Keys for stored PATs via ENCRYPTION_KEY, OPEN_BRAIN_TOKEN_KEYS or {@code <data-dir>/encryption.key}. */
    @Bean
    TokenCipher tokenCipher(EncryptionKeyProvider keys) {
        return keys.cipher();
    }

    @Bean
    ConnectGitLab connectGitLab(PatGateway gitlab, GitLabConnections connections, TokenCipher cipher) {
        return new ConnectGitLab(gitlab, connections, cipher, log, clock, tx);
    }

    @Bean
    DisconnectGitLab disconnectGitLab(GitLabConnections connections) {
        return new DisconnectGitLab(connections, log, clock);
    }

    @Bean
    ShowGitLabConnection showGitLabConnection(GitLabConnections connections) {
        return new ShowGitLabConnection(connections, clock);
    }

    @Bean
    GitLabProposalAccess gitLabProposalAccess(ShowGitLabConnection connection) {
        return user -> connection.show(user).canPropose();
    }

    @Bean
    UpdateOnboarding updateOnboarding(UserSettingsRepository settings, ShowGitLabConnection gitlab) {
        return new UpdateOnboarding(settings, gitlab);
    }

    @Bean
    PurgeInactivePats purgeInactivePats(GitLabConnections connections) {
        return new PurgeInactivePats(connections, log, clock, tx);
    }

    @Bean
    PatVault patVault(GitLabConnections connections, TokenCipher cipher) {
        return new PatVault(connections, cipher, clock);
    }

    @Bean
    AccessScopeResolver accessScopeResolver(CatalogHolder catalogHolder, PatVault vault, PatGateway gitlab) {
        return new AccessScopeResolver(catalogHolder, vault, gitlab, clock);
    }
}
