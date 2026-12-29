package com.opus.ide.screens.editor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.opus.engine.AppIcon;
import com.opus.engine.ProjectIcon;
import com.opus.ui.theme.Theme;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Prévia da foto do projeto: desenha o modelo XML (forma,
 * gradiente, borda, símbolo) ou a imagem importada.
 */
public final class IconPreviewView extends View {

    /**
     * Cache estático do ícone carregado por pasta: redesenhar
     * a lista não decodifica PNG nem relê manifesto de novo.
     * A chave é a pasta; a validade é o carimbo (mtime +
     * tamanho) dos arquivos de ícone — editou o ícone, o
     * carimbo muda e o cache não serve o velho.
     */
    private static final int CACHE_MAX = 64;
    private static final Map<String, CachedIcon> CACHE =
            new LinkedHashMap<String, CachedIcon>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, CachedIcon> eldest) {
                    return size() > CACHE_MAX;
                }
            };

    private static final class CachedIcon {
        final String stamp;
        final ProjectIcon icon;
        final Bitmap bitmap;

        CachedIcon(String stamp, ProjectIcon icon, Bitmap bitmap) {
            this.stamp = stamp;
            this.icon = icon;
            this.bitmap = bitmap;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ProjectIcon icon;
    private Bitmap bitmap;
    private String fallbackLetter = "O";

    public IconPreviewView(Context ctx) {
        super(ctx);
        // Path.op e recortes complexos falham em alguns
        // canvases de hardware; a previa e pequena.
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setIcon(ProjectIcon icon, Bitmap bitmap) {
        this.icon = icon;
        this.bitmap = bitmap;
        invalidate();
    }

    public void setFallbackLetter(String name) {
        fallbackLetter = name == null || name.trim().isEmpty()
                ? "O" : name.trim().substring(0, 1).toUpperCase();
        invalidate();
    }

    /** Icone real do app, resolvido da estrutura interna. */
    public static Bitmap realIconBitmap(File projectDir) {
        return AppIconRenderer.render(
                AppIcon.resolve(projectDir, null));
    }

    public void loadProject(File projectDir, String projectName) {
        loadProject(projectDir, null, projectName);
    }

    /**
     * Carrega o icone do projeto: primeiro o icone real do
     * aplicativo (manifesto -> mipmap/drawable, adaptive,
     * vetor, densidades; modulo app aninhado pela dica ou
     * varredura limitada), depois a foto salva do editor.
     * Cache estatico por pasta, valido pelo carimbo dos
     * arquivos resolvidos: redesenhar a lista nao relê nem
     * decodifica de novo, e editar o icone invalida.
     */
    public void loadProject(File projectDir, File appModule,
                            String projectName) {
        setFallbackLetter(projectName);
        if (projectDir == null) {
            setIcon(null, null);
            return;
        }
        AppIcon.Result resolved =
                AppIcon.resolve(projectDir, appModule);
        String key = projectDir.getAbsolutePath();
        String stamp = resolved.stamp + "|"
                + stampOf(ProjectIcon.configFile(projectDir))
                + stampOf(ProjectIcon.imageFile(projectDir));
        synchronized (CACHE) {
            CachedIcon cached = CACHE.get(key);
            if (cached != null && cached.stamp.equals(stamp)) {
                setIcon(cached.icon, cached.bitmap);
                return;
            }
        }
        Bitmap bitmap = AppIconRenderer.render(resolved);
        ProjectIcon icon = null;
        if (bitmap == null) {
            icon = ProjectIcon.load(projectDir);
            if (icon != null && icon.image) {
                File file = ProjectIcon.imageFile(projectDir);
                if (file.isFile()) {
                    bitmap = BitmapFactory.decodeFile(
                            file.getAbsolutePath());
                }
            }
        }
        synchronized (CACHE) {
            CACHE.put(key, new CachedIcon(stamp, icon, bitmap));
        }
        setIcon(icon, bitmap);
    }

    private static String stampOf(File file) {
        return file.lastModified() + ":" + file.length() + ";";
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int size = Theme.dp(getContext(), 56);
        int w = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(widthSpec) : size;
        int h = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightSpec) : size;
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float ox = (getWidth() - size) / 2f;
        float oy = (getHeight() - size) / 2f;
        float scale = size / 108f;
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(scale, scale);

        if (bitmap != null) {
            float pad = icon == null ? 0 : icon.padding;
            float radius = icon == null ? 24
                    : ProjectIcon.SHAPE_SQUARE.equals(icon.shape)
                            ? 0 : icon.cornerRadius;
            RectF frame = new RectF(pad, pad, 108 - pad, 108 - pad);
            Path clip = new Path();
            if (icon != null && ProjectIcon.SHAPE_CIRCLE.equals(icon.shape)) {
                clip.addCircle(54, 54, frame.width() / 2f,
                        Path.Direction.CW);
            } else {
                clip.addRoundRect(frame, radius, radius,
                        Path.Direction.CW);
            }
            canvas.save();
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(0xFFFFFFFF);
            canvas.drawRect(frame, paint);
            canvas.drawBitmap(bitmap, null,
                    imageDestRect(bitmap, icon), paint);
            canvas.restore();
            if (icon != null && icon.borderWidth > 0) {
                float inset = pad + icon.borderWidth / 2f;
                RectF border = new RectF(inset, inset,
                        108 - inset, 108 - inset);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(icon.borderWidth);
                paint.setColor(ProjectIcon.parseColor(
                        icon.borderColor, 0xFFFFFFFF));
                if (ProjectIcon.SHAPE_CIRCLE.equals(icon.shape)) {
                    canvas.drawCircle(54, 54, border.width() / 2f, paint);
                } else {
                    float br = Math.max(0,
                            radius - icon.borderWidth / 2f);
                    canvas.drawRoundRect(border, br, br, paint);
                }
            }
            canvas.restore();
            return;
        }

        if (icon == null) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(Theme.ACCENT);
            canvas.drawRoundRect(new RectF(0, 0, 108, 108),
                    28, 28, paint);
            paint.setColor(Theme.ON_ACCENT);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            paint.setTextSize(52);
            Paint.FontMetrics fm = paint.getFontMetrics();
            canvas.drawText(fallbackLetter, 54,
                    54 - (fm.ascent + fm.descent) / 2f, paint);
            canvas.restore();
            return;
        }

        float p = icon.padding;
        RectF rect = new RectF(p, p, 108 - p, 108 - p);
        float radius = ProjectIcon.SHAPE_SQUARE.equals(icon.shape)
                ? 0 : Math.min(icon.cornerRadius, rect.width() / 2f);
        paint.setStyle(Paint.Style.FILL);
        if (icon.gradient) {
            double rad = Math.toRadians(icon.gradientAngle);
            float x1 = 54 - (float) (Math.cos(rad) * 76);
            float y1 = 54 - (float) (Math.sin(rad) * 76);
            float x2 = 54 + (float) (Math.cos(rad) * 76);
            float y2 = 54 + (float) (Math.sin(rad) * 76);
            paint.setShader(new LinearGradient(x1, y1, x2, y2,
                    ProjectIcon.parseColor(icon.background, Theme.ACCENT),
                    ProjectIcon.parseColor(icon.background2, Theme.ACCENT_2),
                    Shader.TileMode.CLAMP));
        } else {
            paint.setShader(null);
            paint.setColor(ProjectIcon.parseColor(
                    icon.background, Theme.ACCENT));
        }
        if (ProjectIcon.SHAPE_CIRCLE.equals(icon.shape)) {
            canvas.drawCircle(54, 54, rect.width() / 2f, paint);
        } else {
            canvas.drawRoundRect(rect, radius, radius, paint);
        }
        paint.setShader(null);

        if (icon.borderWidth > 0) {
            float inset = p + icon.borderWidth / 2f;
            RectF border = new RectF(inset, inset,
                    108 - inset, 108 - inset);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(icon.borderWidth);
            paint.setColor(ProjectIcon.parseColor(
                    icon.borderColor, 0xFFFFFFFF));
            if (ProjectIcon.SHAPE_CIRCLE.equals(icon.shape)) {
                canvas.drawCircle(54, 54, border.width() / 2f, paint);
            } else {
                float br = Math.max(0, radius - icon.borderWidth / 2f);
                canvas.drawRoundRect(border, br, br, paint);
            }
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ProjectIcon.parseColor(
                icon.symbolColor, 0xFFFFFFFF));
        if ("custom".equals(icon.symbol)
                && icon.customSymbolPath != null
                && !icon.customSymbolPath.trim().isEmpty()) {
            canvas.drawPath(PathDataParser.scaled(
                    icon.customSymbolPath, icon.symbolSize), paint);
        } else {
            drawSymbol(canvas, icon.symbol, icon.symbolSize);
        }
        canvas.restore();
    }

    /**
     * Retangulo de destino da imagem no viewport 108,
     * respeitando encaixe (cortar/caber/esticar), zoom e
     * deslocamento — sem esticar nos modos crop/fit.
     */
    public static RectF imageDestRect(Bitmap bitmap, ProjectIcon icon) {
        float bw = bitmap.getWidth();
        float bh = bitmap.getHeight();
        if (icon == null || "stretch".equals(icon.imageFit)) {
            return new RectF(0, 0, 108, 108);
        }
        float base = "fit".equals(icon.imageFit)
                ? Math.min(108 / bw, 108 / bh)
                : Math.max(108 / bw, 108 / bh);
        float scale = base * icon.imageScale / 100f;
        float w = bw * scale;
        float h = bh * scale;
        float left = (108 - w) / 2f + icon.imageOffsetX;
        float top = (108 - h) / 2f + icon.imageOffsetY;
        return new RectF(left, top, left + w, top + h);
    }

    private void drawSymbol(Canvas canvas, String symbol, float size) {
        // Mesma fonte do XML gerado: a previa mostra
        // exatamente o simbolo que vai para o aplicativo.
        String pathData = ProjectIcon.symbolPath(symbol, size);
        if (pathData == null) return;
        Path path = PathDataParser.parse(pathData);
        path.setFillType(Path.FillType.EVEN_ODD);
        canvas.drawPath(path, paint);
    }
}