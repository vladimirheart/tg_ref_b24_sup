package com.example.panel.support;

import java.net.Proxy;
import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class FixtureNetworkGuardTest {
    @ParameterizedTest @ValueSource(strings={"http://127.0.0.1:1234/probe","http://localhost:1234/probe","http://[::1]:1234/probe"})
    void ownedLoopbackFixturesRemainReachable(String address) {
        assertThat(java.net.ProxySelector.getDefault().select(URI.create(address))).containsExactly(Proxy.NO_PROXY);
    }
    @ParameterizedTest @ValueSource(strings={"https://api.telegram.org/botfixture/sendMessage","https://api.vk.com/method/messages.send","https://platform-api.max.ru/messages","http://192.0.2.1/"})
    void externalRequestsCanOnlyReachTheNonForwardingLoopbackProxy(String address) {
        var proxy=java.net.ProxySelector.getDefault().select(URI.create(address)).get(0);
        assertThat(proxy.type()).isEqualTo(Proxy.Type.HTTP);
        var destination=(java.net.InetSocketAddress)proxy.address();
        assertThat(destination.getAddress().isLoopbackAddress()).isTrue();
        assertThat(destination.getPort()).isPositive();
    }
}
