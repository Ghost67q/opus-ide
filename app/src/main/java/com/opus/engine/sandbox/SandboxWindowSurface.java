package com.opus.engine.sandbox;

import android.app.Activity;
import android.graphics.PixelFormat;
import android.view.InputEvent;
import android.view.InputQueue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Ponte da superficie da JANELA do guest (takeSurface /
 * takeInputQueue, o caminho do NativeActivity e de jogo
 * nativo em geral).
 *
 * No Android real quem entrega a superficie e a fila de
 * input da janela e o ViewRootImpl, quando a janela entra
 * no WindowManager. No preview o decor do guest e
 * reparentado pra dentro da janela do host (caixa do
 * embutido, tela cheia ou container do isolado) e a janela
 * do guest nunca entra no WindowManager: sem esta ponte o
 * callback de superficie nunca e chamado, o codigo nativo
 * nunca recebe onNativeWindowCreated e a tela fica no
 * fundo do tema (branca), sem crash e sem erro.
 *
 * A ponte e generica, sem branch por app/classe: se a
 * janela do guest registrou takeSurface/takeInputQueue
 * (campos do PhoneWindow lidos por reflexao), uma
 * SurfaceView real entra atras do conteudo do guest, no
 * tamanho da area de conteudo e no formato da janela, e
 * os callbacks dela sao repassados ao callback registrado
 * pelo guest. A fila de input e uma InputQueue real,
 * alimentada com os toques/teclas que chegam na
 * superficie, nas coordenadas LOCAIS da superficie
 * (0,0 no canto dela, largura/altura do surfaceChanged):
 * e esse o espaco em que o codigo nativo desenha e le
 * AMotionEvent_getX/Y, igual ao app instalado, onde a
 * janela do guest comeca no proprio conteudo. Somar a
 * posicao da superficie na janela do host deslocava todo
 * toque pelo offset da caixa/topbar/status do preview.
 * Guest sem takeSurface nao ganha nada e segue como antes.
 */
