package com.opus.ide.screens.editor;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import com.opus.engine.AppIcon;
import com.opus.engine.VectorIcon;

import java.io.File;
import java.util.List;

/**
 * Desenha o ícone real resolvido pela engine (bitmap,
 * vetor XML, adaptive background+foreground, layer-list,
 * cor) num bitmap quadrado para a lista de projetos.
 * Adaptive: camadas ocupam o viewport inteiro 108, como
 * no launcher; o recorte arredondado é da prévia.
 */
public final class AppIconRenderer {

    private static final int SIZE = 216;

    private AppIconRenderer() {}

    public static Bitmap render(AppIcon.Result result) {
        if (result == null || !result.found()) return null;
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        boolean drew = drawLayer(canvas, result.root,
                result.resRoots, SIZE);
        return drew ? bitmap : null;
    }

    private static boolean drawLayer(Canvas canvas,
                                     AppIcon.Layer layer,
                                     List<File> resRoots,
                                     float size) {
        if (layer == null) return false;
        switch (layer.kind) {
            case BITMAP: {
                Bitmap source = layer.file == null ? null
                        : BitmapFactory.decodeFile(
                                layer.file.getAbsolutePath());
                if (source == null) return false;
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG
                        | Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(source, null,
                        new RectF(0, 0, size, size), paint);
                return true;
            }
            case COLOR: {
                if (!layer.hasColor) return false;
                Paint paint = new Paint();
                paint.setColor(layer.color);
                canvas.drawRect(0, 0, size, size, paint);
                return true;
            }
            case VECTOR:
                return drawVector(canvas, layer.file, resRoots, size);
            case ADAPTIVE:
            case LAYERS: {
                boolean drew = false;
                for (AppIcon.Layer child : layer.children) {
                    drew |= drawLayer(canvas, child, resRoots, size);
                }
                return drew;
            }
            default:
                return false;
        }
    }

    private static boolean drawVector(Canvas canvas, File file,
                                      List<File> resRoots,
                                      float size) {
        if (file == null) return false;
        VectorIcon icon = VectorIcon.parse(file, resRoots);
        if (icon == null) return false;
        float scaleX = size / Math.max(1f, icon.viewportWidth);
        float scaleY = size / Math.max(1f, icon.viewportHeight);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean drew = false;
        for (VectorIcon.PathItem item : icon.paths) {
            Path path = PathDataParser.parse(item.pathData);
            if (path == null) continue;
            if (item.evenOdd) {
                path.setFillType(Path.FillType.EVEN_ODD);
            }
            canvas.save();
            canvas.scale(scaleX, scaleY);
            if (item.rotation != 0f) {
                canvas.rotate(item.rotation, item.pivotX,
                        item.pivotY);
            }
            canvas.translate(item.translateX, item.translateY);
            canvas.scale(item.scaleX, item.scaleY);
            if (item.clipPathData != null
                    && !item.clipPathData.isEmpty()) {
                Path clip = PathDataParser.parse(item.clipPathData);
                if (clip != null) canvas.clipPath(clip);
            }
            if (item.fillColor != null) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(item.fillColor,
                        item.fillAlpha));
                canvas.drawPath(path, paint);
                drew = true;
            }
            if (item.strokeColor != null && item.strokeWidth > 0f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(withAlpha(item.strokeColor,
                        item.strokeAlpha));
                paint.setStrokeWidth(item.strokeWidth);
                paint.setStrokeCap(cap(item.strokeLineCap));
                paint.setStrokeJoin(join(item.strokeLineJoin));
                canvas.drawPath(path, paint);
                drew = true;
            }
            canvas.restore();
        }
        return drew;
    }

    private static int withAlpha(int color, float alpha) {
        int a = (color >>> 24) & 0xFF;
        int scaled = Math.round(a * Math.max(0f,
                Math.min(1f, alpha)));
        return (scaled << 24) | (color & 0x00FFFFFF);
    }

    private static Paint.Cap cap(String value) {
        if ("round".equals(value)) return Paint.Cap.ROUND;
        if ("square".equals(value)) return Paint.Cap.SQUARE;
        return Paint.Cap.BUTT;
    }

    private static Paint.Join join(String value) {
        if ("round".equals(value)) return Paint.Join.ROUND;
        if ("bevel".equals(value)) return Paint.Join.BEVEL;
        return Paint.Join.MITER;
    }
}
