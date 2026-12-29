package com.opus.engine.plugin;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Plugin instalado + estado do usuario (bloqueio, permissoes
 * concedidas, descricao/icone ajustados pelo proprio plugin
 * via plugin.meta) + origem/hashes/historico da instalacao.
 * Snapshot: reler do PluginStore pra ver mudancas.
 */
public final class PluginInfo {

    // Estados (PluginInfo.state / PluginRuntime.state).
    public static final String STATE_INSTALLED = "installed";
    public static final String STATE_ENABLED = "enabled";
    public static final String STATE_STARTING = "starting";
    public static final String STATE_RUNNING = "running";
    public static final String STATE_STOPPING = "stopping";
    public static final String STATE_STOPPED = "stopped";
    public static final String STATE_CRASHED = "crashed";
    public static final String STATE_BLOCKED = "blocked";
    public static final String STATE_UPDATING = "updating";

    public PluginManifest manifest;
    /** Bloqueado nao inicia. */
    public boolean blocked;
    /**
     * Permissoes efetivas: concedidas pelo usuario E
     * declaradas no manifest. Nenhuma vem concedida de
     * fabrica.
     */
    public Set<String> granted = new LinkedHashSet<String>();
    /** Descricao exibida (override do plugin ou manifest). */
    public String description;
    /** Icone exibido (override do plugin ou manifest). */
    public String icon;
    /** Pasta do plugin: filesDir/plugins/<id>/. */
    public File dir;
    /**
     * Pasta de dados do plugin (storage), fora da pasta
     * instalada: filesDir/plugin-data/<id>/. Sobrevive a
     * atualizacao e reinstalacao.
     */
    public File dataDir;
    /**
     * Estado sem processo: blocked, updating ou installed.
     * Com processo, quem manda e PluginRuntime.state(id)
     * (starting/running/stopping/stopped/crashed).
     */
    public String state = STATE_INSTALLED;
    /** Nao bloqueado (pode iniciar). */
    public boolean enabled = true;
    /**
     * Origem da instalacao atual: {type:"zip", name} ou
     * {type:"url", url} sem credencial/query. null em
     * plugin instalado antes desta versao.
     */
    public JSONObject origin;
    /** SHA-256 (hex) do zip instalado, ou null (legado). */
    public String packageSha256;
    /** SHA-256 (hex) do conteudo instalado, ou null. */
    public String contentSha256;
    /** Ha hash de conteudo gravado pra verificar. */
    public boolean integrityRecorded;
    /**
     * Historico de instalacoes (mais antiga primeiro,
     * teto 20): [{version, at, origin, packageSha256}].
     */
    public List<JSONObject> history =
            new ArrayList<JSONObject>();
    /**
     * engines.opus confere com a versao da IDE conhecida
     * pelo store. null = sem engines ou IDE sem versao
     * informada ao store (nao recusar por isso).
     */
    public Boolean compatible;
    /** Epoch ms da primeira instalacao, 0 se desconhecido. */
    public long installedAt;
    /** Epoch ms da ultima atualizacao, 0 se desconhecido. */
    public long updatedAt;
}
