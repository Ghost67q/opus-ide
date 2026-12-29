package com.opus.ide.screens.project;

import android.content.Context;
import android.media.AudioManager;

/**
 * Preview mudo (toggle Som desligado): muta os streams
 * de midia/notificacao/sistema enquanto o preview esta
 * na frente e restaura o estado anterior ao sair.
 *
 * Limite honesto: mesmo uid, nao existe mudo so do
 * guest — MediaPlayer/AudioTrack/nativo direto nao
 * passa pelo contexto, entao a trava real e o stream do
 * aparelho com o preview na frente (a IDE junto, nesse
 * intervalo). Alarme/chamada nao sao mutados: silenciar
 * alarme do usuario seria pior que o som do guest.
 * Contagem de referencias: abrir/fechar tela cheia e
 * pausar/retomar a activity aplicam/soltam em pares.
 */
public final class PreviewSoundMute {

    private static final int[] STREAMS = {
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_SYSTEM,
            AudioManager.STREAM_DTMF,
    };

    private static int refs;
    private static boolean[] wasMuted;

    private PreviewSoundMute() {}

    public static synchronized void apply(Context ctx) {
        if (ctx == null) return;
        refs++;
        if (refs > 1) return;
        AudioManager audio = (AudioManager) ctx
                .getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) return;
        wasMuted = new boolean[STREAMS.length];
        for (int i = 0; i < STREAMS.length; i++) {
            try {
                wasMuted[i] = audio.isStreamMute(STREAMS[i]);
                if (!wasMuted[i]) {
                    audio.adjustStreamVolume(STREAMS[i],
                            AudioManager.ADJUST_MUTE, 0);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static synchronized void release(Context ctx) {
        if (ctx == null || refs <= 0) return;
        refs--;
        if (refs > 0 || wasMuted == null) return;
        AudioManager audio = (AudioManager) ctx
                .getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) {
            wasMuted = null;
            return;
        }
        for (int i = 0; i < STREAMS.length; i++) {
            try {
                if (!wasMuted[i]
                        && audio.isStreamMute(STREAMS[i])) {
                    audio.adjustStreamVolume(STREAMS[i],
                            AudioManager.ADJUST_UNMUTE, 0);
                }
            } catch (Throwable ignored) {}
        }
        wasMuted = null;
    }
}
