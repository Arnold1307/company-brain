package dev.openbrain.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressTest {

    private static MockHttpServletRequest from(String remote, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        request.addHeader("X-Forwarded-For", forwardedFor);
        return request;
    }

    @Test
    void forwardedForIsIgnoredWithoutTrustedProxies() {
        assertThat(new ClientAddress(List.of()).of(from("10.0.0.1", "203.0.113.9"))).isEqualTo("10.0.0.1");
    }

    @Test
    void forwardedForFromAnUntrustedPeerIsIgnored() {
        assertThat(new ClientAddress(List.of("10.0.0.2")).of(from("10.0.0.1", "203.0.113.9"))).isEqualTo("10.0.0.1");
    }

    @Test
    void trustedProxyGivesTheRightmostUntrustedHop() {
        var address = new ClientAddress(List.of("10.0.0.1", "10.0.0.5"));

        // the client may prepend anything; only what the trusted proxies appended counts
        assertThat(address.of(from("10.0.0.1", "1.1.1.1, 203.0.113.9, 10.0.0.5"))).isEqualTo("203.0.113.9");
    }

    @Test
    void trustedRangesCoverAProxyWithAChangingAddress() {
        var address = new ClientAddress(List.of("172.16.0.0/12", "fd00::/8"));

        assertThat(address.of(from("172.20.0.3", "203.0.113.9"))).isEqualTo("203.0.113.9");
        assertThat(address.of(from("fd12::3", "203.0.113.9"))).isEqualTo("203.0.113.9");
        assertThat(address.of(from("172.32.0.3", "203.0.113.9"))).isEqualTo("172.32.0.3");
    }

    @Test
    void hopThatIsNoAddressIsNotTrusted() {
        assertThat(new ClientAddress(List.of("10.0.0.1")).of(from("10.0.0.1", "203.0.113.9, unknown")))
                .isEqualTo("unknown");
    }

    @Test
    void invalidProxyEntryIsRefused() {
        assertThatThrownBy(() -> new ClientAddress(List.of("10.0.0.0/99"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trustedProxyWithoutUsableHeaderGivesThePeer() {
        var address = new ClientAddress(List.of("10.0.0.1", " "));

        assertThat(address.of(from("10.0.0.1", " , "))).isEqualTo("10.0.0.1");
        assertThat(address.of(new MockHttpServletRequest() {
            {
                setRemoteAddr("10.0.0.1");
            }
        })).isEqualTo("10.0.0.1");
    }
}
