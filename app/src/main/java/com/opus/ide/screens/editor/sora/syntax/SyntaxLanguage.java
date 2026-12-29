package com.opus.ide.screens.editor.sora.syntax;

import io.github.rosemoe.sora.lang.EmptyLanguage;
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager;

/**
 * Linguagem do Sora para o sistema próprio de cores.
 * Herda o comportamento vazio (sem autocompletar nem
 * formatador novo) e troca só a análise de cores.
 */
public final class SyntaxLanguage extends EmptyLanguage {

    // Instância única, igual ao JavaLanguage oficial: o
    // Sora chama getAnalyzeManager() várias vezes (receiver,
    // reset, insert/delete) e todas precisam cair no mesmo
    // analisador — um novo por chamada nunca recebe o
    // texto e nenhuma cor aparece.
    private final SyntaxAnalyzeManager manager;

    public SyntaxLanguage(SyntaxKind kind) {
        this.manager = new SyntaxAnalyzeManager(kind);
    }

    /** Linguagem de plugin: tokenizador generico de regex. */
    public SyntaxLanguage(LineTokenizer tokenizer) {
        this.manager = new SyntaxAnalyzeManager(tokenizer);
    }

    @Override
    public AnalyzeManager getAnalyzeManager() {
        return manager;
    }
}
