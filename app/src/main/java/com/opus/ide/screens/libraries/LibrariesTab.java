package com.opus.ide.screens.libraries;

import com.opus.ui.core.I18n;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.maven.LibraryCatalog;
import com.opus.ide.components.Widgets;
import com.opus.ide.core.MainActivity;
import com.opus.ui.components.Dialogs;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiLayout;
import com.opus.ui.components.LibraryRow;
import com.opus.ui.core.UiText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Aba Bibliotecas: busca Maven Central + Google, versoes,
 * instalar/atualizar no projeto (libs.json). Logica de
 * catalogo em engine/maven/LibraryCatalog.
 */
public final class LibrariesTab {

    private final MainActivity activity;
    private final LinearLayout box;
    private Models.ProjectInfo project;
    private LinearLayout results;
    private int generation;

    public LibrariesTab(MainActivity activity, LinearLayout box) {
        this.activity = activity;
        this.box = box;
    }

    public void render(Models.ProjectInfo newProject) {
        project = newProject;
        box.removeAllViews();
        box.addView(UiText.title(activity, I18n.t("s_ui_libraries")));
        box.addView(UiText.muted(activity,
                "Maven Central + Google Maven"));
        box.addView(UiLayout.spacer(activity, 12));
        final EditText search = new EditText(activity);
        search.setHint(I18n.t("s_ui_search_library"));
        search.setSingleLine(true);
        box.addView(search, UiLayout.matchWrap());
        box.addView(UiLayout.spacer(activity, 12));
        results = UiLayout.column(activity);
        box.addView(results, UiLayout.matchWrap());
        renderInstalled();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s,
                    int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                final String query = s.toString().trim();
                if (query.length() < 3) {
                    renderInstalled();
                    return;
                }
                final int gen = ++generation;
                results.removeAllViews();
                results.addView(UiText.muted(activity,
                        I18n.t("s_ui_searching")));
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            final List<LibraryCatalog.Lib> libs =
                                    LibraryCatalog.search(query);
                            activity.runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    if (gen == generation) {
                                        renderResults(libs);
                                    }
                                }
                            });
                        } catch (final Exception e) {
                            activity.runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    results.removeAllViews();
                                    results.addView(UiText.muted(
                                            activity,
                                            I18n.t("s_ui_error") + e.getMessage()));
                                }
                            });
                        }
                    }
                }).start();
            }
        });
    }

    private List<String> installed() {
        List<String> out = new ArrayList<String>();
        try {
            File libs = new File(project.dir, "app/libs.json");
            JSONObject root = new JSONObject(Files.readText(libs));
            JSONArray impl = root.optJSONArray("implementation");
            if (impl != null) {
                for (int i = 0; i < impl.length(); i++) {
                    out.add(impl.getString(i));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void renderInstalled() {
        results.removeAllViews();
        List<String> installed = installed();
        results.addView(UiText.body(activity,
                I18n.t("s_ui_installed_in_the_project") + installed.size() + ")"));
        for (String coord : installed) {
            String[] parts = coord.split(":");
            if (parts.length < 3) continue;
            final LibraryCatalog.Lib lib = new LibraryCatalog.Lib();
            lib.group = parts[0];
            lib.artifact = parts[1];
            lib.latest = parts[2];
            lib.repo = parts[0].startsWith("androidx")
                    || parts[0].startsWith("com.google")
                    ? "google" : "central";
            results.addView(row(lib, parts[2]));
        }
        results.addView(UiLayout.spacer(activity, 16));
        results.addView(UiText.body(activity, I18n.t("s_ui_catalog")));
        for (LibraryCatalog.Lib lib : LibraryCatalog.popular()) {
            String current = null;
            for (String coord : installed) {
                if (coord.startsWith(lib.group + ":"
                        + lib.artifact + ":")) {
                    current = coord.split(":")[2];
                }
            }
            results.addView(row(lib, current));
        }
    }

    private void renderResults(List<LibraryCatalog.Lib> libs) {
        results.removeAllViews();
        List<String> installed = installed();
        for (LibraryCatalog.Lib lib : libs) {
            String current = null;
            for (String coord : installed) {
                if (coord.startsWith(lib.group + ":"
                        + lib.artifact + ":")) {
                    current = coord.split(":")[2];
                }
            }
            results.addView(row(lib, current));
        }
        if (libs.isEmpty()) {
            results.addView(UiText.muted(activity,
                    I18n.t("s_ui_nothing_found")));
        }
    }

    private View row(final LibraryCatalog.Lib lib,
                     final String current) {
        boolean update = current != null
                && !current.equals(lib.latest);
        String state = current == null ? I18n.t("s362")
                : update ? I18n.t("s_ui_update") + current + " → "
                        + lib.latest : I18n.t("s_ui_installed_2") + current;
        return LibraryRow.create(activity, lib.group,
                lib.artifact,
                lib.group + " · " + lib.repo
                        + (lib.latest.isEmpty() ? ""
                                : " · " + lib.latest),
                state, update, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showVersions(lib);
                    }
                });
    }

    private void showDetail(final LibraryCatalog.Lib lib,
                            final String current) {
        results.removeAllViews();
        results.addView(UiText.muted(activity, I18n.t("s_ui_loading")));
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    List<String> versions =
                            LibraryCatalog.versions(lib);
                    final String latest = versions.isEmpty()
                            ? lib.latest : versions.get(0);
                    final LibraryCatalog.Detail detail =
                            LibraryCatalog.details(lib, latest);
                    final List<String> top = versions.size() > 20
                            ? versions.subList(0, 20) : versions;
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            renderDetail(lib, current, latest,
                                    detail, top);
                        }
                    });
                } catch (final Exception e) {
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            activity.notice(I18n.t("s_ui_error")
                                    + e.getMessage());
                            renderInstalled();
                        }
                    });
                }
            }
        }).start();
    }

    private void renderDetail(final LibraryCatalog.Lib lib,
                              String current, final String latest,
                              LibraryCatalog.Detail d,
                              List<String> versions) {
        results.removeAllViews();
        TextView back = UiText.text(activity, I18n.t("s_ui_back"), 16,
                com.opus.ui.theme.Theme.ACCENT, false);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                renderInstalled();
            }
        });
        results.addView(back);
        results.addView(UiLayout.spacer(activity, 12));
        results.addView(LibraryRow.create(activity, lib.group,
                lib.artifact,
                lib.group + " · " + lib.repo,
                current == null ? I18n.t("s_ui_install") + latest
                        : current.equals(latest)
                                ? I18n.t("s_ui_installed_2") + current
                                : I18n.t("s_ui_update_2") + latest,
                current != null && !current.equals(latest),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        install(lib, latest);
                    }
                }));
        if (!d.name.isEmpty()) {
            results.addView(UiText.body(activity, d.name));
        }
        if (!d.description.isEmpty()) {
            results.addView(UiText.muted(activity,
                    d.description));
        }
        StringBuilder info = new StringBuilder();
        info.append(I18n.t("s_ui_coordinate")).append(lib.group).append(':')
                .append(lib.artifact).append(':').append(latest);
        if (!d.packaging.isEmpty()) {
            info.append(I18n.t("s_ui_type")).append(d.packaging);
        }
        if (!d.license.isEmpty()) {
            info.append(I18n.t("s_ui_license")).append(d.license);
        }
        if (!d.url.isEmpty()) {
            info.append(I18n.t("s_ui_site")).append(d.url);
        }
        results.addView(UiLayout.spacer(activity, 8));
        results.addView(UiText.muted(activity, info.toString()));
        if (!d.dependencies.isEmpty()) {
            results.addView(UiLayout.spacer(activity, 12));
            results.addView(UiText.body(activity,
                    I18n.t("s_ui_dependencies") + d.dependencies.size() + ")"));
            for (String dep : d.dependencies) {
                results.addView(UiText.caption(activity, dep));
            }
        }
        results.addView(UiLayout.spacer(activity, 12));
        results.addView(UiText.body(activity, I18n.t("s_build_versions")));
        for (final String version : versions) {
            results.addView(LibraryRow.create(activity, lib.group,
                    version,
                    version.equals(current) ? "instalada"
                            : version.equals(latest)
                                    ? I18n.t("s_ui_latest") : "",
                    version.equals(current) ? I18n.t("s_ui_installed_3")
                            : I18n.t("s362"),
                    false, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            install(lib, version);
                        }
                    }));
        }
    }

    private void showVersions(final LibraryCatalog.Lib lib) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<String> versions =
                            LibraryCatalog.versions(lib);
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            List<String> top = versions.size() > 20
                                    ? versions.subList(0, 20)
                                    : versions;
                            Runnable[] actions =
                                    new Runnable[top.size()];
                            for (int i = 0; i < top.size(); i++) {
                                final String version = top.get(i);
                                actions[i] = new Runnable() {
                                    @Override public void run() {
                                        install(lib, version);
                                    }
                                };
                            }
                            Dialogs.menu(activity,
                                    lib.group + ":" + lib.artifact,
                                    top.toArray(new String[0]),
                                    actions);
                        }
                    });
                } catch (Exception e) {
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            install(lib, lib.latest);
                        }
                    });
                }
            }
        }).start();
    }

    private void install(LibraryCatalog.Lib lib, String version) {
        try {
            File file = new File(project.dir, "app/libs.json");
            JSONObject root = file.isFile()
                    ? new JSONObject(Files.readText(file))
                    : new JSONObject();
            JSONArray impl = root.optJSONArray("implementation");
            if (impl == null) {
                impl = new JSONArray();
                root.put("implementation", impl);
            }
            JSONArray next = new JSONArray();
            String prefix = lib.group + ":" + lib.artifact + ":";
            for (int i = 0; i < impl.length(); i++) {
                String coord = impl.getString(i);
                if (!coord.startsWith(prefix)) next.put(coord);
            }
            next.put(prefix + version);
            root.put("implementation", next);
            Files.writeText(file, root.toString(2));
            activity.notice(lib.artifact + " " + version
                    + I18n.t("s_ui_in_the_project"));
            renderInstalled();
        } catch (Exception e) {
            activity.notice(I18n.t("s_ui_error") + e.getMessage());
        }
    }
}
