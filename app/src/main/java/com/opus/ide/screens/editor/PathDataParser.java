package com.opus.ide.screens.editor;

import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * Parser de pathData (vector drawable) para desenhar
 * símbolos próprios na prévia. Suporta M L H V C S Q T A Z
 * absolutos e relativos.
 */
public final class PathDataParser {

    private PathDataParser() {}

    public static Path parse(String data) {
        Path path = new Path();
        if (data == null) return path;
        List<Object> tokens = tokenize(data);
        float cx = 0, cy = 0, sx = 0, sy = 0;
        float lastCx = 0, lastCy = 0;
        char command = 0;
        int i = 0;
        while (i < tokens.size()) {
            Object token = tokens.get(i);
            if (token instanceof Character) {
                command = (Character) token;
                i++;
                if (command == 'Z' || command == 'z') {
                    path.close();
                    cx = sx;
                    cy = sy;
                    continue;
                }
            }
            boolean relative = Character.isLowerCase(command);
            char cmd = Character.toUpperCase(command);
            switch (cmd) {
                case 'M': {
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.moveTo(x, y);
                    cx = sx = x;
                    cy = sy = y;
                    command = relative ? 'l' : 'L';
                    break;
                }
                case 'L': {
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.lineTo(x, y);
                    cx = x; cy = y;
                    break;
                }
                case 'H': {
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    path.lineTo(x, cy);
                    cx = x;
                    break;
                }
                case 'V': {
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.lineTo(cx, y);
                    cy = y;
                    break;
                }
                case 'C': {
                    float x1 = num(tokens, i++) + (relative ? cx : 0);
                    float y1 = num(tokens, i++) + (relative ? cy : 0);
                    float x2 = num(tokens, i++) + (relative ? cx : 0);
                    float y2 = num(tokens, i++) + (relative ? cy : 0);
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.cubicTo(x1, y1, x2, y2, x, y);
                    lastCx = x2; lastCy = y2;
                    cx = x; cy = y;
                    break;
                }
                case 'S': {
                    float x1 = 2 * cx - lastCx;
                    float y1 = 2 * cy - lastCy;
                    float x2 = num(tokens, i++) + (relative ? cx : 0);
                    float y2 = num(tokens, i++) + (relative ? cy : 0);
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.cubicTo(x1, y1, x2, y2, x, y);
                    lastCx = x2; lastCy = y2;
                    cx = x; cy = y;
                    break;
                }
                case 'Q': {
                    float x1 = num(tokens, i++) + (relative ? cx : 0);
                    float y1 = num(tokens, i++) + (relative ? cy : 0);
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.quadTo(x1, y1, x, y);
                    lastCx = x1; lastCy = y1;
                    cx = x; cy = y;
                    break;
                }
                case 'T': {
                    float x1 = 2 * cx - lastCx;
                    float y1 = 2 * cy - lastCy;
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    path.quadTo(x1, y1, x, y);
                    lastCx = x1; lastCy = y1;
                    cx = x; cy = y;
                    break;
                }
                case 'A': {
                    float rx = Math.abs(num(tokens, i++));
                    float ry = Math.abs(num(tokens, i++));
                    i++; // rotacao x (ignorada)
                    boolean largeArc = num(tokens, i++) != 0;
                    boolean sweep = num(tokens, i++) != 0;
                    float x = num(tokens, i++) + (relative ? cx : 0);
                    float y = num(tokens, i++) + (relative ? cy : 0);
                    arcTo(path, cx, cy, x, y, rx, ry, largeArc, sweep);
                    cx = x; cy = y;
                    break;
                }
                default:
                    i++;
                    break;
            }
            if (cmd != 'C' && cmd != 'S' && cmd != 'Q' && cmd != 'T') {
                lastCx = cx;
                lastCy = cy;
            }
        }
        return path;
    }

    private static float num(List<Object> tokens, int index) {
        if (index >= tokens.size()) return 0;
        Object token = tokens.get(index);
        return token instanceof Float ? (Float) token : 0;
    }

