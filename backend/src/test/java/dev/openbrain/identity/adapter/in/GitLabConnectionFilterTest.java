package dev.openbrain.identity.adapter.in;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GitLabConnectionFilterTest {

    @Test
    void contentUnderApiNeedsAConnection() {
        assertThat(GitLabConnectionFilter.needsConnection("/api/changes")).isTrue();
        assertThat(GitLabConnectionFilter.needsConnection("/api/search")).isTrue();
        assertThat(GitLabConnectionFilter.needsConnection("/api/me/sources")).isTrue();
    }

    @Test
    void signInProfileConnectionOnboardingAndAdministrationStayOpen() {
        assertThat(GitLabConnectionFilter.needsConnection("/api/session")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/account/password")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/gitlab-connection")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/onboarding")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/admin/users/3")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/setup")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/setup/gitlab")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api/reviews/merge-request")).isFalse();
    }

    @Test
    void lookAlikePathsAreNotOpen() {
        assertThat(GitLabConnectionFilter.needsConnection("/api/sessions")).isTrue();
        assertThat(GitLabConnectionFilter.needsConnection("/api/onboarding-secrets")).isTrue();
        assertThat(GitLabConnectionFilter.needsConnection("/api/administration")).isTrue();
        assertThat(GitLabConnectionFilter.needsConnection("/api/setup-other")).isTrue();
    }

    @Test
    void pagesOutsideTheApiAreNotFiltered() {
        assertThat(GitLabConnectionFilter.needsConnection("/")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/assets/app.js")).isFalse();
        assertThat(GitLabConnectionFilter.needsConnection("/api")).isFalse();
    }
}
