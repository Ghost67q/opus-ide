package com.opus.engine.web.window;

/** Acoes que a janela devolve ao motor. Sempre chamadas na thread principal. */
public interface WindowHost {
    void onMinimize(String instanceId);

    void onRestore(String instanceId);

    void onReload(String instanceId);

    void onClose(String instanceId);
}
