package com.opus.ui.components;

import java.util.ArrayList;
import java.util.List;

/**
 * Buffer de terminal ANSI (parser real, Java puro, sem
 * Android): alimenta chunks de stdout/stderr e mantem as
 * linhas com estilo por celula, pra ConsoleView renderizar
 * spans. Escape incompleto no fim de um chunk fica no
 * estado do parser e completa no chunk seguinte.
 *
 * Suporta: SGR (cores 30-37/40-47, brilhantes 90-97/
 * 100-107, 256 cores e RGB 38;5/38;2, bold, dim, italic,
 * underline, inverse e resets parciais), \r (progresso na
 * mesma linha, sobrescreve celulas), \b, \t, CSI K/J
 * (apagar linha/tela), cursor H/f/A/B/C/D/E/F/G/d, X/P/@
 * (apagar/inserir caracteres), L/M (linhas), OSC (titulo,
 * hyperlink: consumido e ignorado), charset ESC ( ) e
 * save/restore ESC 7/8, reset ESC c.
 *
 * Sem PTY o \n vale como quebra de linha completa (o pipe
 * nao faz ONLCR). Modos privados (?1049 tela alternativa
 * de vim/htop) sao consumidos sem efeito: nao ha terminal
 * fullscreen, e a UI declara isso.
 *
 * Teto: MAX_LINES linhas e MAX_CHARS celulas; o excedente
 * antigo sai pela frente (a linha atual nunca e podada).
 */
public final class AnsiText {

    public static final int MAX_LINES = 1500;
    public static final int MAX_CHARS = 160000;
    private static final int MAX_COLS = 4000;

    /** Trecho contiguo de mesmo estilo. fg/bg: -1 padrao,
     *  senao 0xRRGGBB. */
    public static final class Run {
        public final String text;
        public final int fg;
        public final int bg;
        public final boolean bold;
        public final boolean dim;
        public final boolean italic;
        public final boolean underline;
        public final boolean inverse;

        Run(String text, Cell style) {
            this.text = text;
            this.fg = style.fg;
            this.bg = style.bg;
            this.bold = style.bold;
            this.dim = style.dim;
            this.italic = style.italic;
            this.underline = style.underline;
            this.inverse = style.inverse;
        }
    }

    private static final class Cell {
        char ch = ' ';
        int fg = -1;
        int bg = -1;
        boolean bold;
        boolean dim;
        boolean italic;
        boolean underline;
        boolean inverse;

        Cell copy() {
            Cell c = new Cell();
            c.ch = ch;
            c.fg = fg;
            c.bg = bg;
            c.bold = bold;
            c.dim = dim;
            c.italic = italic;
            c.underline = underline;
            c.inverse = inverse;
            return c;
        }

        boolean sameStyle(Cell other) {
            return fg == other.fg && bg == other.bg
                    && bold == other.bold && dim == other.dim
                    && italic == other.italic
                    && underline == other.underline
                    && inverse == other.inverse;
        }
    }

    private enum Mode { NORMAL, ESC, CSI, OSC, OSC_ESC, CHARSET }

    private final List<List<Cell>> lines =
            new ArrayList<List<Cell>>();
    private final Cell style = new Cell();
    private Cell savedStyle;
    private int cursorRow;
    private int cursorCol;
    private int savedRow;
    private int savedCol;
    private int totalChars;
    private Mode mode = Mode.NORMAL;
    private final StringBuilder csi = new StringBuilder();

    public AnsiText() {
        lines.add(new ArrayList<Cell>());
    }

    public synchronized void clear() {
        lines.clear();
        lines.add(new ArrayList<Cell>());
        cursorRow = 0;
        cursorCol = 0;
        totalChars = 0;
        mode = Mode.NORMAL;
        csi.setLength(0);
        resetStyle();
    }

    /**
     * Limpa o conteudo mantendo a linha atual do cursor
     * (o prompt, quando o shell esta esperando): limpar
     * o terminal nao apaga o path. Devolve o texto puro
     * da linha mantida, pra quem guarda o replay.
     */
    public synchronized String clearKeepingLastLine() {
        List<Cell> kept = new ArrayList<Cell>();
        int row = Math.max(0, Math.min(cursorRow,
                lines.size() - 1));
        if (!lines.isEmpty()) kept.addAll(lines.get(row));
        StringBuilder plain = new StringBuilder();
        for (Cell cell : kept) plain.append(cell.ch);
        lines.clear();
        lines.add(kept);
        cursorRow = 0;
        cursorCol = Math.min(cursorCol, kept.size());
        savedRow = 0;
        savedCol = 0;
        totalChars = kept.size();
        mode = Mode.NORMAL;
        csi.setLength(0);
        resetStyle();
        return plain.toString();
    }

