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
 * SocketImpl TCP guardado: delega ao da plataforma
 * e bloqueia guest sem internet (ver SandboxNetworkGuard).
 */
final class SandboxGuardedTcp extends SocketImpl {
    final SocketImpl delegate = SandboxNetworkGuard.newTcpDelegate();

    private Object call(String name, Class<?>[] types,
            Object... args) throws IOException {
        Object out = SandboxNetworkGuard.invokeDelegate(delegate, name, types,
                args);
        syncFields();
        return out;
    }

    /** Socket le address/port/localport dos campos do
     *  impl: copia do delegate apos cada operacao. */
    private void syncFields() {
        if (delegate == null) return;
        try {
            address = delegateAddress();
            port = delegateInt("port");
            localport = delegateInt("localport");
        } catch (Throwable ignored) {}
    }

    private InetAddress delegateAddress() throws Exception {
        java.lang.reflect.Field field = SocketImpl.class
                .getDeclaredField("address");
        field.setAccessible(true);
        return (InetAddress) field.get(delegate);
    }

    private int delegateInt(String name) throws Exception {
        java.lang.reflect.Field field = SocketImpl.class
                .getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(delegate);
    }

    @Override protected void create(boolean stream)
            throws IOException {
        call("create", new Class<?>[]{boolean.class},
                stream);
    }
    @Override protected void connect(String host, int port)
            throws IOException {
        SandboxNetworkGuard.check();
        call("connect",
                new Class<?>[]{String.class, int.class},
                host, port);
    }
    @Override protected void connect(InetAddress address,
            int port) throws IOException {
        SandboxNetworkGuard.check();
        call("connect",
                new Class<?>[]{InetAddress.class, int.class},
                address, port);
    }
    @Override protected void connect(SocketAddress address,
            int timeout) throws IOException {
        SandboxNetworkGuard.check();
        call("connect",
                new Class<?>[]{SocketAddress.class, int.class},
                address, timeout);
    }
    @Override protected void bind(InetAddress host, int port)
            throws IOException {
        call("bind",
                new Class<?>[]{InetAddress.class, int.class},
                host, port);
    }
    @Override protected void listen(int backlog)
            throws IOException {
        SandboxNetworkGuard.check();
        call("listen", new Class<?>[]{int.class}, backlog);
    }
    @Override protected void accept(SocketImpl s)
            throws IOException {
        SandboxNetworkGuard.check();
        SocketImpl target = s instanceof SandboxGuardedTcp
                ? ((SandboxGuardedTcp) s).delegate : s;
        call("accept", new Class<?>[]{SocketImpl.class},
                target);
    }
    @Override protected InputStream getInputStream()
            throws IOException {
        return (InputStream) call("getInputStream",
                new Class<?>[0]);
    }
    @Override protected OutputStream getOutputStream()
            throws IOException {
        return (OutputStream) call("getOutputStream",
                new Class<?>[0]);
    }
    @Override protected int available() throws IOException {
        return (Integer) call("available", new Class<?>[0]);
    }
    @Override protected void close() throws IOException {
        if (delegate != null) {
            call("close", new Class<?>[0]);
        }
    }
    @Override protected void shutdownInput()
            throws IOException {
        call("shutdownInput", new Class<?>[0]);
    }
    @Override protected void shutdownOutput()
            throws IOException {
        call("shutdownOutput", new Class<?>[0]);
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
    @Override protected void sendUrgentData(int data)
            throws IOException {
        call("sendUrgentData", new Class<?>[]{int.class},
                data);
    }
    @Override public String toString() {
        return delegate == null ? "GuardedTcp"
                : delegate.toString();
    }
}
