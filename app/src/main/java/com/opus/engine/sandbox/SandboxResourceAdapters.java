package com.opus.engine.sandbox;

import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adapters dos recursos do Ambiente virtual
 * (location/camera/microphone/bluetooth/notifications).
 *
 * O estado do recurso (SandboxPermissions) manda no
 * servico entregue ao guest:
 *  - desativado ou sem consentimento: mundo sem o
 *    recurso (stub contido), mesmo com a IDE tendo a
 *    permissao real do sistema;
 *  - consentido + simulado: dado falso coerente
 *    (localizacao) ou estado coerente sem hardware
 *    (bluetooth desligado, camera sem abertura,
 *    notificacao local);
 *  - consentido + real: servico real do aparelho, mas
 *    so se a IDE realmente tem a permissao do sistema
 *    (checkSelfPermission no host). Sem ela, contido
 *    e logado: nunca vaza nem crasha por isso.
 *
 * Limites honestos (mesmo uid, sem reproduzir o
 * framework): AudioRecord/MediaRecorder diretos e
 * BluetoothAdapter.getDefaultAdapter() nao passam
 * pelo contexto; camera simulada nao entrega frame
 * Camera2. Declarados no log e em
 * doc/COMPATIBILIDADE.md, sem fake que finge.
 */
final class SandboxResourceAdapters {

    static final int CONTAINED = 0;
    static final int SIMULATED = 1;
    static final int REAL = 2;
    /** Real consentido, mas a IDE nao tem a permissao
     *  do sistema: contido, sem SecurityException
     *  surpresa pra quem ja consentiu no dialog. */
    static final int REAL_BLOCKED = 3;

    private SandboxResourceAdapters() {}

    /** Matriz pura do estado (fixture JVM). */
    static int modeFor(boolean enabled, boolean granted,
                       boolean simulated,
                       boolean hostHasPermission) {
        if (!enabled || !granted) return CONTAINED;
        if (simulated) return SIMULATED;
        return hostHasPermission ? REAL : REAL_BLOCKED;
    }

