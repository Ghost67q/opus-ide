package com.opus.ide.screens.editor.sora.syntax;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Colorizador de CMakeLists.txt/.cmake: comandos, variáveis
 * ${...}, strings, comentários # e palavras de controle.
 */
public final class CMakeTokenizer implements LineTokenizer {

    private static final Set<String> COMMANDS =
            new HashSet<String>(Arrays.asList(
                    "cmake_minimum_required", "project", "set",
                    "unset", "option", "if", "elseif", "else",
                    "endif", "foreach", "endforeach", "while",
                    "endwhile", "function", "endfunction", "macro",
                    "endmacro", "return", "add_library",
                    "add_executable", "add_subdirectory",
                    "target_sources", "target_include_directories",
                    "target_compile_definitions",
                    "target_compile_options",
                    "target_compile_features",
                    "target_link_libraries",
                    "target_link_directories",
                    "target_link_options", "include_directories",
                    "add_compile_definitions", "add_definitions",
                    "add_compile_options", "link_directories",
                    "find_package", "find_library", "find_path",
                    "fetchcontent_declare",
                    "fetchcontent_makeavailable", "include",
                    "list", "string", "file", "message",
                    "set_target_properties", "add_dependencies",
                    "add_custom_target", "add_custom_command",
                    "configure_file", "install"));
    private static final Set<String> KEYWORDS =
            new HashSet<String>(Arrays.asList(
                    "SHARED", "STATIC", "MODULE", "INTERFACE",
                    "IMPORTED", "ALIAS", "PUBLIC", "PRIVATE",
                    "REQUIRED", "QUIET", "COMPONENTS", "NAMES",
                    "GIT_REPOSITORY", "GIT_TAG", "URL", "ON",
                    "OFF", "TRUE", "FALSE", "AND", "OR", "NOT",
                    "DEFINED", "EXISTS", "TARGET", "STREQUAL",
                    "CACHE", "PARENT_SCOPE", "PROPERTIES"));

    @Override
    public Result tokenize(CharSequence line, SyntaxState state) {
        List<SyntaxToken> tokens = new ArrayList<SyntaxToken>();
        int length = line.length();
        int i = 0;
        while (i < length) {
            char c = line.charAt(i);
            if (c == '#') {
                tokens.add(new SyntaxToken(i,
                        TokenType.COMMENT));
                break;
            }
            if (c == '"') {
                int end = i + 1;
                while (end < length && line.charAt(end) != '"') {
                    if (line.charAt(end) == '\\') end++;
                    end++;
                }
                end = Math.min(length, end + 1);
                tokens.add(new SyntaxToken(i,
                        TokenType.STRING));
                tokens.add(new SyntaxToken(end,
                        TokenType.NORMAL));
                i = end;
                continue;
            }
            if (c == '$' && i + 1 < length
                    && line.charAt(i + 1) == '{') {
                int end = line.toString().indexOf('}', i);
                end = end < 0 ? length : end + 1;
                tokens.add(new SyntaxToken(i,
                        TokenType.ANNOTATION));
                tokens.add(new SyntaxToken(end,
                        TokenType.NORMAL));
                i = end;
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                int end = i;
                while (end < length) {
                    char ch = line.charAt(end);
                    if (Character.isLetterOrDigit(ch) || ch == '_'
                            || ch == '-' || ch == '.'
                            || ch == ':' || ch == '/') {
                        end++;
                    } else {
                        break;
                    }
                }
                String word = line.subSequence(i, end).toString();
                String lower = word.toLowerCase(
                        java.util.Locale.US);
                TokenType type = COMMANDS.contains(lower)
                        ? TokenType.FUNCTION
                        : KEYWORDS.contains(word)
                                ? TokenType.KEYWORD
                                : word.equals(word.toUpperCase(
                                        java.util.Locale.US))
                                        && word.length() > 2
                                        ? TokenType.PROPERTY
                                        : TokenType.NORMAL;
                if (type != TokenType.NORMAL) {
                    tokens.add(new SyntaxToken(i, type));
                    tokens.add(new SyntaxToken(end,
                            TokenType.NORMAL));
                }
                i = end;
                continue;
            }
            if (Character.isDigit(c)) {
                int end = i;
                while (end < length) {
                    char ch = line.charAt(end);
                    if (Character.isDigit(ch) || ch == '.') end++;
                    else break;
                }
                tokens.add(new SyntaxToken(i,
                        TokenType.NUMBER));
                tokens.add(new SyntaxToken(end,
                        TokenType.NORMAL));
                i = end;
                continue;
            }
            i++;
        }
        return new Result(SyntaxState.INITIAL, tokens);
    }
}
