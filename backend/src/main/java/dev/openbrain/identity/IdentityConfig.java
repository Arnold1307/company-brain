package dev.openbrain.identity;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.identity.application.ActivateAccount;
import dev.openbrain.identity.application.AssignGitLabUsername;
import dev.openbrain.identity.application.ChangePassword;
import dev.openbrain.identity.application.ConnectGitLab;
import dev.openbrain.identity.application.DisconnectGitLab;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.IssueResetLink;
import dev.openbrain.identity.application.ListUsers;
import dev.openbrain.identity.application.PurgeInactivePats;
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
import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.identity.application.port.UserSettingsRepository;
import dev.openbrain.identity.domain.AttemptLimit;
import dev.openbrain.identity.domain.PasswordPolicy;
import dev.openbrain.platform.TokenCipher;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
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
    SignIn signIn(PasswordHasher hasher, Catalog catalog) {
        return new SignIn(
                accounts,
                log,
                hasher,
                new AttemptLimit(ATTEMPTS_PER_ADDRESS, ATTEMPT_WINDOW),
                catalog.auth(),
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
    InviteUser inviteUser() {
        return new InviteUser(accounts, log, publicUrl, clock, tx);
    }

    @Bean
    IssueResetLink issueResetLink() {
        return new IssueResetLink(accounts, log, publicUrl, clock, tx);
    }

    @Bean
    ActivateAccount activateAccount(PasswordHasher hasher, PasswordPolicy policy, Catalog catalog) {
        return new ActivateAccount(accounts, log, hasher, policy, catalog.auth(), clock, tx);
    }

    @Bean
    ChangePassword changePassword(PasswordHasher hasher, PasswordPolicy policy, Catalog catalog) {
        return new ChangePassword(accounts, log, hasher, policy, catalog.auth(), clock, tx);
    }

    @Bean
    SetAccountStatus setAccountStatus(ApplicationEventPublisher events) {
        return new SetAccountStatus(accounts, log, events, clock, tx);
    }

    @Bean
    ListUsers listUsers() {
        return new ListUsers(accounts);
    }

    @Bean
    AssignGitLabUsername assignGitLabUsername(GitLabConnections connections) {
        return new AssignGitLabUsername(accounts, connections, log, clock, tx);
    }

    /** Keys for stored PATs from OPEN_BRAIN_TOKEN_KEYS; missing or invalid keys fail the application start. */
    @Bean
    TokenCipher tokenCipher(ObjectProvider<EnvSource> env) {
        return TokenCipher.fromEnvironment(env.getIfAvailable(() -> System::getenv).variables());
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
    AccessScopeResolver accessScopeResolver(Catalog catalog, PatVault vault, PatGateway gitlab) {
        return new AccessScopeResolver(catalog, vault, gitlab, clock);
    }
}
