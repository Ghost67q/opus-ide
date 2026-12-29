package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;


import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;

/**
 * Tela de dentro do projeto, montada por abas modulares:
 * ProjectScreenBase (estado/cabecalho/abas) ->
 * ProjectFilesTab -> ProjectBuildTab -> ProjectLoggerTab
 * -> ProjectExecutionTab -> ProjectConsoleTab
 * -> ProjectPluginsTab -> ProjectScreen.
 */
public final class ProjectScreen extends ProjectPluginsTab {

    public ProjectScreen(MainActivity activity) {
        super(activity);
    }
}
