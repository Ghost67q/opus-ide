package com.opus.engine.sandbox;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocketImpl;
import java.net.DatagramSocketImplFactory;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketImpl;
import java.net.SocketImplFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * DatagramSocketImpl UDP guardado: delega ao da
 * plataforma e bloqueia guest sem internet.
 */
final class SandboxGuardedUdp
        extends DatagramSocketImpl {
    final DatagramSocketImpl delegate =
            SandboxNetworkGuard.newUdpDelegate();

    private Object call(String name, Class<?>[] types,
            Object... args) throws IOException {
        Object out = SandboxNetworkGuard.invokeDelegate(delegate, name, types,
                args);
        syncLocalPort();
        return out;
    }

    private void syncLocalPort() {
        if (delegate == null) return;
        try {
            java.lang.reflect.Field field =
                    DatagramSocketImpl.class
                            .getDeclaredField("localPort");
            field.setAccessible(true);
            localPort = field.getInt(delegate);
        } catch (Throwable ignored) {}
    }

    @Override protected void create() throws SocketException {
        SandboxNetworkGuard.invokeDelegateSE(delegate, "create",
                new Class<?>[0], new Object[0]);
    }
    @Override protected void bind(int lport, InetAddress laddr)
            throws SocketException {
        SandboxNetworkGuard.invokeDelegateSE(delegate, "bind",
                new Class<?>[]{int.class, InetAddress.class},
                new Object[]{lport, laddr});
        syncLocalPort();
    }
    @Override protected void send(DatagramPacket p)
            throws IOException {
        SandboxNetworkGuard.check();
        call("send", new Class<?>[]{DatagramPacket.class}, p);
    }
    @Override protected int peek(InetAddress i)
            throws IOException {
        return (Integer) call("peek",
                new Class<?>[]{InetAddress.class}, i);
    }
    @Override protected int peekData(DatagramPacket p)
            throws IOException {
        return (Integer) call("peekData",
                new Class<?>[]{DatagramPacket.class}, p);
    }
    @Override protected void receive(DatagramPacket p)
            throws IOException {
        call("receive",
                new Class<?>[]{DatagramPacket.class}, p);
    }
    @Override protected void setTTL(byte ttl)
            throws IOException {
        call("setTTL", new Class<?>[]{byte.class}, ttl);
    }
    @Override protected byte getTTL() throws IOException {
        return (Byte) call("getTTL", new Class<?>[0]);
    }
    @Override protected void setTimeToLive(int ttl)
            throws IOException {
        call("setTimeToLive", new Class<?>[]{int.class}, ttl);
    }
    @Override protected int getTimeToLive()
            throws IOException {
        return (Integer) call("getTimeToLive",
                new Class<?>[0]);
    }
    @Override protected void join(InetAddress inetaddr)
            throws IOException {
        call("join", new Class<?>[]{InetAddress.class},
                inetaddr);
    }
    @Override protected void leave(InetAddress inetaddr)
            throws IOException {
        call("leave", new Class<?>[]{InetAddress.class},
                inetaddr);
    }
    @Override protected void joinGroup(SocketAddress mcastaddr,
            java.net.NetworkInterface netIf)
            throws IOException {
        call("joinGroup",
                new Class<?>[]{SocketAddress.class,
                        java.net.NetworkInterface.class},
                mcastaddr, netIf);
    }
    @Override protected void leaveGroup(SocketAddress mcastaddr,
            java.net.NetworkInterface netIf)
            throws IOException {
        call("leaveGroup",
                new Class<?>[]{SocketAddress.class,
                        java.net.NetworkInterface.class},
                mcastaddr, netIf);
    }
    @Override public void setOption(int optID, Object value)
            throws SocketException {
        if (delegate == null) {
            throw new SocketException(
                    "socket da plataforma indisponivel");
        }
        delegate.setOption(optID, value);
    }
    @Override public Object getOption(int optID)
            throws SocketException {
        if (delegate == null) {
            throw new SocketException(
                    "socket da plataforma indisponivel");
        }
        return delegate.getOption(optID);
    }
    @Override protected void close() {
        if (delegate != null) {
            try {
                call("close", new Class<?>[0]);
            } catch (Throwable ignored) {}
        }
    }
    @Override protected void connect(InetAddress address,
            int port) throws SocketException {
        try {
            SandboxNetworkGuard.check();
        } catch (SocketException e) {
            throw e;
        }
        SandboxNetworkGuard.invokeDelegateSE(delegate, "connect",
                new Class<?>[]{InetAddress.class, int.class},
                new Object[]{address, port});
    }
    @Override protected void disconnect() {
        if (delegate != null) {
            try {
                call("disconnect", new Class<?>[0]);
            } catch (Throwable ignored) {}
        }
    }
}
