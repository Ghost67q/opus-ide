package com.opus.engine.sandbox;

import android.content.Intent;

import java.util.HashSet;
import java.util.Set;

/**
 * Log de contencao da sessao: dedupe 1x por chave,
 * console so pro que muda decisao, resto caixa-preta.
 */
final class SandboxContextLog {

    final SandboxContext ctx;

    SandboxContextLog(SandboxContext ctx) {
        this.ctx = ctx;
    }

    static final Set<String> CONTAINED_LOGGED =
            new HashSet<String>();

    /** Nova sessao: contencao volta a aparecer no console
     *  (dedupe e por sessao, nao pra sempre). */
    public static void resetContainmentLog() {
        synchronized (CONTAINED_LOGGED) {
            CONTAINED_LOGGED.clear();
        }
    }

    /**
     * Contencao sem host (fallback): 1x por tipo+action
     * no console — API que o app chama e recebe nada tem
     * que aparecer pra quem testa. Com host, quem decide
     * console x caixa-preta e logContainedOnce abaixo.
     */
    void logContained(String what, Intent intent) {
        String action = intent == null ? ""
                : String.valueOf(intent.getAction());
        if (action.contains("DEBUG_EVENT")) return;
        synchronized (CONTAINED_LOGGED) {
            if (!CONTAINED_LOGGED.add(what + "|" + action)) return;
        }
        String line = what + " contido no preview: " + intent;
        if (ctx.shared.host != null) ctx.shared.host.log(line);
        else android.util.Log.i("OpusSandbox", line);
    }

    void logContainedService(String name) {
        logContainedOnce("service|" + name,
                "getSystemService(" + name
                        + ") contido no preview: stub local "
                        + "da sessao (nao age no aparelho/IDE; "
                        + "consultas respondem como app "
                        + "instalado, acao fica local)");
    }

    /**
     * Log de contencao 1x por chave na sessao. Console so
     * pra aviso que muda decisao ou erro: permissao/rede/
     * localizacao negada pelo toggle (usuario pode ligar),
     * servico/stub que nao materializou e volta null,
     * tema/assets que falharam, provider barrado pelo
     * toggle ou negado pra IDE, visibilidade de pacote.
     * Contencao que funciona (stub local por servico,
     * ponte limitada, alarme/job/notificacao locais,
     * permissao normal concedida...) e detalhe: vai so
     * pra caixa-preta, 1x por chave — getSystemService
     * contido por servico nao despeja mais no console,
     * mas continua gravado pra diagnostico.
     */
    void logContainedOnce(String key, String line) {
        synchronized (CONTAINED_LOGGED) {
            if (!CONTAINED_LOGGED.add(key)) return;
        }
        if (ctx.shared.host == null) {
            android.util.Log.i("OpusSandbox", line);
        } else if (isConsoleContainment(key)) {
            ctx.shared.host.log(line);
        } else {
            ctx.shared.host.detail(line);
        }
    }

    private static boolean isConsoleContainment(String key) {
        return key.startsWith("perm-denied|")
                || key.startsWith("service-null|")
                || key.startsWith("service-stub-fail|")
                || key.startsWith("service-method-fail|")
                || key.startsWith("theme-apply|")
                || key.startsWith("cr-gated|")
                || key.startsWith("cr-security|")
                || key.startsWith("pm-visibility|")
                || key.startsWith("pm-query-visibility|")
                || key.equals("assets-reopen-fail")
                || key.equals("guest-decor-no-title-fail")
                || key.equals("alarm-fire-fail")
                || key.equals("location-toggle")
                || key.startsWith("env-toggle|");
    }
}