    public synchronized boolean isEmpty() {
        return totalChars == 0;
    }

    public synchronized int lineCount() {
        return lines.size();
    }

    public synchronized int charCount() {
        return totalChars;
    }

    public synchronized void feed(String text) {
        if (text == null || text.isEmpty()) return;
        for (int i = 0; i < text.length(); i++) {
            feedChar(text.charAt(i));
        }
        prune();
    }

    private void feedChar(char ch) {
        switch (mode) {
            case ESC:
                feedEsc(ch);
                return;
            case CSI:
                feedCsi(ch);
                return;
            case OSC:
                if (ch == 0x07) {
                    mode = Mode.NORMAL;
                } else if (ch == 0x1B) {
                    mode = Mode.OSC_ESC;
                }
                return;
            case OSC_ESC:
                // ST = ESC \; qualquer outro byte tambem
                // encerra a OSC (nunca vaza pra tela).
                mode = Mode.NORMAL;
                if (ch != '\\') feedChar(ch);
                return;
            case CHARSET:
                mode = Mode.NORMAL;
                return;
            default:
                feedNormal(ch);
        }
    }

    private void feedNormal(char ch) {
        if (ch == 0x1B) {
            mode = Mode.ESC;
        } else if (ch == '\n' || ch == 0x0B || ch == 0x0C) {
            newline();
        } else if (ch == '\r') {
            cursorCol = 0;
        } else if (ch == '\b') {
            if (cursorCol > 0) cursorCol--;
        } else if (ch == '\t') {
            int next = ((cursorCol / 8) + 1) * 8;
            while (cursorCol < next) putChar(' ');
        } else if (ch < 0x20 || ch == 0x7F) {
            // BEL, NUL e demais controles: sem efeito.
        } else {
            putChar(ch);
        }
    }

    private void feedEsc(char ch) {
        mode = Mode.NORMAL;
        switch (ch) {
            case '[':
                csi.setLength(0);
                mode = Mode.CSI;
                break;
            case ']':
                mode = Mode.OSC;
                break;
            case '(':
            case ')':
            case '*':
            case '+':
            case '#':
                mode = Mode.CHARSET;
                break;
            case '7':
                savedRow = cursorRow;
                savedCol = cursorCol;
                savedStyle = style.copy();
                break;
            case '8':
                cursorRow = clampRow(savedRow);
                cursorCol = Math.max(0, savedCol);
                if (savedStyle != null) copyStyle(savedStyle);
                break;
            case 'c':
                clear();
                break;
            case 'D':
                newline();
                break;
            case 'E':
                newline();
                break;
            case 'M':
                if (cursorRow > 0) cursorRow--;
                break;
            default:
                // =, >, e demais ESC de um byte: ignorados.
                break;
        }
    }

    private void feedCsi(char ch) {
        if (ch >= 0x40 && ch <= 0x7E) {
            mode = Mode.NORMAL;
            applyCsi(csi.toString(), ch);
            csi.setLength(0);
        } else if (ch == 0x1B) {
            // Escape novo aborta o CSI incompleto.
            csi.setLength(0);
            mode = Mode.ESC;
        } else if (csi.length() < 64) {
            csi.append(ch);
        }
    }