    static boolean hostHas(SandboxContext ctx,
                           String permission) {
        try {
            return ctx.hostBase().checkSelfPermission(
                    permission)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    /** IDE tem alguma permissao real do recurso.
     *  Localizacao so coarse = dado aproximado como o
     *  sistema entrega; FINE so com FINE real. */
    static boolean hostHasAny(SandboxContext ctx,
                              String resource) {
        for (String permission : SandboxPermissions
                .permissionsForResource(resource)) {
            if (hostHas(ctx, permission)) return true;
        }
        return false;
    }

    static int mode(SandboxContext ctx, String resource) {
        return modeFor(
                ctx.permissions.resourceEnabled(resource),
                ctx.permissions.resourceGranted(resource),
                ctx.permissions.resourceSimulated(resource),
                hostHasAny(ctx, resource));
    }

    static String modeName(int mode) {
        switch (mode) {
            case SIMULATED: return "simulado";
            case REAL: return "real";
            case REAL_BLOCKED:
                return "real sem permissao do sistema"
                        + " pra IDE (contido)";
            default: return "contido (desativado ou sem"
                    + " consentimento)";
        }
    }

    static void logMode(SandboxContext ctx, String service,
                        String resource, String detail) {
        int mode = mode(ctx, resource);
        ctx.logContainedOnce(
                "resource|" + resource + "|" + mode,
                "Recurso " + resource + " " + modeName(mode)
                        + " no preview (getSystemService("
                        + service + ")): " + detail);
    }

    // ---------- localizacao simulada ----------

    // Ponto fixo plausivel (centro de Sao Paulo).
    static final double FAKE_LATITUDE = -23.550520;
    static final double FAKE_LONGITUDE = -46.633308;
    static final double FAKE_ALTITUDE = 760.0;

    static String normalizeProvider(String provider) {
        if ("network".equals(provider)
                || "passive".equals(provider)
                || "fused".equals(provider)) {
            return provider;
        }
        return "gps";
    }

    static float fakeAccuracy(String provider) {
        return "gps".equals(normalizeProvider(provider))
                ? 8f : 35f;
    }

    static long clampIntervalMs(long intervalMs) {
        if (intervalMs <= 0) return 5000L;
        return Math.max(1000L,
                Math.min(60000L, intervalMs));
    }

    static Location fakeLocation(String provider,
                                 long nowMs,
                                 long elapsedNanos) {
        String normalized = normalizeProvider(provider);
        Location location = new Location(normalized);
        location.setLatitude(FAKE_LATITUDE);
        location.setLongitude(FAKE_LONGITUDE);
        location.setAltitude(FAKE_ALTITUDE);
        location.setAccuracy(fakeAccuracy(normalized));
        location.setBearing(0f);
        location.setSpeed(0f);
        location.setTime(nowMs);
        location.setElapsedRealtimeNanos(elapsedNanos);
        return location;
    }

    static Location fakeLocationNow(String provider) {
        return fakeLocation(provider,
                System.currentTimeMillis(),
                android.os.SystemClock
                        .elapsedRealtimeNanos());
    }

    /** Registros de localizacao simulada da sessao.
     *  stop() no teardown: nada segurando depois do
     *  preview (callbacks removidos da fila). */
    static final class Session {
        final Handler handler =
                new Handler(Looper.getMainLooper());
        final Map<Object, Runnable> registrations =
                new IdentityHashMap<Object, Runnable>();
        boolean stopped;

        synchronized void stop() {
            stopped = true;
            for (Runnable runnable
                    : registrations.values()) {
                handler.removeCallbacks(runnable);
            }
            registrations.clear();
        }
    }

    static Session session(SandboxContext ctx) {
        synchronized (ctx.shared) {
            if (ctx.shared.resourceSession == null) {
                ctx.shared.resourceSession = new Session();
            }
            return ctx.shared.resourceSession;
        }
    }

    static void stopSession(SandboxContext ctx) {
        Session session;
        synchronized (ctx.shared) {
            session = ctx.shared.resourceSession;
            ctx.shared.resourceSession = null;
        }
        if (session != null) session.stop();
    }

    /**
     * ILocationManager (binder do clone contido).
     * Simulado responde tudo local, sem delegar: o
     * clone ja provou interceptar neste nivel
     * (handleLocation/fuzz da parte anterior). Real
     * nao chega aqui (manager real entregue direto);
     * se um clone cacheado sobrar apos troca de modo
     * no embutido, delega e o sistema barra pelo
     * pacote do guest, logado.
     */
    static Object handleLocation(SandboxContext ctx,
                                 String name, Method method,
                                 Object[] args) {
        int mode = mode(ctx, "location");
        if (mode == REAL) {
            return SandboxContext.NOT_HANDLED;
        }
        boolean reveal = name.contains("LastKnownLocation")
                || name.contains("LastLocation")
                || name.contains("requestLocationUpdates")
                || name.contains("requestSingleUpdate")
                || name.contains("getCurrentLocation")
                || name.contains("addProximityAlert")
                || name.contains("registerGnss")
                || name.contains("addNmeaListener")
                || name.contains("requestGeofence")
                || name.contains("addGeofences")
                || name.contains("registerAntennaInfo")
                || "sendExtraCommand".equals(name);
        if (mode == SIMULATED) {
            return simulatedLocation(ctx, name, method,
                    args);
        }
        // Contido / real bloqueado.
        if ("removeUpdates".equals(name)
                || name.startsWith("remove")) {
            cancelRegistration(ctx, args);
            return SandboxContext.NOT_HANDLED;
        }
        if (!reveal) {
            // Providers/estado: verdade publica do
            // aparelho, como app sem permissao ve.
            return SandboxContext.NOT_HANDLED;
        }
        if (mode == REAL_BLOCKED) {
            ctx.logContainedOnce("resource|location|blocked",
                    "Localizacao real consentida, mas a"
                            + " IDE nao tem permissao de"
                            + " localizacao do sistema:"
                            + " contida sem posicao ("
                            + name + "), sem vazar real");
            return emptyLocationResult(method);
        }
        ctx.logContainedOnce("location-toggle",
                "Localizacao negada pelo recurso"
                        + " (desativado/sem consentimento): "
                        + name);
        throw new SecurityException(
                "Permission Denial: " + name
                        + " requires ACCESS_FINE_LOCATION"
                        + " or ACCESS_COARSE_LOCATION");
    }

    private static Object emptyLocationResult(
            Method method) {
        Class<?> type = method.getReturnType();
        if (type == boolean.class) return false;
        if (type.isPrimitive()) return 0;
        return null;
    }

    private static Object simulatedLocation(
            SandboxContext ctx, String name,
            Method method, Object[] args) {
        if (name.contains("LastKnownLocation")
                || name.contains("LastLocation")) {
            return fakeLocationNow(providerArg(args));
        }
        if (name.contains("getCurrentLocation")) {
            deliverOnce(ctx, args, providerArg(args));
            return cancellationProxy(method);
        }
        if (name.contains("requestLocationUpdates")
                || name.contains("requestSingleUpdate")) {
            registerSimulated(ctx, name, args);
            return cancellationProxy(method);
        }
        if ("removeUpdates".equals(name)
                || name.startsWith("remove")
                || name.startsWith("unregister")) {
            cancelRegistration(ctx, args);
            return null;
        }
        if ("getAllProviders".equals(name)
                || "getProviders".equals(name)) {
            return new ArrayList<String>(Arrays.asList(
                    "gps", "network", "passive"));
        }
        if ("getBestProvider".equals(name)) return "gps";
        if ("hasProvider".equals(name)
                || "isProviderEnabled".equals(name)) {
            String provider = providerArg(args);
            return "gps".equals(provider)
                    || "network".equals(provider)
                    || "passive".equals(provider)
                    || "fused".equals(provider);
        }
        if ("isLocationEnabled".equals(name)) return true;
        if ("getProviderProperties".equals(name)
                || "getProvider".equals(name)) {
            // Sem propriedades falsas: manager devolve
            // null como provider desconhecido; lista,
            // enabled e posicao seguem coerentes.
            return null;
        }
        if (name.contains("Gnss") || name.contains("Nmea")
                || name.contains("Geofence")
                || name.contains("Proximity")
                || name.contains("Antenna")) {
            ctx.logContainedOnce(
                    "resource|location|sim-limit",
                    "Localizacao simulada: posicao falsa"
                            + " gps/network; GNSS/NMEA/"
                            + "geofence/proximidade sem"
                            + " eventos (limite do"
                            + " simulado)");
            return emptyLocationResult(method);
        }
        // Resto (flush, extra command, test provider):
        // resposta vazia local, nunca delega ao real.
        return emptyLocationResult(method);
    }

    private static Object cancellationProxy(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class || type.isPrimitive()) {
            return emptyLocationResult(method);
        }
        if (!type.isInterface()) return null;
        return Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[]{type},
                (proxy, invoked, invokedArgs) -> {
                    if ("asBinder".equals(invoked.getName())) {
                        return new android.os.Binder();
                    }
                    return emptyLocationResult(invoked);
                });
    }

