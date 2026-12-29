package com.opus.ide.plugins;

import com.opus.ide.screens.editor.sora.syntax.LineTokenizer;
import com.opus.ide.screens.editor.sora.syntax.SyntaxState;
import com.opus.ide.screens.editor.sora.syntax.SyntaxToken;
import com.opus.ide.screens.editor.sora.syntax.TokenType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;

/**
 * Colorizador generico das linguagens de plugin: aplica
 * as regex registradas linha a linha, reusando as
 * categorias/estilos existentes do editor.
 *
 * Regra lenta nao trava o editor: a linha entra num
 * CharSequence com orcamento de acessos — regex
 * catastrofica (backtracking) estoura o orcamento, a
 * regra e abandonada naquela linha e o resto segue.
 * Tetos tambem de tamanho de linha e de matches.
 *
 * Prioridade: na sobreposicao, a regra declarada antes
 * ganha; empate de inicio, o match mais longo ganha.
 * Sem estado entre linhas (comentario de bloco de
 * plugin nao atravessa linha — limite declarado).
 */
final class PluginSyntaxTokenizer implements LineTokenizer {

    private static final int MAX_LINE_LENGTH = 4000;
    private static final int MAX_MATCHES = 512;

    private final List<PluginSyntaxRegistry.Rule> rules;

    PluginSyntaxTokenizer(
            List<PluginSyntaxRegistry.Rule> rules) {
        this.rules = rules;
    }

    private static final class Hit {
        final int start;
        final int end;
        final int priority;
        final TokenType type;

        Hit(int start, int end, int priority, TokenType type) {
            this.start = start;
            this.end = end;
            this.priority = priority;
            this.type = type;
        }
    }

    @Override
    public Result tokenize(CharSequence line,
            SyntaxState state) {
        List<SyntaxToken> tokens = new ArrayList<SyntaxToken>();
        if (line == null || line.length() == 0
                || line.length() > MAX_LINE_LENGTH) {
            tokens.add(new SyntaxToken(0, TokenType.NORMAL));
            return new Result(SyntaxState.INITIAL, tokens);
        }
        List<Hit> hits = new ArrayList<Hit>();
        for (int i = 0; i < rules.size()
                && hits.size() < MAX_MATCHES; i++) {
            PluginSyntaxRegistry.Rule rule = rules.get(i);
            try {
                Matcher matcher = rule.pattern.matcher(
                        new PluginSyntaxBoundedText(line));
                while (matcher.find()
                        && hits.size() < MAX_MATCHES) {
                    int start = matcher.start();
                    int end = matcher.end();
                    if (end <= start) {
                        // Match vazio nao pinta nada e pode
                        // girar pra sempre: pula um caractere.
                        if (end >= line.length()) break;
                        matcher.region(end + 1, line.length());
                        continue;
                    }
                    hits.add(new Hit(start, end, i, rule.type));
                }
            } catch (Throwable ignored) {
                // Orcamento estourado ou regex problematica:
                // abandona a regra nesta linha, sem travar.
            }
        }
        Collections.sort(hits, new Comparator<Hit>() {
            @Override public int compare(Hit a, Hit b) {
                if (a.start != b.start) {
                    return a.start - b.start;
                }
                if (a.priority != b.priority) {
                    return a.priority - b.priority;
                }
                return b.end - a.end;
            }
        });
        int coveredUntil = 0;
        for (Hit hit : hits) {
            if (hit.start < coveredUntil) continue;
            if (hit.start > coveredUntil) {
                addToken(tokens, coveredUntil, TokenType.NORMAL);
            }
            addToken(tokens, hit.start, hit.type);
            coveredUntil = hit.end;
        }
        if (coveredUntil < line.length()) {
            addToken(tokens, coveredUntil, TokenType.NORMAL);
        }
        if (tokens.isEmpty()) {
            tokens.add(new SyntaxToken(0, TokenType.NORMAL));
        }
        return new Result(SyntaxState.INITIAL, tokens);
    }

    private static void addToken(List<SyntaxToken> tokens,
            int column, TokenType type) {
        if (!tokens.isEmpty()) {
            SyntaxToken last = tokens.get(tokens.size() - 1);
            if (last.column == column) {
                tokens.set(tokens.size() - 1,
                        new SyntaxToken(column, type));
                return;
            }
            if (last.type == type) return;
        }
        tokens.add(new SyntaxToken(column, type));
    }
}
