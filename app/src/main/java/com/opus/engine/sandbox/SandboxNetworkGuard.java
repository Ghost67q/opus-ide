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
 * Trava de internet do ambiente virtual.
 *
 * Mesmo uid/processo nao tem firewall: socket do guest sai
 * com a permissao real da IDE. A trava e na camada Java:
 * SocketImplFactory/DatagramSocketImplFactory do processo
 * com delegate da plataforma; connect/listen/accept/send
 * de codigo do guest (classloader do guest na pilha ou no
 * contexto da thread) com internet desligada lanca
 * SocketException antes de abrir conexao. Codigo da IDE
 * (MCP, downloads) nao tem frame do guest e segue normal.
 * No processo :preview tudo e guest: bloqueia direto.
 *
 * Limite honesto: codigo nativo (.so), WebView (processo
 * do renderer) e resolucao DNS do sistema nao passam por
 * aqui. Factory so instala se o delegate da plataforma
 * materializar; sem delegate, nao instala e o runner
 * loga o limite (nunca quebra a rede da IDE).
 */
public final class SandboxNetworkGuard {

    public static final class Session {
        final ClassLoader loader;
        // Mutavel: toggle Internet do painel de
        // diagnostico vale na sessao rodando, sem
        // reiniciar o preview.
        volatile boolean networkAllowed;
        final boolean isolatedProcess;

        Session(ClassLoader loader, boolean networkAllowed,
                boolean isolatedProcess) {
            this.loader = loader;
            this.networkAllowed = networkAllowed;
            this.isolatedProcess = isolatedProcess;
        }
    }

    static final List<Session> SESSIONS =
            new ArrayList<Session>();
    static boolean tcpInstalled;
    static boolean udpInstalled;
    static boolean installTried;

    private SandboxNetworkGuard() {}

    /** Registra a sessao e instala a factory (1x/processo).
     *  Devolve true se a trava TCP esta ativa. */
    public static synchronized boolean register(
            ClassLoader loader, boolean networkAllowed,
            boolean isolatedProcess) {
        SESSIONS.add(new Session(loader, networkAllowed,
                isolatedProcess));
        installOnce();
        return tcpInstalled;
    }

    /** Liga/desliga a internet da sessao viva (painel de
     *  diagnostico). Conexao ja aberta nao e cortada: a
     *  trava age no connect/listen/send seguinte, igual
     *  ao toggle das configuracoes. Devolve quantas
     *  sessoes foram atualizadas. */
    public static synchronized int setNetworkAllowed(
            ClassLoader loader, boolean allowed) {
        int updated = 0;
        for (Session s : SESSIONS) {
            if (loader == null || s.loader == loader) {
                s.networkAllowed = allowed;
                updated++;
            }
        }
        return updated;
    }

    /** Estado vivo da sessao, ou null sem sessao. */
    public static synchronized Boolean allowedFor(
            ClassLoader loader) {
        for (Session s : SESSIONS) {
            if (loader == null || s.loader == loader) {
                return s.networkAllowed;
            }
        }
        return null;
    }

    public static synchronized void unregister(
            ClassLoader loader) {
        for (int i = SESSIONS.size() - 1; i >= 0; i--) {
            if (SESSIONS.get(i).loader == loader) {
                SESSIONS.remove(i);
            }
        }
    }

    private static void installOnce() {
        if (installTried) return;
        installTried = true;
        if (newTcpDelegate() != null) {
            try {
                java.net.Socket.setSocketImplFactory(
                        new SocketImplFactory() {
                            @Override
                            public SocketImpl createSocketImpl() {
                                return new SandboxGuardedTcp();
                            }
                        });
                tcpInstalled = true;
            } catch (Throwable ignored) {}
        }
        if (newUdpDelegate() != null) {
            try {
                java.net.DatagramSocket
                        .setDatagramSocketImplFactory(
                        new DatagramSocketImplFactory() {
                            @Override
                            public DatagramSocketImpl
                                    createDatagramSocketImpl() {
                                return new SandboxGuardedUdp();
                            }
                        });
                udpInstalled = true;
            } catch (Throwable ignored) {}
        }
    }

