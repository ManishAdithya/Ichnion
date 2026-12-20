package dev.ichnion.common.net;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.ichnion.common.net.FetchException.Code;
import java.net.InetAddress;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UrlPolicyTest {

    private final UrlPolicy policy = new UrlPolicy(Set.of());

    @ParameterizedTest
    @CsvSource({
        "https://Careers.Site.COM, https://careers.site.com/",
        "http://site.com:80/a?b=c#frag, http://site.com:80/a?b=c",
        "https://münchen.de/straße, https://xn--mnchen-3ya.de/stra%C3%9Fe",
    })
    void normalisesPublicUrls(String input, String expected) {
        assertThat(policy.validate(input)).hasToString(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "file:///etc/passwd", "ftp://site.com/", "gopher://site.com/", "javascript:alert(1)", "data:text/html,x",
        "jar:http://site.com!/", "//site.com", "site.com", "http://", "http:///path", "", "   ",
        "http://user:pass@site.com/", "http://site.com@127.0.0.1/", "http://site.com\\@127.0.0.1/",
        "http://site.com/\r\nHost: internal", "http://exa mple.com/",
        "http://127.1/", "http://0x7f.0.0.1/"})
    void rejectsMalformedUrls(String url) {
        assertCode(url, Code.INVALID_URL);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://localhost/", "http://LOCALHOST/", "http://localhost./", "http://app.localhost/", "http://127.0.0.1/",
        "http://2130706433/", "http://0x7f000001/", "http://0177.0.0.1/",
        "http://[::1]/", "http://[::ffff:127.0.0.1]/", "http://[fd00:ec2::254]/", "http://169.254.169.254/latest/meta-data/",
        "http://10.0.0.1/", "http://metadata.google.internal/", "http://printer.local/", "http://db.corp/",
        "http://postgres/", "http://site.com:22/", "http://site.com:5432/", "https://site.com:8443/"})
    void rejectsInternalDestinations(String url) {
        assertCode(url, Code.BLOCKED_DESTINATION);
    }

    @Test
    void trustAppliesToTheExactPortOnly() {
        UrlPolicy local = new UrlPolicy(Set.of("fixture.test:8089"));
        assertThat(local.validate("http://fixture.test:8089/x")).hasToString("http://fixture.test:8089/x");
        assertThatThrownBy(() -> local.validate("http://fixture.test:5432/")).isInstanceOf(FetchException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "0.0.0.0", "10.1.2.3", "100.64.0.1", "100.127.255.255", "127.0.0.1", "168.63.129.16", "169.254.169.254",
        "169.254.170.2", "172.16.0.1", "172.31.255.255", "192.0.0.1", "192.168.1.1", "198.18.0.1", "198.19.255.255",
        "224.0.0.1", "240.0.0.1", "255.255.255.255", "::", "::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "fc00::1",
        "fd00:ec2::254", "fe80::1", "ff02::1", "2001::1", "2001:db8::1", "2002:7f00:1::", "3fff::1"})
    void privateAndSpecialAddressesAreNotPublic(String ip) throws Exception {
        assertThat(AddressPolicy.isPublic(InetAddress.getByName(ip))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.1.1.1", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.15.0.1", "172.32.0.1",
        "198.17.0.1", "198.20.0.1", "2606:4700:4700::1111", "2a00:1450:4001:81b::200e", "2001:4860:4860::8888"})
    void ordinaryAddressesArePublic(String ip) throws Exception {
        assertThat(AddressPolicy.isPublic(InetAddress.getByName(ip))).isTrue();
    }

    private void assertCode(String url, Code code) {
        assertThatThrownBy(() -> policy.validate(url)).isInstanceOfSatisfying(FetchException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }
}