    private static String providerArg(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof String) {
                String value = (String) arg;
                if ("gps".equals(value)
                        || "network".equals(value)
                        || "passive".equals(value)
                        || "fused".equals(value)) {
                    return value;
                }
            }
            String fromRequest = requestProvider(arg);
            if (fromRequest != null) return fromRequest;
        }
        return "gps";
    }

    private static String requestProvider(Object arg) {
        if (arg == null) return null;
        try {
            Method getter = arg.getClass()
                    .getMethod("getProvider");
            Object value = getter.invoke(arg);
            return value instanceof String
                    ? (String) value : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static long requestIntervalMs(Object[] args) {
        for (Object arg : args) {
            if (arg == null) continue;
            for (String getterName : new String[]{
                    "getIntervalMillis", "getInterval"}) {
                try {
                    Method getter = arg.getClass()
                            .getMethod(getterName);
                    Object value = getter.invoke(arg);
                    if (value instanceof Number) {
                        return clampIntervalMs(
                                ((Number) value)
                                        .longValue());
                    }
                } catch (Throwable ignored) {}
            }
        }
        return clampIntervalMs(0);
    }

    private static boolean singleUpdate(String name,
                                        Object[] args) {
        if (name.contains("Single")) return true;
        for (Object arg : args) {
            if (arg == null) continue;
            try {
                Method getter = arg.getClass()
                        .getMethod("getNumUpdates");
                Object value = getter.invoke(arg);
                if (value instanceof Number
                        && ((Number) value).intValue()
                                == 1) {
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /** Alvo de entrega: listener de binder
     *  (onLocationChanged), Consumer ou PendingIntent
     *  de updates. Null se nenhum reconhecido. */
    private static Object deliveryTarget(Object[] args) {
        Object pendingIntent = null;
        for (Object arg : args) {
            if (arg == null) continue;
            if (hasMethod(arg.getClass(),
                    "onLocationChanged")) {
                return arg;
            }
            if (arg instanceof java.util.function.Consumer) {
                return arg;
            }
            if (arg instanceof android.app.PendingIntent) {
                pendingIntent = arg;
            }
        }
        return pendingIntent;
    }

    private static boolean hasMethod(Class<?> type,
                                     String name) {
        for (Method method : type.getMethods()) {
            if (name.equals(method.getName())) return true;
        }
        return false;
    }

    private static void deliverOnce(SandboxContext ctx,
                                    Object[] args,
                                    String provider) {
        final Object target = deliveryTarget(args);
        if (target == null) return;
        final Session session = session(ctx);
        session.handler.post(() -> {
            synchronized (session) {
                if (session.stopped) return;
            }
            deliver(ctx, target, provider);
        });
    }

    private static void registerSimulated(
            SandboxContext ctx, String name,
            Object[] args) {
        final Object target = deliveryTarget(args);
        if (target == null) {
            ctx.logContainedOnce(
                    "resource|location|sim-target",
                    "Localizacao simulada: pedido sem"
                            + " listener reconhecido, sem"
                            + " entrega (limite)");
            return;
        }
        final String provider = providerArg(args);
        final long interval = requestIntervalMs(args);
        final boolean single = singleUpdate(name, args);
        final Session session = session(ctx);
        final Runnable[] self = new Runnable[1];
        Runnable runnable = () -> {
            synchronized (session) {
                if (session.stopped
                        || session.registrations
                                .get(target) != self[0]) {
                    return;
                }
            }
            deliver(ctx, target, provider);
            if (!single) {
                synchronized (session) {
                    if (!session.stopped
                            && session.registrations
                                    .get(target)
                                    == self[0]) {
                        session.handler.postDelayed(
                                self[0], interval);
                    }
                }
            }
        };
        self[0] = runnable;
        synchronized (session) {
            if (session.stopped) return;
            Runnable previous =
                    session.registrations.put(target,
                            runnable);
            if (previous != null) {
                session.handler.removeCallbacks(previous);
            }
            // Primeira entrega ao registrar, como
            // update imediato de provider ligado.
            session.handler.post(runnable);
        }
        ctx.logContainedOnce("resource|location|simulated",
                "Localizacao simulada ativa: posicao"
                        + " falsa " + provider + " a cada "
                        + interval + "ms ate removeUpdates"
                        + " ou parar o preview");
    }

    private static void cancelRegistration(
            SandboxContext ctx, Object[] args) {
        Session session;
        synchronized (ctx.shared) {
            session = ctx.shared.resourceSession;
        }
        if (session == null) return;
        synchronized (session) {
            for (Object arg : args) {
                if (arg == null) continue;
                Runnable runnable =
                        session.registrations.remove(arg);
                if (runnable != null) {
                    session.handler
                            .removeCallbacks(runnable);
                }
            }
        }
    }

    private static void deliver(SandboxContext ctx,
                                Object target,
                                String provider) {
        Location location = fakeLocationNow(provider);
        try {
            if (target instanceof android.app
                    .PendingIntent) {
                android.content.Intent intent =
                        new android.content.Intent();
                intent.putExtra(
                        android.location.LocationManager
                                .KEY_LOCATION_CHANGED,
                        location);
                ((android.app.PendingIntent) target)
                        .send(ctx.hostBase(), 0, intent);
                return;
            }
            if (target instanceof java.util.function
                    .Consumer) {
                @SuppressWarnings("unchecked")
                java.util.function.Consumer<Object> consumer =
                        (java.util.function.Consumer<Object>)
                                target;
                consumer.accept(location);
                return;
            }
            // ILocationListener do transporte do
            // LocationManager: onLocationChanged(List)
            // nas versoes atuais, (Location) nas
            // antigas.
            try {
                Method listMethod = target.getClass()
                        .getMethod("onLocationChanged",
                                List.class);
                List<Location> locations =
                        new ArrayList<Location>();
                locations.add(location);
                listMethod.invoke(target, locations);
                return;
            } catch (NoSuchMethodException ignored) {}
            Method singleMethod = target.getClass()
                    .getMethod("onLocationChanged",
                            Location.class);
            singleMethod.invoke(target, location);
        } catch (Throwable e) {
            ctx.logContainedOnce(
                    "resource|location|sim-deliver",
                    "Localizacao simulada: entrega ao"
                            + " listener falhou: " + e);
        }
    }

    // ---------- bluetooth contido/simulado ----------

    /**
     * IBluetooth/IBluetoothManager do adapter clone:
     * desligado e sem pareados, estado coerente.
     * Vale pro simulado e pro contido; real nao passa
     * por aqui (manager real entregue direto).
     */
    static Object handleBluetooth(SandboxContext ctx,
                                  String name,
                                  Method method,
                                  Object[] args) {
        if ("getState".equals(name)) return 10;
        if ("isEnabled".equals(name)
                || "isDiscovering".equals(name)
                || "startDiscovery".equals(name)
                || "cancelDiscovery".equals(name)
                || "enable".equals(name)
                || "disable".equals(name)) {
            return false;
        }
        if ("getScanMode".equals(name)) return 20;
        if ("getAddress".equals(name)) {
            return "02:00:00:00:00:00";
        }
        if ("getName".equals(name)) return null;
        if (name.contains("Bonded")
                || name.contains("ConnectedDevices")
                || name.contains("DevicesMatching")) {
            Class<?> type = method.getReturnType();
            if (type.isArray()) {
                return java.lang.reflect.Array
                        .newInstance(
                                type.getComponentType(), 0);
            }
            return new ArrayList<Object>();
        }
        if ("getConnectionState".equals(name)) return 0;
        if (name.startsWith("register")
                || name.startsWith("unregister")) {
            return emptyLocationResult(method);
        }
        return SandboxContext.NOT_HANDLED;
    }
}