    public static synchronized boolean tcpActive() {
        return tcpInstalled;
    }

    public static synchronized boolean udpActive() {
        return udpInstalled;
    }

    /** True se esta chamada de rede e do guest com a
     *  internet desligada. */
    static boolean shouldBlock() {
        List<Session> copy;
        synchronized (SandboxNetworkGuard.class) {
            if (SESSIONS.isEmpty()) return false;
            copy = new ArrayList<Session>(SESSIONS);
        }
        boolean anyDenied = false;
        for (Session s : copy) {
            if (!s.networkAllowed) anyDenied = true;
        }
        if (!anyDenied) return false;
        ClassLoader context = Thread.currentThread()
                .getContextClassLoader();
        StackTraceElement[] stack = Thread.currentThread()
                .getStackTrace();
        for (Session s : copy) {
            if (s.networkAllowed) continue;
            if (s.isolatedProcess) return true;
            if (context != null && context == s.loader) {
                return true;
            }
            if (s.loader == null) continue;
            for (StackTraceElement frame : stack) {
                String name = frame.getClassName();
                if (name == null || name.startsWith("java.")
                        || name.startsWith("javax.")
                        || name.startsWith("sun.")
                        || name.startsWith("com.opus.")) {
                    continue;
                }
                try {
                    Class<?> type = Class.forName(name, false,
                            s.loader);
                    if (type.getClassLoader() == s.loader) {
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return false;
    }

    static void check() throws SocketException {
        if (shouldBlock()) {
            throw new SocketException(
                    "Internet desligada no ambiente virtual");
        }
    }

    static Object invokeDelegate(Object delegate,
            String name, Class<?>[] types, Object[] args)
            throws IOException {
        if (delegate == null) {
            throw new IOException(
                    "socket da plataforma indisponivel");
        }
        try {
            java.lang.reflect.Method method = null;
            Class<?> type = delegate.getClass();
            while (type != null && method == null) {
                try {
                    method = type.getDeclaredMethod(name, types);
                } catch (NoSuchMethodException e) {
                    type = type.getSuperclass();
                }
            }
            if (method == null) {
                throw new IOException("metodo de socket"
                        + " indisponivel: " + name);
            }
            method.setAccessible(true);
            return method.invoke(delegate, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new IOException(String.valueOf(cause));
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            throw new IOException(String.valueOf(e));
        }
    }

    static Object invokeDelegateSE(Object delegate,
            String name, Class<?>[] types, Object[] args)
            throws SocketException {
        try {
            return invokeDelegate(delegate, name, types, args);
        } catch (SocketException e) {
            throw e;
        } catch (IOException e) {
            SocketException out = new SocketException(
                    e.getMessage());
            out.initCause(e);
            throw out;
        }
    }

    static SocketImpl newTcpDelegate() {
        String[] candidates = {
                "java.net.PlainSocketImpl",
                "sun.nio.ch.NioSocketImpl"};
        for (String name : candidates) {
            try {
                Class<?> type = Class.forName(name);
                Object impl;
                try {
                    java.lang.reflect.Constructor<?> ctor =
                            type.getDeclaredConstructor();
                    ctor.setAccessible(true);
                    impl = ctor.newInstance();
                } catch (NoSuchMethodException e) {
                    java.lang.reflect.Constructor<?> ctor =
                            type.getDeclaredConstructor(
                                    boolean.class);
                    ctor.setAccessible(true);
                    impl = ctor.newInstance(true);
                }
                if (impl instanceof SocketImpl) {
                    return (SocketImpl) impl;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    static DatagramSocketImpl newUdpDelegate() {
        String[] candidates = {
                "java.net.PlainDatagramSocketImpl",
                "java.net.DefaultDatagramSocketImplFactory"};
        for (String name : candidates) {
            try {
                Class<?> type = Class.forName(name);
                java.lang.reflect.Constructor<?> ctor =
                        type.getDeclaredConstructor();
                ctor.setAccessible(true);
                Object impl = ctor.newInstance();
                if (impl instanceof DatagramSocketImpl) {
                    return (DatagramSocketImpl) impl;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

}
