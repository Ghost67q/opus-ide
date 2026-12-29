package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import io.github.rosemoe.sora.lang.analysis.AsyncIncrementalAnalyzeManager;
import io.github.rosemoe.sora.lang.styling.CodeBlock;
import io.github.rosemoe.sora.lang.styling.Span;
import io.github.rosemoe.sora.text.Content;

/**
 * Liga os colorizadores ao analisador incremental do
 * Sora, o mesmo mecanismo do módulo Java: só a linha
 * editada (e as seguintes, se o estado mudar) é
 * recolorida, em segundo plano. Arquivo grande não
 * trava a digitação.
 */
public final class SyntaxAnalyzeManager extends
        AsyncIncrementalAnalyzeManager<SyntaxState, SyntaxToken> {

    private final LineTokenizer tokenizer;

    public SyntaxAnalyzeManager(SyntaxKind kind) {
        switch (kind) {
            case XML:
                tokenizer = new XmlTokenizer();
                break;
            case JSON:
                tokenizer = new JsonTokenizer();
                break;
            case CMAKE:
                tokenizer = new CMakeTokenizer();
                break;
            default:
                tokenizer = new CLikeTokenizer(kind);
                break;
        }
    }

    /** Tokenizador pronto (linguagem registrada por plugin). */
    public SyntaxAnalyzeManager(LineTokenizer tokenizer) {
        this.tokenizer = tokenizer;
    }

    @Override
    public SyntaxState getInitialState() {
        return SyntaxState.INITIAL;
    }

    @Override
    public boolean stateEquals(SyntaxState a, SyntaxState b) {
        return Objects.equals(a, b);
    }

    @Override
    public LineTokenizeResult<SyntaxState, SyntaxToken>
            tokenizeLine(CharSequence line, SyntaxState state,
                    int lineIndex) {
        LineTokenizer.Result result =
                tokenizer.tokenize(line, state);
        return new LineTokenizeResult<>(
                result.state, result.tokens);
    }

    @Override
    public List<Span> generateSpansForLine(
            LineTokenizeResult<SyntaxState, SyntaxToken> result) {
        return SyntaxStyles.toSpans(result.tokens);
    }

    @Override
    public List<CodeBlock> computeBlocks(Content content,
            CodeBlockAnalyzeDelegate delegate) {
        // Sem blocos próprios: guia de indentação segue o
        // comportamento atual dessas linguagens.
        return new ArrayList<>();
    }
}
