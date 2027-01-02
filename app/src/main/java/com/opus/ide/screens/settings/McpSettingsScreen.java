package com.opus.ide.screens.settings;

import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.Prefs;
import com.opus.engine.mcp.McpManager;
import com.opus.engine.mcp.McpTunnel;
import com.opus.engine.mcp.McpPublicTunnel;
import com.opus.ide.components.Widgets;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.I18n;
import com.opus.ui.core.Ui;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiRows;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiText;
import com.opus.ui.theme.Theme;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ajustes > MCP: servidor, confirmações pendentes, tokens (com
 * permissões por token), permissões globais, clientes e
 * histórico. Estado vivo pelo listener do motor, só enquanto
 * a tela está anexada — detach remove o listener, nada vaza.
 */
public final class McpSettingsScreen {

    private static final String[] CATEGORY_LABEL_KEYS = {
            "s_mcp_cat_projects", "s_mcp_cat_files", "s_mcp_cat_build",
            "s_mcp_cat_libraries", "s_mcp_cat_execution",
            "s_mcp_cat_console", "s_mcp_cat_browser", "s_mcp_cat_internal"};
    private static final String[] CATEGORY_DESC_KEYS = {
            "s272", "s273", "s274", "s275", "s665",
            "s_mcp_cat_console_desc", "s_mcp_cat_browser_desc", "s276"};

    private final MainActivity activity;
    private final LinearLayout rootView;
    private final Set<String> expandedTokens = new HashSet<String>();
    private final Runnable changeListener = new Runnable() {
        @Override public void run() {
            activity.postUi(new Runnable() {
                @Override public void run() {
                    if (rootView.isAttachedToWindow()
                            && rootView.getVisibility() == View.VISIBLE) {
                        scheduleRender();
                    }
                }
            });
        }
    };
    private EditText portField;
    private boolean renderScheduled;

