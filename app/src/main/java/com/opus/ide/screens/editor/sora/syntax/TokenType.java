package com.opus.ide.screens.editor.sora.syntax;

/**
 * Categoria de um trecho colorido. A cor de verdade não
 * mora aqui: SyntaxStyles traduz cada categoria para um
 * ID do esquema do editor, que o EditorThemeAdapter
 * preenche com o tema nativo da IDE.
 */
public enum TokenType {
    NORMAL, KEYWORD, TYPE, STRING, NUMBER, COMMENT,
    ANNOTATION, FUNCTION, OPERATOR, TAG, ATTRIBUTE,
    VALUE, PROPERTY
}
