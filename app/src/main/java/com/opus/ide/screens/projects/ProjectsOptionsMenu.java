package com.opus.ide.screens.projects;

import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ide.components.Help;
import com.opus.ide.core.MainActivity;

/**
 * Opções rápidas da tela inicial (botão ⋮ ao lado de "Criar
 * novo projeto"). Componente separado da lista: a tela só
 * entrega as ações dela (clonar/atualizar) e o menu lista as
 * opções no padrão visual da IDE — o mesmo sheet de ações
 * tocáveis (Dialogs.menu) do menu ⋮ da aba de build.
 */
public final class ProjectsOptionsMenu {

    /** Ações que pertencem à tela de projetos. */
    public interface Listener {
        void onClone();
        void onRefresh();
    }

    private ProjectsOptionsMenu() {}

    public static void show(final MainActivity activity,
                     final Listener listener) {
        Dialogs.menu(activity, I18n.t("s_home_options"),
                new String[]{"download", "refresh-cw",
                        "circle-help", "settings"},
                new String[]{
                        I18n.t("s_clone_github"),
                        I18n.t("s_home_refresh"),
                        I18n.t("s450"),
                        I18n.t("s_nav_settings")},
                new Runnable[]{
                        new Runnable() {
                            @Override public void run() {
                                if (listener != null) listener.onClone();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                if (listener != null) listener.onRefresh();
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                Help.showGuide(activity);
                            }
                        },
                        new Runnable() {
                            @Override public void run() {
                                activity.showSettings();
                            }
                        }});
    }
}