    public McpSettingsScreen(MainActivity activity) {
        this.activity = activity;
        this.rootView = UiLayout.column(activity);
        rootView.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                        manager().addListener(changeListener);
                        render();
                    }
                    @Override public void onViewDetachedFromWindow(View v) {
                        manager().removeListener(changeListener);
                    }
                });
    }

    public View root() {
        render();
        return rootView;
    }

    private McpManager manager() {
        return McpManager.get(activity);
    }

    /**
     * Remonta sem perder o que o usuário está fazendo: texto
     * da porta (com foco/seleção) e posição da rolagem voltam
     * como estavam. Chamadas em rajada viram um render só.
     */
    private void scheduleRender() {
        if (renderScheduled) return;
        renderScheduled = true;
        rootView.post(new Runnable() {
            @Override public void run() {
                renderScheduled = false;
                if (rootView.isAttachedToWindow()) renderNow();
            }
        });
    }

    private void render() {
        renderNow();
    }

    private void renderNow() {
        String portDraft = null;
        int portSelection = -1;
        boolean portFocused = portField != null && portField.hasFocus();
        if (portField != null) {
            portDraft = portField.getText().toString();
            portSelection = portField.getSelectionStart();
        }
        final ScrollView scroll = ancestorScroll();
        final int scrollY = scroll == null ? 0 : scroll.getScrollY();
        rootView.removeAllViews();
        portField = null;
        add(serverSection(portDraft));
        add(publicSection());
        View confirmations = confirmationsSection();
        if (confirmations != null) add(confirmations);
        add(tokensSection());
        add(permissionsSection());
        add(clientsSection());
        add(historySection());
        UiStyle.applyTheme(rootView);
        if (portFocused && portField != null) {
            portField.requestFocus();
            int at = Math.max(0, Math.min(portSelection,
                    portField.getText().length()));
            portField.setSelection(at);
        }
        if (scroll != null && scrollY > 0) {
            scroll.post(new Runnable() {
                @Override public void run() {
                    scroll.scrollTo(0, scrollY);
                }
            });
        }
    }

    private ScrollView ancestorScroll() {
        View parent = (View) rootView.getParent();
        while (parent != null) {
            if (parent instanceof ScrollView) return (ScrollView) parent;
            parent = parent.getParent() instanceof View
                    ? (View) parent.getParent() : null;
        }
        return null;
    }

    private void add(View section) {
        rootView.addView(section, UiLayout.matchWrap());
        rootView.addView(UiLayout.spacer(activity, 14));
    }

    private View serverSection(String portDraft) {
        final McpManager manager = manager();
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_ui_mcp_server"), I18n.t("s251"));
        String status = manager.isRunning()
                ? I18n.t("s_ui_running_at") + manager.address()
                        + I18n.t("s252") + (manager.uptimeMs() / 1000) + "s"
                        + I18n.t("s_ui_connected_clients")
                        + manager.clients().size()
                : I18n.t("s253");
        if (!manager.lastError().isEmpty()) {
            status += I18n.t("s254") + manager.lastError();
        }
        card.addView(UiText.muted(activity, status));
        LinearLayout buttons = UiLayout.row(activity);
        Button toggle = UiButtons.primary(activity,
                manager.isRunning() ? I18n.t("s_ui_stop_server")
                        : I18n.t("s_ui_start_server"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        activity.notice(manager.isRunning()
                                ? manager.stop() : manager.start());
                        render();
                    }
                });
        buttons.addView(toggle, UiLayout.weight(1));
        Button restart = UiButtons.ghost(activity, I18n.t("s_ui_restart"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        // Restart falho mantém o enabled (motor):
                        // a mensagem diz o erro real.
                        activity.notice(manager.restart());
                        render();
                    }
                });
        LinearLayout.LayoutParams restartParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, restartParams, 10, 0, 0, 0);
        buttons.addView(restart, restartParams);
        Widgets.addSpaced(activity, card, buttons, 12);
        LinearLayout portRow = UiLayout.row(activity);
        portRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final EditText port = Widgets.input(activity, I18n.t("s_ui_port"),
                portDraft != null ? portDraft
                        : String.valueOf(manager.port()));
        port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        portField = port;
        portRow.addView(Widgets.labeled(activity, I18n.t("s_ui_port"),
                port), UiLayout.weight(1));
        Button savePort = UiButtons.ghost(activity, I18n.t("s255"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            int value = Integer.parseInt(
                                    port.getText().toString().trim());
                            if (value < 1024 || value > 65535) {
                                throw new Exception(I18n.t("s256"));
                            }
                            manager.setPort(value);
                            if (manager.isRunning()) {
                                activity.notice(manager.restart());
                            } else {
                                activity.notice(I18n.t("s_ui_mcp_port")
                                        + value);
                            }
                            render();
                        } catch (Exception e) {
                            activity.notice(I18n.t("s257"));
                        }
                    }
                });
        LinearLayout.LayoutParams saveParams = UiLayout.lp(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        UiLayout.withMargins(activity, saveParams, 10, 0, 0, 0);
        portRow.addView(savePort, saveParams);
        Widgets.addSpaced(activity, card, portRow, 12);
        card.addView(UiLayout.spacer(activity, 8));
        card.addView(UiText.caption(activity,
                I18n.t("s664")
                        + I18n.t("s_ui_every_call_requires_a_bearer_token")
                        + I18n.t("s_mcp_bearer_localhost")));
        card.addView(UiLayout.spacer(activity, 6));
        card.addView(UiText.caption(activity, I18n.t(
                Prefs.keepAlive(activity)
                        ? "s_mcp_keepalive_on" : "s_mcp_keepalive_off")));
        return card;
    }

    /** Pendentes com aprovar/recusar; some quando não há nenhuma. */
    private View confirmationsSection() {
        final McpManager manager = manager();
        List<JSONObject> pending = manager.pendingConfirmations();
        if (pending.isEmpty()) return null;
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_mcp_pending_title"),
                I18n.t("s_mcp_pending_subtitle"));
        for (final JSONObject entry : pending) {
            LinearLayout row = UiLayout.column(activity);
            row.addView(UiText.text(activity,
                    entry.optString("client") + " · "
                            + entry.optString("tool"),
                    15, Theme.TEXT, true));
            row.addView(UiText.caption(activity,
                    I18n.t("s402") + " · "
                            + date(entry.optLong("createdAt"))
                            + I18n.t("s_mcp_expires_at")
                            + date(entry.optLong("expiresAt"))));
            LinearLayout actions = UiLayout.row(activity);
            Button approve = UiButtons.primary(activity,
                    I18n.t("s_mcp_approve"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            decide(entry.optString("id"), true);
                        }
                    });
            actions.addView(approve, UiLayout.weight(1));
            Button reject = UiButtons.danger(activity,
                    I18n.t("s_mcp_reject"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            decide(entry.optString("id"), false);
                        }
                    });
            LinearLayout.LayoutParams rejectParams = UiLayout.weight(1);
            UiLayout.withMargins(activity, rejectParams, 8, 0, 0, 0);
            actions.addView(reject, rejectParams);
            Widgets.addSpaced(activity, row, actions, 8);
            Widgets.addSpaced(activity, card, row, 12);
        }
        return card;
    }

    /** Aprovar executa a ferramenta: fora da thread da tela. */
    private void decide(final String confirmationId,
                        final boolean approved) {
        activity.runAsync(new Runnable() {
            @Override public void run() {
                manager().confirmations.decide(confirmationId, approved);
                activity.postUi(new Runnable() {
                    @Override public void run() { render(); }
                });
            }
        });
    }

    /**
     * Acesso público (srv.us ou Cloudflare): liga/desliga, estado
     * vivo do túnel e a lista de clientes já criados. Nenhum token
     * entra direto: tocar num cliente copia a URL pública já com
     * o token daquele cliente, com as permissões dele.
     */
    private View publicSection() {
        final McpManager manager = manager();
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_mcp_public_title"), I18n.t("s_mcp_public_subtitle"));
        McpPublicTunnel tunnel = manager.publicTunnel();
        String tunnelStatus = tunnel.status();
        String line;
        if (McpTunnel.CONNECTED.equals(tunnelStatus)) {
            line = I18n.t("s_mcp_public_status_connected");
        } else if (McpTunnel.CONNECTING.equals(tunnelStatus)) {
            line = I18n.t("s_mcp_public_status_connecting");
        } else if (McpTunnel.RECONNECTING.equals(tunnelStatus)) {
            line = I18n.t("s_mcp_public_status_reconnecting")
                    + tunnel.lastError();
        } else {
            line = I18n.t("s_mcp_public_status_stopped");
        }
        card.addView(UiText.muted(activity, line));
        card.addView(UiText.caption(activity, I18n.t("s_mcp_public_provider_label")));
        boolean cloudflare = "cloudflare".equals(manager.publicProvider());
        Widgets.addSpaced(activity, card, providerButton("srvus",
                I18n.t("s_mcp_public_provider_srvus"), !cloudflare), 8);
        Widgets.addSpaced(activity, card, providerButton("cloudflare",
                I18n.t("s_mcp_public_provider_cf"), cloudflare), 8);
        if (cloudflare) {
            Widgets.addSpaced(activity, card, UiText.caption(activity,
                    I18n.t("s_mcp_public_cf_note")), 8);
        }
        final boolean on = manager.publicEnabled();
        Button toggle = on
                ? UiButtons.ghost(activity, I18n.t("s_mcp_public_off"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                togglePublic(false);
                            }
                        })
                : UiButtons.primary(activity, I18n.t("s_mcp_public_on"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                togglePublic(true);
                            }
                        });
        Widgets.addSpaced(activity, card, toggle, 12);
        final String base = manager.publicBaseUrl();
        if (!base.isEmpty()) {
            card.addView(UiLayout.spacer(activity, 10));
            card.addView(UiText.caption(activity,
                    I18n.t("s_mcp_public_url_label")));
            card.addView(UiLayout.spacer(activity, 4));
            TextView urlView = UiText.mono(activity, base, 12, Theme.TEXT);
            urlView.setTextIsSelectable(true);
            UiLayout.padding(activity, urlView, 12, 12, 12, 12);
            UiStyle.tagBackground(urlView, Theme.ROLE_CODE_BG, 14,
                    Theme.ROLE_CODE_BG);
            card.addView(urlView, UiLayout.matchWrap());
            card.addView(UiLayout.spacer(activity, 10));
            card.addView(UiText.caption(activity,
                    I18n.t("s_mcp_public_choose_client")));
            List<JSONObject> tokens = manager.tokens();
            boolean anyActive = false;
            for (final JSONObject token : tokens) {
                if (!token.optBoolean("enabled", true)) continue;
                anyActive = true;
                final String tokenId = token.optString("id");
                final String name = token.optString("name");
                String label = name + " · " + token.optString("masked");
                Widgets.addSpaced(activity, card,
                        UiButtons.ghost(activity, label,
                                new View.OnClickListener() {
                                    @Override public void onClick(View v) {
                                        copyPublicUrl(tokenId, name);
                                    }
                                }), 8);
            }
            if (!anyActive) {
                card.addView(UiText.muted(activity, I18n.t(tokens.isEmpty()
                        ? "s_mcp_public_no_clients"
                        : "s_mcp_public_no_active_clients")));
            }
        }
        card.addView(UiLayout.spacer(activity, 8));
        card.addView(UiText.caption(activity, I18n.t("s_mcp_public_hint")));
        return card;
    }

    /** Liga ou desliga o acesso público fora da thread da tela. */
    /** Botão de escolha de provedor; o selecionado fica destacado. */
    private Button providerButton(final String provider, String label, boolean selected) {
        View.OnClickListener click = new View.OnClickListener() {
            @Override public void onClick(View v) {
                chooseProvider(provider);
            }
        };
        return selected
                ? UiButtons.primary(activity, label, click)
                : UiButtons.ghost(activity, label, click);
    }

    private void chooseProvider(final String provider) {
        activity.runAsync(new Runnable() {
            @Override public void run() {
                manager().setPublicProvider(provider);
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        activity.notice(I18n.t("cloudflare".equals(provider)
                                ? "s_mcp_public_selected_cf"
                                : "s_mcp_public_selected_srvus"));
                        render();
                    }
                });
            }
        });
    }

    private void togglePublic(final boolean turnOn) {
        activity.runAsync(new Runnable() {
            @Override public void run() {
                final String message = turnOn
                        ? manager().startPublic() : manager().stopPublic();
                activity.postUi(new Runnable() {
                    @Override public void run() {
                        activity.notice(message);
                        render();
                    }
                });
            }
        });
    }

    /**
     * Cliente escolhido: copia a URL pública com o token dele.
     * Cliente antigo sem token guardado renova antes (nome e
     * permissões intactos), só com confirmação — o token antigo
     * para de valer. A URL nunca aparece em log nem histórico.
     */
    private void copyPublicUrl(final String tokenId, final String name) {
        final McpManager manager = manager();
        if (manager.publicUrlReady(tokenId)) {
            copyUrl(manager.publicUrlForToken(tokenId), name);
            return;
        }
        Dialogs.confirm(activity,
                I18n.t("s_mcp_public_renew_title"),
                name + I18n.t("s_mcp_public_renew_body"),
                I18n.t("s_mcp_public_renew_action"), new Runnable() {
                    @Override public void run() {
                        copyUrl(manager.renewAndPublicUrl(tokenId), name);
                        render();
                    }
                });
    }

    private void copyUrl(String url, String name) {
        if (url == null || url.isEmpty()) {
            activity.notice(I18n.t("s_mcp_public_copy_failed"));
            return;
        }
        UiRows.copy(activity, I18n.t("s_mcp_public_url_label"), url);
        activity.notice(I18n.t("s_mcp_public_copied") + " · " + name);
    }

    private View tokensSection() {
        final McpManager manager = manager();
        LinearLayout card = Widgets.section(activity, I18n.t("s258"),
                I18n.t("s259") + I18n.t("s260"));
        List<JSONObject> tokens = manager.tokens();
        if (tokens.isEmpty()) {
            card.addView(UiText.muted(activity, I18n.t("s261")));
        }
        for (final JSONObject token : tokens) {
            card.addView(tokenRow(token), UiLayout.matchWrap());
            card.addView(UiLayout.spacer(activity, 12));
        }
        Widgets.addSpaced(activity, card,
                UiButtons.primary(activity, I18n.t("s263"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Dialogs.input(activity, I18n.t("s264"),
                                        I18n.t("s265"), "",
                                        new Dialogs.TextCallback() {
                                            @Override public void onText(
                                                    String value) {
                                                JSONObject created = manager
                                                        .createToken(value,
                                                                null);
                                                String raw = created == null
                                                        ? "" : created
                                                                .optString(
                                                                        "token");
                                                if (raw.isEmpty()) {
                                                    activity.notice(I18n.t(
                                                            "s_mcp_token_create_failed"));
                                                } else {
                                                    showTokenOnce(created
                                                            .optString("name"),
                                                            raw, null);
                                                }
                                                render();
                                            }
                                        });
                            }
                        }), 4);
        return card;
    }

    private View tokenRow(final JSONObject token) {
        final McpManager manager = manager();
        final String tokenId = token.optString("id");
        final boolean enabled = token.optBoolean("enabled", true);
        LinearLayout row = UiLayout.column(activity);
        row.addView(UiText.text(activity, token.optString("name"),
                15, Theme.TEXT, true));
        row.addView(UiText.caption(activity,
                token.optString("masked")
                        + (enabled ? I18n.t("s_ui_active")
                                : I18n.t("s_ui_disabled"))
                        + I18n.t("s_ui_created_at")
                        + date(token.optLong("createdAt"))
                        + I18n.t("s262")
                        + (token.optLong("lastUsedAt") == 0
                                ? I18n.t("s_mcp_never")
                                : date(token.optLong("lastUsedAt")))));
        LinearLayout actions = UiLayout.row(activity);
        Button toggle = UiButtons.ghost(activity,
                enabled ? I18n.t("s_ui_disable") : I18n.t("s_ui_enable"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        manager.setTokenEnabled(tokenId, !enabled);
                        render();
                    }
                });
        actions.addView(toggle, UiLayout.weight(1));
        Button renew = UiButtons.ghost(activity, I18n.t("s_ui_renew"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String raw = manager.renewToken(tokenId);
                        if (raw == null || raw.isEmpty()) {
                            activity.notice(I18n.t(
                                    "s_mcp_token_renew_failed"));
                        } else {
                            // Renovar reativa no motor: avisa, não
                            // reativa calado.
                            showTokenOnce(token.optString("name"), raw,
                                    enabled ? null : I18n.t(
                                            "s_mcp_token_renewed_reactivated"));
                        }
                        render();
                    }
                });
        LinearLayout.LayoutParams renewParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, renewParams, 8, 0, 0, 0);
        actions.addView(renew, renewParams);
        Button revoke = UiButtons.danger(activity, I18n.t("s_ui_revoke"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Dialogs.confirm(activity,
                                I18n.t("s_ui_revoke_token"),
                                I18n.t("s_ui_the_client")
                                        + token.optString("name")
                                        + I18n.t("s_ui_loses_access_immediately"),
                                I18n.t("s_ui_revoke"), new Runnable() {
                                    @Override public void run() {
                                        expandedTokens.remove(tokenId);
                                        manager.revokeToken(tokenId);
                                        render();
                                    }
                                });
                    }
                });
        LinearLayout.LayoutParams revokeParams = UiLayout.weight(1);
        UiLayout.withMargins(activity, revokeParams, 8, 0, 0, 0);
        actions.addView(revoke, revokeParams);
        Widgets.addSpaced(activity, row, actions, 8);
        final boolean expanded = expandedTokens.contains(tokenId);
        Widgets.addSpaced(activity, row,
                UiButtons.ghost(activity,
                        I18n.t("s_mcp_token_permissions")
                                + (expanded ? " ▴" : " ▾"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (expanded) {
                                    expandedTokens.remove(tokenId);
                                } else {
                                    expandedTokens.add(tokenId);
                                }
                                render();
                            }
                        }), 8);
        if (expanded) {
            row.addView(tokenPermissions(token), UiLayout.matchWrap());
        }
        return row;
    }

    /** Categorias só deste token; Herdar = global/padrão. */
    private View tokenPermissions(final JSONObject token) {
        final McpManager manager = manager();
        final String tokenId = token.optString("id");
        JSONObject levels = token.optJSONObject("permissions");
        LinearLayout box = UiLayout.column(activity);
        box.addView(UiLayout.spacer(activity, 8));
        box.addView(UiText.caption(activity,
                I18n.t("s_mcp_token_permissions_hint")));
        for (int i = 0; i < McpManager.CATEGORIES.length; i++) {
            final String category = McpManager.CATEGORIES[i];
            String current = levels == null ? ""
                    : levels.optString(category, "");
            LinearLayout block = UiLayout.column(activity);
            block.addView(UiText.text(activity,
                    I18n.t(CATEGORY_LABEL_KEYS[i]), 14, Theme.TEXT, true));
            block.addView(UiLayout.spacer(activity, 6));
            block.addView(Widgets.chipChoice(activity,
                    new String[]{I18n.t("s_mcp_inherit"),
                            I18n.t("s_ui_allowed"), I18n.t("s_ui_confirm"),
                            I18n.t("s_ui_blocked")},
                    new String[]{"", McpManager.ALLOW, McpManager.CONFIRM,
                            McpManager.BLOCK},
                    current,
                    new Widgets.ChoiceListener() {
                        @Override public void onChoice(String value) {
                            boolean saved = manager
                                    .setTokenCategoryLevel(tokenId,
                                            category,
                                            value.isEmpty() ? null : value);
                            activity.notice(I18n.t(saved ? "s278"
                                    : "s_mcp_permission_save_failed"));
                        }
                    }), UiLayout.matchWrap());
            Widgets.addSpaced(activity, box, block, 10);
        }
        return box;
    }

    private void showTokenOnce(String name, final String raw,
                               String extraNote) {
        if (raw == null || raw.isEmpty()) return;
        LinearLayout content = UiLayout.column(activity);
        content.addView(UiText.muted(activity,
                I18n.t("s266")
                        + I18n.t("s_ui_set_it_in_the_mcp_client_as_authorization")
                        + I18n.t("s267") + manager().address()
                        + (extraNote == null ? "" : "\n" + extraNote)));
        content.addView(UiLayout.spacer(activity, 10));
        TextView tokenView = UiText.mono(activity, raw, 12, Theme.TEXT);
        tokenView.setTextIsSelectable(true);
        UiLayout.padding(activity, tokenView, 12, 12, 12, 12);
        UiStyle.tagBackground(tokenView, Theme.ROLE_CODE_BG, 14,
                Theme.ROLE_CODE_BG);
        content.addView(tokenView, UiLayout.matchWrap());
        Dialogs.custom(activity, I18n.t("s268") + name, content,
                I18n.t("s_ui_copy_token"), new Runnable() {
                    @Override public void run() {
                        UiRows.copy(activity, I18n.t("s_tx_cfg_22"), raw);
                        activity.notice(I18n.t("s_ui_token_copied"));
                    }
                });
    }

    private View permissionsSection() {
        final McpManager manager = manager();
        LinearLayout card = Widgets.section(activity, I18n.t("s269"),
                I18n.t("s_ui_what_each_client_can_do_by_category")
                        + I18n.t("s270") + I18n.t("s271"));
        for (int i = 0; i < McpManager.CATEGORIES.length; i++) {
            final String category = McpManager.CATEGORIES[i];
            String current = manager.categoryLevel(category);
            LinearLayout block = UiLayout.column(activity);
            UiLayout.padding(activity, block, 14, 12, 14, 14);
            Ui.Style style = UiStyle.styleOf(block);
            style.bgRole = Theme.ROLE_SURFACE_2;
            style.radiusDp = 16;
            UiStyle.applyStyle(block);
            block.addView(UiText.text(activity,
                    I18n.t(CATEGORY_LABEL_KEYS[i]), 16, Theme.TEXT, true));
            block.addView(UiText.caption(activity,
                    I18n.t(CATEGORY_DESC_KEYS[i])));
            block.addView(UiLayout.spacer(activity, 10));
            block.addView(Widgets.chipChoice(activity,
                    new String[]{I18n.t("s277"), I18n.t("s_ui_allowed"),
                            I18n.t("s_ui_confirm"), I18n.t("s_ui_blocked")},
                    new String[]{"", McpManager.ALLOW, McpManager.CONFIRM,
                            McpManager.BLOCK},
                    current == null ? "" : current,
                    new Widgets.ChoiceListener() {
                        @Override public void onChoice(String value) {
                            manager.setCategoryLevel(category,
                                    value.isEmpty() ? null : value);
                            activity.notice(I18n.t("s278"));
                        }
                    }), UiLayout.matchWrap());
            Widgets.addSpaced(activity, card, block, i == 0 ? 0 : 10);
        }
        card.addView(UiLayout.spacer(activity, 10));
        card.addView(UiText.caption(activity,
                I18n.t("s279") + I18n.t("s280")));
        return card;
    }

    private View clientsSection() {
        final McpManager manager = manager();
        LinearLayout card = Widgets.section(activity,
                I18n.t("s_ui_connected_clients_2"), I18n.t("s281"));
        List<JSONObject> clients = manager.clients();
        if (clients.isEmpty()) {
            card.addView(UiText.muted(activity,
                    I18n.t("s_ui_no_client_connected_right_now")));
        }
        for (final JSONObject client : clients) {
            LinearLayout row = UiLayout.column(activity);
            row.setClickable(true);
            UiLayout.padding(activity, row, 10, 10, 10, 10);
            Ui.Style style = UiStyle.styleOf(row);
            style.bgRole = Theme.ROLE_SURFACE_2;
            style.radiusDp = 14;
            style.ripple = true;
            UiStyle.applyStyle(row);
            row.addView(UiText.text(activity,
                    "● " + client.optString("client",
                            I18n.t("s_ui_mcp_client")),
                    15, Theme.TEXT, true));
            row.addView(UiText.caption(activity,
                    I18n.t("s282") + client.optString("project", "—")
                            + I18n.t("s_ui_connected_at")
                            + date(client.optLong("connectedAt"))
                            + I18n.t("s283")
                            + date(client.optLong("lastActivity"))));
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showClientDetail(client);
                }
            });
            Widgets.addSpaced(activity, card, row, 10);
        }
        if (manager.connections().length() > 0) {
            card.addView(UiLayout.spacer(activity, 10));
            card.addView(UiText.caption(activity, I18n.t("s284")
                    + manager.connections().length()
                    + I18n.t("s_ui_record_s")));
        }
        return card;
    }

    private void showClientDetail(final JSONObject client) {
        final McpManager manager = manager();
        StringBuilder detail = new StringBuilder();
        detail.append(I18n.t("s_ui_client")).append(client.optString("client"))
                .append(I18n.t("s_ui_project"))
                .append(client.optString("project", "—"))
                .append(I18n.t("s_ui_connected_at"))
                .append(date(client.optLong("connectedAt")))
                .append(I18n.t("s285"))
                .append(date(client.optLong("lastActivity")))
                .append(I18n.t("s_ui_recent_calls"));
        for (JSONObject entry : manager.history("",
                client.optString("client"), 20)) {
            detail.append("• ").append(entry.optString("tool"))
                    .append(" — ").append(entry.optString("status"))
                    .append(" (").append(entry.optLong("durationMs"))
                    .append("ms)\n");
        }
        detail.append("\n").append(I18n.t("s_mcp_disconnect_note"));
        LinearLayout content = UiLayout.column(activity);
        TextView text = UiText.muted(activity, detail.toString());
        text.setTextIsSelectable(true);
        content.addView(text);
        Dialogs.custom(activity, client.optString("client"), content,
                I18n.t("s_ui_disconnect_client"), new Runnable() {
                    @Override public void run() {
                        manager.disconnectClient(client.optString("id"));
                        render();
                    }
                });
    }

    private View historySection() {
        LinearLayout card = UiRows.card(activity);
        com.opus.ui.components.ExpandableBox box =
                new com.opus.ui.components.ExpandableBox(
                        activity, I18n.t("s286"), I18n.t("s287"));
        box.setMaxHeightDp(280);
        box.setSectionState(com.opus.ui.core.SectionState.USER,
                "mcp-history");
        card.addView(box, UiLayout.matchWrap());
        LinearLayout list = box.content();
        list.addView(UiButtons.ghost(activity, I18n.t("s288"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Dialogs.confirm(activity, I18n.t("s289"),
                                I18n.t("s290"), I18n.t("s_ui_clear"),
                                new Runnable() {
                                    @Override public void run() {
                                        manager().clearHistory();
                                        activity.notice(I18n.t("s291"));
                                        render();
                                    }
                                });
                    }
                }), UiLayout.matchWrap());
        list.addView(UiLayout.spacer(activity, 8));
        List<JSONObject> history = manager().history("", "", 50);
        box.setHasContent(!history.isEmpty());
        if (history.isEmpty()) {
            list.addView(UiText.muted(activity,
                    I18n.t("s_ui_no_calls_recorded")));
        }
        for (final JSONObject entry : history) {
            TextView row = UiText.caption(activity,
                    date(entry.optLong("at")) + " · "
                            + entry.optString("client") + " · "
                            + entry.optString("tool") + " — "
                            + entry.optString("status"));
            row.setClickable(true);
            UiLayout.padding(activity, row, 0, 6, 0, 6);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Dialogs.info(activity, entry.optString("tool"),
                            UiText.muted(activity,
                                    I18n.t("s_ui_client")
                                            + entry.optString("client")
                                            + I18n.t("s_ui_project")
                                            + entry.optString("project")
                                            + I18n.t("s_ui_status")
                                            + entry.optString("status")
                                            + I18n.t("s292")
                                            + entry.optLong("durationMs")
                                            + "ms"
                                            + I18n.t("s_ui_arguments")
                                            + entry.optString("args")
                                            + I18n.t("s_ui_result")
                                            + entry.optString("result")),
                            I18n.t("s293"));
                }
            });
            list.addView(row, UiLayout.matchWrap());
        }
        return card;
    }

    private String date(long time) {
        if (time <= 0) return "—";
        return new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)
                .format(new Date(time));
    }
}
