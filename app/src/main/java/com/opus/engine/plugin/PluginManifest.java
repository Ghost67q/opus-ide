package com.opus.engine.plugin;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * manifest.json de um plugin (raiz do zip ou da unica pasta
 * raiz do zip). Campos simples pra UI/MCP lerem sem conhecer
 * o formato do arquivo. Ver docs/PLUGINS.md.
 *
 * Campos novos (author, license, engines.opus, contributes)
 * sao opcionais: manifest antigo sem eles continua valido.
 */
public final class PluginManifest {

    /** Slug seguro: [a-z0-9][a-z0-9._-]*, sem "..". */
    public String id;
    public String name;
    public String version;
    public String description;
    /** Caminho interno do plugin ou data URI curta. */
    public String icon;
    /** Arquivo JS de entrada, caminho relativo ao plugin. */
    public String main;
    /** HTML da UI (opcional), caminho relativo ao plugin. */
    public String ui;
    /** Permissoes declaradas (so as conhecidas). */
    public List<String> permissions = new ArrayList<String>();
    /** Autor (string ou author.name), opcional. */
    public String author;
    /** Licenca declarada (ex.: "MIT"), opcional. */
    public String license;
    /**
     * Faixa de versao da IDE (engines.opus), ex.:
     * ">=18.170", "^18.170", "18.178", "*". null = qualquer.
     */
    public String enginesOpus;
    /** contributes bruto validado, ou null se ausente. */
    public JSONObject contributes;
    /** contributes.commands: [{id, title, category?}]. */
    public List<JSONObject> commands =
            new ArrayList<JSONObject>();
    /** contributes.menus: objetos validados (forma livre). */
    public List<JSONObject> menus = new ArrayList<JSONObject>();
    /** contributes.panels: [{id, title, ...}]. */
    public List<JSONObject> panels =
            new ArrayList<JSONObject>();
    /** contributes.languages: [{id, extensions?, ...}]. */
    public List<JSONObject> languages =
            new ArrayList<JSONObject>();
}