    private void applyCsi(String params, char fin) {
        boolean priv = params.startsWith("?");
        String body = priv ? params.substring(1) : params;
        // Intermediarios (espaco, !, ", $...) nao mudam o
        // sentido dos comandos que tratamos.
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if ((c >= '0' && c <= '9') || c == ';' || c == ':') {
                clean.append(c);
            }
        }
        int[] p = parseParams(clean.toString());
        int n = p.length > 0 && p[0] > 0 ? p[0] : 1;
        switch (fin) {
            case 'm':
                if (!priv) applySgr(p);
                break;
            case 'K':
                eraseInLine(p.length > 0 ? p[0] : 0);
                break;
            case 'J':
                eraseInDisplay(p.length > 0 ? p[0] : 0);
                break;
            case 'H':
            case 'f': {
                int row = p.length > 0 && p[0] > 0 ? p[0] - 1 : 0;
                int col = p.length > 1 && p[1] > 0 ? p[1] - 1 : 0;
                // Sem tela alternativa, H endereca a partir
                // do topo do buffer visivel (ultimas linhas
                // nao sao rastreadas): ancora no fim, que e
                // onde o progresso de apt/dpkg redesenha.
                cursorRow = clampRow(lines.size() - 1 - row);
                if (row == 0) cursorRow = lines.size() - 1;
                cursorCol = Math.min(col, MAX_COLS);
                break;
            }
            case 'A':
                cursorRow = clampRow(cursorRow - n);
                break;
            case 'B':
                cursorRow = clampRow(cursorRow + n);
                break;
            case 'C':
                cursorCol = Math.min(MAX_COLS, cursorCol + n);
                break;
            case 'D':
                cursorCol = Math.max(0, cursorCol - n);
                break;
            case 'E':
                cursorRow = clampRow(cursorRow + n);
                cursorCol = 0;
                break;
            case 'F':
                cursorRow = clampRow(cursorRow - n);
                cursorCol = 0;
                break;
            case 'G':
            case '`':
                cursorCol = Math.min(MAX_COLS,
                        Math.max(0, n - 1));
                break;
            case 'd':
                cursorRow = clampRow(lines.size() - n);
                break;
            case 'X':
                eraseChars(n);
                break;
            case 'P':
                deleteChars(n);
                break;
            case '@':
                insertBlanks(n);
                break;
            case 'L':
                insertLines(n);
                break;
            case 'M':
                deleteLines(n);
                break;
            default:
                // h/l (inclusive ?1049), r, s, u, S, T, b, n,
                // q...: consumidos sem efeito declarado.
                break;
        }
    }

    private static int[] parseParams(String body) {
        if (body.isEmpty()) return new int[0];
        String[] parts = body.split("[;:]");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = parts[i].isEmpty()
                        ? 0 : Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private void applySgr(int[] p) {
        if (p.length == 0) {
            resetStyle();
            return;
        }
        for (int i = 0; i < p.length; i++) {
            int code = p[i];
            if (code == 0) {
                resetStyle();
            } else if (code == 1) {
                style.bold = true;
            } else if (code == 2) {
                style.dim = true;
            } else if (code == 3) {
                style.italic = true;
            } else if (code == 4) {
                style.underline = true;
            } else if (code == 7) {
                style.inverse = true;
            } else if (code == 22) {
                style.bold = false;
                style.dim = false;
            } else if (code == 23) {
                style.italic = false;
            } else if (code == 24) {
                style.underline = false;
            } else if (code == 27) {
                style.inverse = false;
            } else if (code >= 30 && code <= 37) {
                style.fg = AnsiPalette.palette(code - 30);
            } else if (code == 39) {
                style.fg = -1;
            } else if (code >= 40 && code <= 47) {
                style.bg = AnsiPalette.palette(code - 40);
            } else if (code == 49) {
                style.bg = -1;
            } else if (code >= 90 && code <= 97) {
                style.fg = AnsiPalette.palette(code - 90 + 8);
            } else if (code >= 100 && code <= 107) {
                style.bg = AnsiPalette.palette(code - 100 + 8);
            } else if (code == 38 || code == 48) {
                boolean fg = code == 38;
                if (i + 2 < p.length && p[i + 1] == 5) {
                    setColor(fg, AnsiPalette.palette256(p[i + 2]));
                    i += 2;
                } else if (i + 4 < p.length && p[i + 1] == 2) {
                    int rgb = (AnsiPalette.clamp255(p[i + 2]) << 16)
                            | (AnsiPalette.clamp255(p[i + 3]) << 8)
                            | AnsiPalette.clamp255(p[i + 4]);
                    setColor(fg, rgb);
                    i += 4;
                }
            }
            // 5 blink, 8 hidden, 9 strike e demais: sem
            // efeito (nao fingir o que nao renderiza).
        }
    }

    private void setColor(boolean fg, int rgb) {
        if (fg) style.fg = rgb; else style.bg = rgb;
    }

    private void resetStyle() {
        style.fg = -1;
        style.bg = -1;
        style.bold = false;
        style.dim = false;
        style.italic = false;
        style.underline = false;
        style.inverse = false;
    }

    private void copyStyle(Cell from) {
        style.fg = from.fg;
        style.bg = from.bg;
        style.bold = from.bold;
        style.dim = from.dim;
        style.italic = from.italic;
        style.underline = from.underline;
        style.inverse = from.inverse;
    }


    private int clampRow(int row) {
        return Math.max(0, Math.min(lines.size() - 1, row));
    }

    private List<Cell> line() {
        return lines.get(cursorRow);
    }

    private void newline() {
        cursorCol = 0;
        if (cursorRow >= lines.size() - 1) {
            lines.add(new ArrayList<Cell>());
            cursorRow = lines.size() - 1;
        } else {
            cursorRow++;
        }
    }

    private void putChar(char ch) {
        if (cursorCol >= MAX_COLS) newline();
        List<Cell> line = line();
        while (line.size() <= cursorCol) {
            Cell blank = style.copy();
            blank.ch = ' ';
            line.add(blank);
            totalChars++;
        }
        Cell cell = line.get(cursorCol);
        cell.ch = ch;
        cell.fg = style.fg;
        cell.bg = style.bg;
        cell.bold = style.bold;
        cell.dim = style.dim;
        cell.italic = style.italic;
        cell.underline = style.underline;
        cell.inverse = style.inverse;
        cursorCol++;
    }

    private void eraseInLine(int mode) {
        List<Cell> line = line();
        if (mode == 0) {
            totalChars -= Math.max(0, line.size() - cursorCol);
            while (line.size() > cursorCol) {
                line.remove(line.size() - 1);
            }
        } else if (mode == 1) {
            int end = Math.min(cursorCol, line.size() - 1);
            for (int i = 0; i <= end; i++) {
                line.get(i).ch = ' ';
            }
        } else if (mode == 2) {
            totalChars -= line.size();
            line.clear();
        }
    }

    private void eraseInDisplay(int mode) {
        if (mode == 0) {
            eraseInLine(0);
            while (lines.size() > cursorRow + 1) {
                totalChars -= lines.get(lines.size() - 1).size();
                lines.remove(lines.size() - 1);
            }
        } else if (mode == 1) {
            for (int r = 0; r < cursorRow; r++) {
                totalChars -= lines.get(r).size();
                lines.get(r).clear();
            }
            eraseInLine(1);
        } else {
            // 2 = tela, 3 = tela + historico: aqui o buffer
            // e o historico, entao os dois limpam tudo.
            lines.clear();
            lines.add(new ArrayList<Cell>());
            cursorRow = 0;
            cursorCol = 0;
            totalChars = 0;
        }
    }

    private void eraseChars(int n) {
        List<Cell> line = line();
        for (int i = cursorCol;
                i < Math.min(line.size(), cursorCol + n); i++) {
            line.get(i).ch = ' ';
        }
    }

    private void deleteChars(int n) {
        List<Cell> line = line();
        int count = Math.min(n,
                Math.max(0, line.size() - cursorCol));
        for (int i = 0; i < count; i++) {
            line.remove(cursorCol);
            totalChars--;
        }
    }

    private void insertBlanks(int n) {
        List<Cell> line = line();
        int count = Math.min(n, MAX_COLS - line.size());
        for (int i = 0; i < count; i++) {
            Cell blank = style.copy();
            blank.ch = ' ';
            line.add(Math.min(cursorCol, line.size()), blank);
            totalChars++;
        }
    }

    private void insertLines(int n) {
        for (int i = 0; i < n && lines.size() < MAX_LINES; i++) {
            lines.add(cursorRow, new ArrayList<Cell>());
        }
    }

    private void deleteLines(int n) {
        int count = Math.min(n, lines.size() - cursorRow);
        for (int i = 0; i < count; i++) {
            totalChars -= lines.get(cursorRow).size();
            lines.remove(cursorRow);
        }
        if (lines.isEmpty()) lines.add(new ArrayList<Cell>());
        cursorRow = clampRow(cursorRow);
    }

    private void prune() {
        while (lines.size() > MAX_LINES
                || (totalChars > MAX_CHARS && lines.size() > 1)) {
            if (cursorRow == 0) break;
            totalChars -= lines.get(0).size();
            lines.remove(0);
            cursorRow--;
            if (savedRow > 0) savedRow--;
        }
    }

    /** Texto puro (copiar/buscar), sem escapes. */
    public synchronized String plainText() {
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < lines.size(); r++) {
            if (r > 0) out.append('\n');
            List<Cell> line = lines.get(r);
            int end = line.size();
            while (end > 0 && line.get(end - 1).ch == ' '
                    && line.get(end - 1).bg == -1
                    && !line.get(end - 1).inverse) {
                end--;
            }
            for (int i = 0; i < end; i++) {
                out.append(line.get(i).ch);
            }
        }
        // Linhas vazias do fim nao sao conteudo.
        int len = out.length();
        while (len > 0 && out.charAt(len - 1) == '\n') len--;
        out.setLength(len);
        return out.toString();
    }

    /** Snapshot de runs por linha, pra renderizar spans. */
    public synchronized List<List<Run>> snapshot() {
        List<List<Run>> out = new ArrayList<List<Run>>();
        int last = lines.size() - 1;
        while (last > 0 && lines.get(last).isEmpty()) last--;
        for (int r = 0; r <= last; r++) {
            List<Cell> line = lines.get(r);
            List<Run> runs = new ArrayList<Run>();
            int i = 0;
            while (i < line.size()) {
                Cell first = line.get(i);
                StringBuilder text = new StringBuilder();
                while (i < line.size()
                        && line.get(i).sameStyle(first)) {
                    text.append(line.get(i).ch);
                    i++;
                }
                runs.add(new Run(text.toString(), first));
            }
            out.add(runs);
        }
        return out;
    }
}

