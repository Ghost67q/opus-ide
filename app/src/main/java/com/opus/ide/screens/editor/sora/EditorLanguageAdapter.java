package com.opus.ide.screens.editor.sora;

import android.content.Context;

import java.io.File;
import java.util.Locale;

import com.opus.ide.plugins.PluginSyntaxRegistry;
import com.opus.ide.screens.editor.sora.syntax.LineTokenizer;
import com.opus.ide.screens.editor.sora.syntax.SyntaxKind;
import com.opus.ide.screens.editor.sora.syntax.SyntaxLanguage;

import io.github.rosemoe.sora.lang.EmptyLanguage;
import io.github.rosemoe.sora.lang.Language;
import io.github.rosemoe.sora.langs.java.JavaLanguage;

/**
 * Escolhe a linguagem do Sora pelo arquivo aberto.
 *
 * Java usa o módulo oficial language-java (highlight
 * incremental, autocompletar de identificadores, indentação
 * e pares de delimitadores). C, C++, Kotlin, XML e JSON
 * usam o sistema próprio de cores da IDE (pacote syntax),
 * que pinta pelos IDs do esquema do editor — ou seja,
 * pelo tema nativo, sem cor fixa. Os outros formatos
 * editáveis usam a linguagem vazia, sem highlight.
 */
public final class EditorLanguageAdapter {

    private EditorLanguageAdapter() {}

    public static Language forFile(File file,
            boolean highlightEnabled,
            boolean syntaxColorEnabled) {
        return forFile(null, file, highlightEnabled,
                syntaxColorEnabled);
    }

    /**
     * Com contexto, extensao sem linguagem da casa cai
     * nas cores registradas por plugin
     * (editor.registerSyntax, registro persistido).
     * Linguagem da casa sempre ganha: plugin nao
     * sequestra .java/.kt/.xml etc.
     */
    public static Language forFile(Context ctx, File file,
            boolean highlightEnabled,
            boolean syntaxColorEnabled) {
        if (file == null || !highlightEnabled) {
            return new EmptyLanguage();
        }
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".java")) {
            return new JavaLanguage();
        }
        SyntaxKind kind = syntaxColorEnabled
                ? kindOf(name) : null;
        if (kind != null) return new SyntaxLanguage(kind);
        if (ctx != null && syntaxColorEnabled) {
            LineTokenizer tokenizer = PluginSyntaxRegistry
                    .tokenizerFor(ctx, file.getName());
            if (tokenizer != null) {
                return new SyntaxLanguage(tokenizer);
            }
        }
        return new EmptyLanguage();
    }

    private static SyntaxKind kindOf(String name) {
        if (name.endsWith(".c") || name.endsWith(".h")) {
            return SyntaxKind.C;
        }
        if (name.endsWith(".cpp") || name.endsWith(".cc")
                || name.endsWith(".cxx") || name.endsWith(".c++")
                || name.endsWith(".cp") || name.endsWith(".hpp")
                || name.endsWith(".hh") || name.endsWith(".hxx")
                || name.endsWith(".h++") || name.endsWith(".ipp")
                || name.endsWith(".inl") || name.endsWith(".tpp")
                || name.endsWith(".cu") || name.endsWith(".cuh")) {
            return SyntaxKind.CPP;
        }
        if (name.endsWith(".kt") || name.endsWith(".kts")) {
            return SyntaxKind.KOTLIN;
        }
        if (name.equals("cmakelists.txt")
                || name.endsWith(".cmake")) {
            return SyntaxKind.CMAKE;
        }
        if (name.endsWith(".xml")) return SyntaxKind.XML;
        if (name.endsWith(".json")) return SyntaxKind.JSON;
        return null;
    }

    /** Prefixo de comentário de linha do formato, ou null. */
    public static String lineCommentPrefix(File file) {
        if (file == null) return null;
        String name = file.getName().toLowerCase(Locale.US);
        if (name.endsWith(".java") || name.endsWith(".kt")
                || name.endsWith(".kts") || name.endsWith(".js")
                || name.endsWith(".ts") || name.endsWith(".css")
                || name.endsWith(".gradle") || name.endsWith(".c")
                || name.endsWith(".h") || name.endsWith(".cpp")
                || name.endsWith(".cc") || name.endsWith(".cxx")
                || name.endsWith(".c++") || name.endsWith(".cp")
                || name.endsWith(".hpp") || name.endsWith(".hh")
                || name.endsWith(".hxx") || name.endsWith(".h++")
                || name.endsWith(".ipp") || name.endsWith(".inl")
                || name.endsWith(".tpp") || name.endsWith(".cu")
                || name.endsWith(".cuh") || name.endsWith(".rs")
                || name.endsWith(".go") || name.endsWith(".php")
                || name.endsWith(".dart")) {
            return "//";
        }
        if (name.endsWith(".py") || name.endsWith(".sh")
                || name.endsWith(".yml") || name.endsWith(".yaml")
                || name.endsWith(".properties")
                || name.endsWith(".toml") || name.equals(".gitignore")
                || name.equals("cmakelists.txt")
                || name.endsWith(".cmake")) {
            return "#";
        }
        return null;
    }
}
