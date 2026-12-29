package com.opus.ide.screens.editor;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.opus.engine.Files;
import com.opus.engine.ProjectIcon;
import com.opus.ui.core.I18n;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusSlider;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.io.InputStream;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;

/** Editor de ícone: imagem, renderização e salvar. */
public final class IconImageActions {

    public final IconEditor host;

    public IconImageActions(IconEditor host) {
        this.host = host;
    }

    void importImage() {
        host.activity.pickImage(new MainActivity.ImageCallback() {
            @Override public void onImage(final Uri uri) {
                host.activity.runAsync(new Runnable() {
                    @Override public void run() {
                        try {
                            InputStream in = host.activity.getContentResolver()
                                    .openInputStream(uri);
                            final byte[] bytes = Files.readAll(in);
                            in.close();
                            final Bitmap bitmap = BitmapFactory
                                    .decodeByteArray(bytes, 0, bytes.length);
                            if (bitmap == null) {
                                throw new Exception(
                                        I18n.t("s186"));
                            }
                            host.activity.postUi(new Runnable() {
                                @Override public void run() {
                                    host.imageBytes = bytes;
                                    host.imageBitmap = bitmap;
                                    host.icon.image = true;
                                    host.refreshPreview();
                                }
                            });
                        } catch (final Exception e) {
                            host.activity.postUi(new Runnable() {
                                @Override public void run() {
                                    host.activity.notice(
                                            MainActivity.messageOf(e));
                                }
                            });
                        }
                    }
                });
            }
        });
    }


    /** Renderiza a imagem ajustada em PNG 512x512. */
    byte[] renderImagePng() {
        if (host.imageBitmap == null) return host.imageBytes;
        android.graphics.Bitmap out = android.graphics.Bitmap
                .createBitmap(512, 512,
                        android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas =
                new android.graphics.Canvas(out);
        canvas.scale(512 / 108f, 512 / 108f);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG
                        | android.graphics.Paint.FILTER_BITMAP_FLAG);
        float pad = host.icon.padding;
        float radius = ProjectIcon.SHAPE_SQUARE.equals(host.icon.shape)
                ? 0 : host.icon.cornerRadius;
        android.graphics.RectF frame = new android.graphics.RectF(
                pad, pad, 108 - pad, 108 - pad);
        android.graphics.Path clip = new android.graphics.Path();
        if (ProjectIcon.SHAPE_CIRCLE.equals(host.icon.shape)) {
            clip.addCircle(54, 54, frame.width() / 2f,
                    android.graphics.Path.Direction.CW);
        } else {
            clip.addRoundRect(frame, radius, radius,
                    android.graphics.Path.Direction.CW);
        }
        canvas.save();
        canvas.clipPath(clip);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRect(frame, paint);
        canvas.drawBitmap(host.imageBitmap, null,
                IconPreviewView.imageDestRect(host.imageBitmap, host.icon), paint);
        canvas.restore();
        if (host.icon.borderWidth > 0) {
            float inset = pad + host.icon.borderWidth / 2f;
            android.graphics.RectF border = new android.graphics.RectF(
                    inset, inset, 108 - inset, 108 - inset);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(host.icon.borderWidth);
            paint.setColor(ProjectIcon.parseColor(
                    host.icon.borderColor, 0xFFFFFFFF));
            if (ProjectIcon.SHAPE_CIRCLE.equals(host.icon.shape)) {
                canvas.drawCircle(54, 54, border.width() / 2f, paint);
            } else {
                float br = Math.max(0, radius - host.icon.borderWidth / 2f);
                canvas.drawRoundRect(border, br, br, paint);
            }
        }
        java.io.ByteArrayOutputStream bytes =
                new java.io.ByteArrayOutputStream();
        out.compress(android.graphics.Bitmap.CompressFormat.PNG,
                100, bytes);
        return bytes.toByteArray();
    }

    void deletePhoto() {
        Dialogs.confirm(host.activity, I18n.t("s_ui_delete_photo"),
                I18n.t("s208"),
                I18n.t("s_ui_delete_2"), new Runnable() {
                    @Override public void run() {
                        if (host.projectDir == null) {
                            host.callback.onDone(null, null);
                            host.activity.notice(I18n.t("s_ui_photo_deleted"));
                            return;
                        }
                        host.activity.runAsync(new Runnable() {
                            @Override public void run() {
                                try {
                                    ProjectIcon.delete(host.projectDir);
                                    host.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            host.callback.onDone(null, null);
                                            host.activity.notice(I18n.t("s_ui_photo_deleted"));
                                        }
                                    });
                                } catch (final Exception e) {
                                    host.activity.postUi(new Runnable() {
                                        @Override public void run() {
                                            host.activity.notice(
                                                    MainActivity.messageOf(e));
                                        }
                                    });
                                }
                            }
                        });
                    }
                });
    }

    void save() {
        if (host.projectDir == null) {
            host.callback.onDone(host.icon.copy(),
                    host.icon.image ? renderImagePng() : null);
            return;
        }
        final ProjectIcon toSave = host.icon.copy();
        final byte[] bytes = host.icon.image ? renderImagePng() : host.imageBytes;
        final byte[] original = host.imageBytes;
        final String xml = host.customXmlText;
        host.activity.runAsync(new Runnable() {
            @Override public void run() {
                try {
                    if (xml != null && toSave.customXml) {
                        toSave.applyCustomXml(host.projectDir, xml);
                    } else if (toSave.image && bytes != null) {
                        toSave.applyImage(host.projectDir, bytes);
                        if (original != null) {
                            Files.writeBytes(ProjectIcon
                                    .originalImageFile(host.projectDir),
                                    original);
                        }
                    } else {
                        toSave.applyXml(host.projectDir);
                    }
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.callback.onDone(toSave, bytes);
                            host.activity.notice(I18n.t("s_ui_photo_saved"));
                        }
                    });
                } catch (final Exception e) {
                    host.activity.postUi(new Runnable() {
                        @Override public void run() {
                            host.activity.notice(MainActivity.messageOf(e));
                        }
                    });
                }
            }
        });
    }
}