    private static List<Object> tokenize(String data) {
        List<Object> tokens = new ArrayList<Object>();
        int i = 0;
        while (i < data.length()) {
            char c = data.charAt(i);
            if (Character.isLetter(c)) {
                tokens.add(c);
                i++;
            } else if (Character.isDigit(c) || c == '.' || c == '-'
                    || c == '+') {
                int start = i;
                if (c == '-' || c == '+') i++;
                boolean dot = false;
                while (i < data.length()) {
                    char d = data.charAt(i);
                    if (Character.isDigit(d)) {
                        i++;
                    } else if (d == '.' && !dot) {
                        dot = true;
                        i++;
                    } else if ((d == 'e' || d == 'E') && i > start) {
                        i++;
                        if (i < data.length()
                                && (data.charAt(i) == '-'
                                || data.charAt(i) == '+')) {
                            i++;
                        }
                    } else {
                        break;
                    }
                }
                try {
                    tokens.add(Float.parseFloat(
                            data.substring(start, i)));
                } catch (Exception ignored) {
                }
            } else {
                i++;
            }
        }
        return tokens;
    }

    /** Arco elíptico aproximado por segmentos cúbicos. */
    private static void arcTo(Path path, float x1, float y1,
                              float x2, float y2, float rx, float ry,
                              boolean largeArc, boolean sweep) {
        if (rx == 0 || ry == 0) {
            path.lineTo(x2, y2);
            return;
        }
        float dx = (x1 - x2) / 2f;
        float dy = (y1 - y2) / 2f;
        float lambda = dx * dx / (rx * rx) + dy * dy / (ry * ry);
        if (lambda > 1) {
            float scale = (float) Math.sqrt(lambda);
            rx *= scale;
            ry *= scale;
        }
        float sign = largeArc != sweep ? 1 : -1;
        float num = rx * rx * ry * ry - rx * rx * dy * dy
                - ry * ry * dx * dx;
        float den = rx * rx * dy * dy + ry * ry * dx * dx;
        float co = sign * (float) Math.sqrt(Math.max(0, num / den));
        float cxp = co * rx * dy / ry;
        float cyp = -co * ry * dx / rx;
        float cx = cxp + (x1 + x2) / 2f;
        float cy = cyp + (y1 + y2) / 2f;
        double startAngle = Math.atan2((y1 - cy) / ry, (x1 - cx) / rx);
        double endAngle = Math.atan2((y2 - cy) / ry, (x2 - cx) / rx);
        double delta = endAngle - startAngle;
        if (sweep && delta < 0) delta += Math.PI * 2;
        if (!sweep && delta > 0) delta -= Math.PI * 2;
        int segments = Math.max(1,
                (int) Math.ceil(Math.abs(delta) / (Math.PI / 2)));
        double segment = delta / segments;
        double kappa = 4.0 / 3.0 * Math.tan(segment / 4);
        double angle = startAngle;
        float px = x1, py = y1;
        for (int s = 0; s < segments; s++) {
            double next = angle + segment;
            float nx = cx + (float) (rx * Math.cos(next));
            float ny = cy + (float) (ry * Math.sin(next));
            float c1x = px + (float) (-kappa * rx * Math.sin(angle));
            float c1y = py + (float) (kappa * ry * Math.cos(angle));
            float c2x = nx + (float) (kappa * rx * Math.sin(next));
            float c2y = ny - (float) (kappa * ry * Math.cos(next));
            path.cubicTo(c1x, c1y, c2x, c2y, nx, ny);
            px = nx;
            py = ny;
            angle = next;
        }
    }

    /** Escala o path (viewport 108) para o tamanho do símbolo. */
    public static Path scaled(String data, float symbolSize) {
        Path path = parse(data);
        RectF bounds = new RectF();
        path.computeBounds(bounds, true);
        if (bounds.width() <= 0 || bounds.height() <= 0) return path;
        float scale = symbolSize
                / Math.max(bounds.width(), bounds.height());
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.postTranslate(-bounds.centerX(), -bounds.centerY());
        matrix.postScale(scale, scale);
        matrix.postTranslate(54, 54);
        path.transform(matrix);
        return path;
    }
}
