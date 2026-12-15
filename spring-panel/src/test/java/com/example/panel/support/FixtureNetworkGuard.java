package com.example.panel.support;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/** Install before test classes can initialize shared JDK HTTP clients. */
public final class FixtureNetworkGuard implements LauncherSessionListener {
    private static final Proxy DENY_PROXY = denyProxy();

    private static Proxy denyProxy() {
        try {
            var listener=new ServerSocket(0,16,InetAddress.getLoopbackAddress());
            Thread.ofPlatform().daemon().name("fixture-non-forwarding-proxy").start(()->{
                while(!listener.isClosed()) {
                    try(var socket=listener.accept()) {
                        socket.getOutputStream().write(("HTTP/1.1 502 Bad Gateway\r\n"
                            +"Connection: close\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    } catch(IOException failure) {if(listener.isClosed())return;}
                }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(()->{try{listener.close();}catch(IOException ignored){}}));
            return new Proxy(Proxy.Type.HTTP,new InetSocketAddress(InetAddress.getLoopbackAddress(),listener.getLocalPort()));
        } catch(IOException failure) {throw new ExceptionInInitializerError(failure);}
    }

    @Override public void launcherSessionOpened(LauncherSession session) {
        ProxySelector.setDefault(new LoopbackOnly());
    }

    static final class LoopbackOnly extends ProxySelector {
        @Override public List<Proxy> select(URI uri) {
            if(uri!=null && uri.getHost()!=null && Set.of("localhost","127.0.0.1","::1","[::1]").contains(uri.getHost().toLowerCase(java.util.Locale.ROOT)))
                return List.of(Proxy.NO_PROXY);
            // Return a normal transport failure without connecting to or logging the external URI.
            return List.of(DENY_PROXY);
        }
        @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) {}
    }
}
