package com.opus.ide.screens.editor.sora.syntax;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Palavras-chave e tipos básicos por linguagem. */
public final class Keywords {

    private Keywords() {}

    private static Set<String> set(String... words) {
        return new HashSet<>(Arrays.asList(words));
    }

    public static final Set<String> C_KEYWORDS = set(
            "if", "else", "for", "while", "do", "switch",
            "case", "default", "break", "continue", "return",
            "goto", "sizeof", "typedef", "struct", "union",
            "enum", "static", "extern", "const", "volatile",
            "inline", "restrict", "register", "auto", "signed",
            "unsigned", "void", "char", "short", "int", "long",
            "float", "double", "_Bool", "_Complex", "NULL",
            "true", "false");

    public static final Set<String> CPP_KEYWORDS = set(
            "if", "else", "for", "while", "do", "switch",
            "case", "default", "break", "continue", "return",
            "goto", "sizeof", "typedef", "struct", "union",
            "enum", "static", "extern", "const", "constexpr",
            "consteval", "constinit", "volatile", "inline",
            "virtual", "override", "final", "class", "public",
            "private", "protected", "friend", "template",
            "typename", "namespace", "using", "new", "delete",
            "this", "nullptr", "true", "false", "throw",
            "try", "catch", "noexcept", "operator", "auto",
            "decltype", "static_cast", "dynamic_cast",
            "reinterpret_cast", "const_cast", "concept",
            "requires", "co_await", "co_return", "co_yield",
            "mutable", "explicit", "export", "register",
            "thread_local", "alignas", "alignof", "asm",
            "signed", "unsigned", "void", "char", "char8_t",
            "char16_t", "char32_t", "wchar_t", "short", "int",
            "long", "float", "double", "bool");

    public static final Set<String> KOTLIN_KEYWORDS = set(
            "fun", "val", "var", "class", "object",
            "interface", "enum", "sealed", "data", "inner",
            "companion", "init", "constructor", "if", "else",
            "when", "for", "while", "do", "return", "break",
            "continue", "try", "catch", "finally", "throw",
            "is", "as", "in", "out", "import", "package",
            "public", "private", "protected", "internal",
            "open", "final", "abstract", "override",
            "suspend", "inline", "noinline", "crossinline",
            "reified", "lateinit", "by", "delegate", "get",
            "set", "field", "property", "receiver", "param",
            "typealias", "typeof", "where", "this", "super",
            "null", "true", "false", "it");

    /** Tipos primitivos e comuns, coloridos como tipo. */
    public static final Set<String> TYPE_NAMES = set(
            "void", "char", "short", "int", "long", "float",
            "double", "bool", "unsigned", "signed", "size_t",
            "ssize_t", "ptrdiff_t", "int8_t", "int16_t",
            "int32_t", "int64_t", "uint8_t", "uint16_t",
            "uint32_t", "uint64_t", "uintptr_t", "intptr_t",
            "char8_t", "char16_t", "char32_t", "wchar_t",
            "string", "String", "Int", "Long", "Short",
            "Byte", "Float", "Double", "Boolean", "Char",
            "Unit", "Any", "Nothing", "List", "Map", "Set",
            "Array", "Pair", "Triple");
}
