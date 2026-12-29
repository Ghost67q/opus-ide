package com.opus.ide.screens.project;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.View;
import com.opus.ui.core.I18n;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Diagnóstico do ambiente virtual no preview em tela cheia,
 * o mesmo card no embutido e no isolado. Coleta FPS/quadros
 * via Choreographer e memória/threads do processo onde ele
 * roda enquanto a tela cheia estiver aberta, mesmo com o
 * card minimizado: o histórico fica guardado para o usuário
 * abrir quando quiser. No embutido o guest roda no mesmo
 * processo/JVM da IDE (memória inclui os dois, declarado no
 * card); no isolado roda no processo :preview, então heap,
 * threads e FPS medidos aqui são os reais daquele processo.
 */
public final class PreviewDiagnostics {

    /** O que muda por hospedeiro: sessão/decor atuais e os
     *  textos de contexto do card. Métricas são medidas
     *  neste processo, nunca inventadas. */
    public interface Source {
        long startedAtMs();
        long startupMs();
        View decor();
        String contextLine();
        String noteLine();
        /** Linha extra viva (estado/tela/caixa-preta) ou
         *  null; relida a cada atualização do card. */
        String extraLine();
        /** Internet da sessão viva (toggle do Ambiente
         *  virtual), relida a cada atualização. */
        boolean internetAllowed();
        /** Liga/desliga a internet agora, sem reiniciar
         *  o preview, persistindo a preferência. */
        void setInternetAllowed(boolean allowed);
        /** Trava de socket ativa neste processo; sem ela
         *  o toggle é declarado, nunca fake. */
        boolean networkGuardActive();
        /** Últimos prints do app (canal opus-debug),
         *  mais antigo primeiro. Vazio = sem print. */
        List<String> recentLogLines();
    }

    final Source source;
    final Handler handler = new Handler(Looper.getMainLooper());
    boolean collecting;
    boolean cardOpen;
    long sessionStartedAt;

    // Quadros
    final ArrayDeque<Long> frameStamps = new ArrayDeque<Long>();
    final ArrayDeque<Float> frameMs = new ArrayDeque<Float>();
    long lastFrameNs;
    long totalFrames;
    long jankFrames;

    // Histórico (amostra a cada 500 ms, ~1 min)
    final List<Float> fpsHistory = new ArrayList<Float>();
    final List<Float> memHistory = new ArrayList<Float>();

    public PreviewDiagnostics(Source source) {
        this.source = source;
    }

    /** Embutido: sessão/decor do host da aba de execução. */
    public PreviewDiagnostics(final ProjectExecutionTab host) {
        this(new Source() {
            @Override public long startedAtMs() {
                return host.sandboxRunner.startedAtMs();
            }
            @Override public long startupMs() {
                return host.sandboxRunner.startupMs();
            }
            @Override public View decor() {
                return host.previewDecor;
            }
            @Override public String contextLine() {
                return I18n.t("s_tx_app_1");
            }
            @Override public String noteLine() {
                return I18n.t("s_tx_app_2");
            }
            @Override public String extraLine() { return null; }
            @Override public boolean internetAllowed() {
                return host.sandboxRunner.networkAllowed();
            }
            @Override public void setInternetAllowed(
                    boolean allowed) {
                // Embutido: permissoes sao prefs do
                // projeto, entao o live ja persiste.
                host.sandboxRunner
                        .setNetworkAllowedLive(allowed);
            }
            @Override public boolean networkGuardActive() {
                return host.sandboxRunner
                        .networkGuardActive();
            }
            @Override public List<String> recentLogLines() {
                if (host.project == null) {
                    return java.util.Collections
                            .emptyList();
                }
                return com.opus.engine.DebugInjector
                        .tailLogLines(host.activity,
                                host.project.dir,
                                host.project.config
                                        .packageName, 30);
            }
        });
    }

    private final Choreographer.FrameCallback frameCallback =
            new Choreographer.FrameCallback() {
                @Override public void doFrame(long frameTimeNs) {
                    if (!collecting) return;
                    long nowMs = frameTimeNs / 1000000L;
                    frameStamps.addLast(nowMs);
                    while (!frameStamps.isEmpty()
                            && nowMs - frameStamps.peekFirst() > 1000) {
                        frameStamps.pollFirst();
                    }
                    if (lastFrameNs != 0) {
                        float ms = (frameTimeNs - lastFrameNs) / 1000000f;
                        if (ms > 0 && ms < 1000) {
                            frameMs.addLast(ms);
                            while (frameMs.size() > 120) frameMs.pollFirst();
                            totalFrames++;
                            if (ms > 32f) jankFrames++;
                        }
                    }
                    lastFrameNs = frameTimeNs;
                    Choreographer.getInstance().postFrameCallback(this);
                }
            };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!collecting) return;
            sample();
            if (cardOpen) refreshCard();
            handler.postDelayed(this, 500);
        }
    };

    /** Começa a coletar (tela cheia aberta). */
    public void start() {
        long startedAt = source.startedAtMs();
        if (startedAt != sessionStartedAt) {
            // Sessão nova: histórico antigo não vale mais.
            sessionStartedAt = startedAt;
            frameStamps.clear();
            frameMs.clear();
            fpsHistory.clear();
            memHistory.clear();
            totalFrames = 0;
            jankFrames = 0;
            lastFrameNs = 0;
        }
        if (collecting) return;
        collecting = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
        handler.post(ticker);
    }

    /** Para de coletar (tela cheia fechada). Dados ficam. */
    public void stop() {
        collecting = false;
        cardOpen = false;
        handler.removeCallbacks(ticker);
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    public void setCardOpen(boolean open) {
        cardOpen = open;
        if (open) refreshCard();
    }

    float currentFps() {
        return frameStamps.size();
    }

    void sample() {
        fpsHistory.add(currentFps());
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        memHistory.add(used / 1048576f);
        while (fpsHistory.size() > 120) fpsHistory.remove(0);
        while (memHistory.size() > 120) memHistory.remove(0);
    }

    final PreviewDiagnosticsCard card =
            new PreviewDiagnosticsCard(this);

    /** Card de diagnostico, montado a cada abertura. */
    public View buildCard(Context ctx) {
        return card.buildCard(ctx);
    }

    void refreshCard() {
        card.refreshCard();
    }
}
