package com.opus.engine.update;

import java.util.ArrayList;
import java.util.List;

/**
 * Markdown da release virando blocos simples pra UI:
 * titulo, item de lista, paragrafo e codigo. Sem HTML,
 * sem imagem, link vira o texto dele.
 */
public final class ChangelogMarkdown {

    public static final int HEADING = 1;
    public static final int BULLET = 2;
    public static final int PARAGRAPH = 3;
    public static final int CODE = 4;

    public static final class Block {
        public final int type;
        public final int level;
        public final String text;

        Block(int type, int level, String text) {
            this.type = type;
            this.level = level;
            this.text = text;
        }
    }

    private ChangelogMarkdown() {}

    public static List<Block> parse(String markdown) {
        List<Block> blocks = new ArrayList<>();
        if (markdown == null) return blocks;
        StringBuilder paragraph = new StringBuilder();
        StringBuilder code = null;
        for (String raw : markdown.replace("\r\n", "\n").split("\n", -1)) {
            String line = raw.trim();
            if (line.startsWith("```")) {
                flushParagraph(blocks, paragraph);
                if (code == null) {
                    code = new StringBuilder();
                } else {
                    blocks.add(new Block(CODE, 0, code.toString().trim()));
                    code = null;
                }
                continue;
            }
            if (code != null) {
                code.append(raw).append('\n');
                continue;
            }
            if (line.isEmpty() || line.equals("---") || line.equals("***")) {
                flushParagraph(blocks, paragraph);
                continue;
            }
            int hashes = 0;
            while (hashes < line.length() && line.charAt(hashes) == '#') {
                hashes++;
            }
            if (hashes > 0 && hashes < line.length()
                    && line.charAt(hashes) == ' ') {
                flushParagraph(blocks, paragraph);
                blocks.add(new Block(HEADING, Math.min(hashes, 3),
                        inline(line.substring(hashes + 1))));
                continue;
            }
            String bullet = bulletText(line);
            if (bullet != null) {
                flushParagraph(blocks, paragraph);
                blocks.add(new Block(BULLET, 0, inline(bullet)));
                continue;
            }
            if (line.startsWith(">")) line = line.substring(1).trim();
            if (paragraph.length() > 0) paragraph.append(' ');
            paragraph.append(inline(line));
        }
        flushParagraph(blocks, paragraph);
        if (code != null && code.toString().trim().length() > 0) {
            blocks.add(new Block(CODE, 0, code.toString().trim()));
        }
        return blocks;
    }

    private static void flushParagraph(List<Block> blocks,
                                       StringBuilder paragraph) {
        String text = paragraph.toString().trim();
        paragraph.setLength(0);
        if (!text.isEmpty()) blocks.add(new Block(PARAGRAPH, 0, text));
    }

    private static String bulletText(String line) {
        if (line.startsWith("- ") || line.startsWith("* ")
                || line.startsWith("+ ")) {
            String text = line.substring(2).trim();
            if (text.startsWith("[ ] ") || text.startsWith("[x] ")
                    || text.startsWith("[X] ")) {
                text = text.substring(4).trim();
            }
            return text;
        }
        int dot = line.indexOf(". ");
        if (dot > 0 && dot <= 3) {
            for (int i = 0; i < dot; i++) {
                if (!Character.isDigit(line.charAt(i))) return null;
            }
            return line.substring(dot + 2).trim();
        }
        return null;
    }

    /** Remove marcacao inline mantendo o texto legivel. */
    static String inline(String text) {
        String out = text;
        out = out.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "");
        out = out.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        out = out.replace("**", "").replace("__", "");
        out = out.replace("`", "");
        out = out.replaceAll("(?<!\\w)\\*([^*]+)\\*(?!\\w)", "$1");
        out = out.replaceAll("(?<!\\w)_([^_]+)_(?!\\w)", "$1");
        return out.trim();
    }
}