final class SandboxWindowSurface
        implements SurfaceHolder.Callback2 {

    private final SandboxRunner r;
    private final SandboxEntry entry;
    private final SurfaceHolder.Callback2 surfaceCallback;
    private final InputQueue.Callback inputCallback;
    private SurfaceView surfaceView;
    private InputQueue inputQueue;
    private Method sendInputEvent;
    private Object finishedCallback;
    private boolean surfaceAlive;
    private boolean destroyed;

    private SandboxWindowSurface(SandboxRunner r,
            SandboxEntry entry,
            SurfaceHolder.Callback2 surfaceCallback,
            InputQueue.Callback inputCallback) {
        this.r = r;
        this.entry = entry;
        this.surfaceCallback = surfaceCallback;
        this.inputCallback = inputCallback;
    }

    /** Liga a ponte se a janela do guest pediu a
     *  superficie/input dela (takeSurface/takeInputQueue).
     *  Idempotente por tela; chamar com o decor pronto,
     *  antes de entregar o decor ao host. */
    static void attachIfNeeded(SandboxRunner r,
            SandboxEntry entry) {
        if (r == null || entry == null
                || entry.windowSurface != null
                || entry.activity == null
                || entry.decor == null) {
            return;
        }
        Window window = entry.activity.getWindow();
        if (window == null) return;
        Object surface = readField(window,
                "mTakeSurfaceCallback");
        Object input = readField(window,
                "mTakeInputQueueCallback");
        if (!(surface instanceof SurfaceHolder.Callback2)
                && !(input instanceof InputQueue.Callback)) {
            return;
        }
        SandboxWindowSurface bridge =
                new SandboxWindowSurface(r, entry,
                        surface instanceof
                                SurfaceHolder.Callback2
                                ? (SurfaceHolder.Callback2)
                                        surface : null,
                        input instanceof InputQueue.Callback
                                ? (InputQueue.Callback) input
                                : null);
        entry.windowSurface = bridge;
        try {
            bridge.install(window);
        } catch (Throwable e) {
            r.blackBox("Superficie da janela do guest nao"
                    + " ligou: " + r.causeChain(e));
        }
    }

    private void install(Window window) throws Exception {
        View decor = entry.decor;
        View content = decor.findViewById(
                android.R.id.content);
        ViewGroup parent = content instanceof ViewGroup
                ? (ViewGroup) content
                : decor instanceof ViewGroup
                        ? (ViewGroup) decor : null;
        if (parent == null) {
            throw new IllegalStateException(
                    "decor sem area de conteudo");
        }
        // A superficie da janela fica ATRAS do decor no
        // Android real; aqui ela e uma SurfaceView atras
        // do conteudo. Fundo opaco do decor/conteudo (tema
        // claro) cobriria o buraco da SurfaceView e a tela
        // seguiria branca: limpa o fundo da cadeia ate o
        // conteudo, como a janela real nao pinta fundo
        // sobre a superficie entregue ao guest.
        clearBackgroundChain(decor, content);

        Activity activity = entry.activity;
        surfaceView = new SurfaceView(activity);
        int format = window.getAttributes() == null ? 0
                : window.getAttributes().format;
        if (format == PixelFormat.UNKNOWN) {
            format = PixelFormat.RGBA_8888;
        }
        surfaceView.getHolder().setFormat(format);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setFocusable(true);
        surfaceView.setFocusableInTouchMode(true);
        surfaceView.setClickable(true);
        installInputListeners();
        ViewGroup.LayoutParams params =
                parent instanceof android.widget.FrameLayout
                        ? new android.widget.FrameLayout
                                .LayoutParams(
                                ViewGroup.LayoutParams
                                        .MATCH_PARENT,
                                ViewGroup.LayoutParams
                                        .MATCH_PARENT)
                        : new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams
                                        .MATCH_PARENT,
                                ViewGroup.LayoutParams
                                        .MATCH_PARENT);
        parent.addView(surfaceView, 0, params);
        final int windowFormat = format;
        surfaceView.post(new Runnable() {
            @Override public void run() {
                if (!destroyed && surfaceView != null) {
                    surfaceView.requestFocus();
                }
            }
        });
        r.blackBox("Superficie da janela do guest ligada"
                + " (takeSurface): SurfaceView atras do"
                + " conteudo, formato " + windowFormat
                + (inputCallback != null
                        ? ", fila de input real" : ""));
        // Ordem real: fila de input criada antes da
        // superficie aparecer.
        createInputQueue();
    }

    private void clearBackgroundChain(View decor,
            View content) {
        try {
            decor.setBackground(null);
        } catch (Throwable ignored) {}
        if (content == null) return;
        View view = content;
        while (view != null && view != decor) {
            try {
                view.setBackground(null);
            } catch (Throwable ignored) {}
            view = view.getParent() instanceof View
                    ? (View) view.getParent() : null;
        }
    }

    private void createInputQueue() {
        if (inputCallback == null || inputQueue != null) {
            return;
        }
        try {
            Constructor<InputQueue> ctor =
                    InputQueue.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            inputQueue = ctor.newInstance();
            Class<?> finishedType = Class.forName(
                    "android.view.InputQueue$"
                            + "FinishedInputEventCallback");
            sendInputEvent = InputQueue.class
                    .getDeclaredMethod("sendInputEvent",
                            InputEvent.class, Object.class,
                            boolean.class, finishedType);
            sendInputEvent.setAccessible(true);
            finishedCallback = java.lang.reflect.Proxy
                    .newProxyInstance(
                            InputQueue.class.getClassLoader(),
                            new Class<?>[]{finishedType},
                            new java.lang.reflect
                                    .InvocationHandler() {
                                @Override public Object invoke(
                                        Object proxy,
                                        Method method,
                                        Object[] args) {
                                    return null;
                                }
                            });
            final InputQueue queue = inputQueue;
            r.withGuestClassLoader(new Runnable() {
                @Override public void run() {
                    inputCallback.onInputQueueCreated(queue);
                }
            });
        } catch (Throwable e) {
            inputQueue = null;
            r.blackBox("Fila de input da janela do guest"
                    + " nao ligou: " + r.causeChain(e));
        }
    }

    private void installInputListeners() {
        surfaceView.setOnTouchListener(
                new View.OnTouchListener() {
                    @Override public boolean onTouch(
                            View view, MotionEvent event) {
                        return forwardMotion(view, event);
                    }
                });
        surfaceView.setOnKeyListener(
                new View.OnKeyListener() {
                    @Override public boolean onKey(
                            View view, int keyCode,
                            KeyEvent event) {
                        // Back segue o fluxo do preview
                        // (handleBackPressed), nao a fila
                        // nativa: consumir aqui prenderia
                        // o usuario na tela.
                        if (keyCode
                                == KeyEvent.KEYCODE_BACK) {
                            return false;
                        }
                        return forwardKey(event);
                    }
                });
    }

    private boolean forwardMotion(View view,
            MotionEvent event) {
        if (inputQueue == null || destroyed) return false;
        // O evento ja chega em coordenadas locais da
        // SurfaceView, o mesmo espaco do buffer que o
        // nativo recebe em surfaceChanged (0..largura,
        // 0..altura), na caixa e em tela cheia, nos dois
        // modos. Nao somar getLocationInWindow: isso era
        // o offset/peso que deslocava o clique nativo em
        // relacao ao desenho (o caminho Java nunca somou,
        // a hierarquia entrega coordenada local da view).
        MotionEvent copy = MotionEvent.obtain(event);
        return send(copy);
    }

    private boolean forwardKey(KeyEvent event) {
        if (inputQueue == null || destroyed) return false;
        return send(new KeyEvent(event));
    }

    private boolean send(final InputEvent event) {
        try {
            sendInputEvent.invoke(inputQueue, event,
                    event, false, finishedCallback);
            return true;
        } catch (Throwable e) {
            r.blackBox("Evento nao entrou na fila de"
                    + " input do guest: "
                    + r.causeChain(e));
            return false;
        }
    }

    @Override public void surfaceCreated(
            final SurfaceHolder holder) {
        surfaceAlive = true;
        if (surfaceCallback == null || destroyed) return;
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                surfaceCallback.surfaceCreated(holder);
            }
        });
        int[] location = new int[2];
        if (surfaceView != null) {
            surfaceView.getLocationInWindow(location);
        }
        r.blackBox("Superficie do guest criada: "
                + holder.getSurfaceFrame().width() + "x"
                + holder.getSurfaceFrame().height()
                + " · posicao na janela do host ("
                + location[0] + "," + location[1]
                + ") · toque entregue em coordenada local"
                + " da superficie");
    }

    @Override public void surfaceChanged(
            final SurfaceHolder holder, final int format,
            final int width, final int height) {
        if (surfaceCallback == null || destroyed) return;
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                surfaceCallback.surfaceChanged(holder,
                        format, width, height);
            }
        });
    }

    @Override public void surfaceRedrawNeeded(
            final SurfaceHolder holder) {
        if (surfaceCallback == null || destroyed) return;
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                surfaceCallback.surfaceRedrawNeeded(holder);
            }
        });
    }

    @Override public void surfaceDestroyed(
            final SurfaceHolder holder) {
        boolean wasAlive = surfaceAlive;
        surfaceAlive = false;
        if (surfaceCallback == null || !wasAlive
                || destroyed) {
            return;
        }
        r.withGuestClassLoader(new Runnable() {
            @Override public void run() {
                surfaceCallback.surfaceDestroyed(holder);
            }
        });
    }

    /** Fim da tela: superficie destruida e fila encerrada
     *  antes do onDestroy, como a janela real removida. */
    void destroy() {
        if (destroyed) return;
        destroyed = true;
        if (surfaceView != null) {
            SurfaceHolder holder = surfaceView.getHolder();
            boolean wasAlive = surfaceAlive;
            surfaceAlive = false;
            if (surfaceView.getParent()
                    instanceof ViewGroup) {
                ((ViewGroup) surfaceView.getParent())
                        .removeView(surfaceView);
            }
            // Remover do pai ja dispara surfaceDestroyed
            // quando anexado; sem anexo, entrega manual
            // uma vez so.
            if (wasAlive && surfaceCallback != null
                    && holder != null) {
                final SurfaceHolder finalHolder = holder;
                try {
                    r.withGuestClassLoader(new Runnable() {
                        @Override public void run() {
                            surfaceCallback.surfaceDestroyed(
                                    finalHolder);
                        }
                    });
                } catch (Throwable ignored) {}
            }
            surfaceView = null;
        }
        if (inputQueue != null) {
            final InputQueue queue = inputQueue;
            inputQueue = null;
            if (inputCallback != null) {
                try {
                    r.withGuestClassLoader(new Runnable() {
                        @Override public void run() {
                            inputCallback
                                    .onInputQueueDestroyed(
                                            queue);
                        }
                    });
                } catch (Throwable ignored) {}
            }
            try {
                Method dispose = InputQueue.class
                        .getDeclaredMethod("dispose");
                dispose.setAccessible(true);
                dispose.invoke(queue);
            } catch (Throwable ignored) {}
        }
    }

    private static Object readField(Object target,
            String name) {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            } catch (Throwable e) {
                return null;
            }
        }
        return null;
    }
}
