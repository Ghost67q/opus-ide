package com.opus.engine.linux;

import com.opus.engine.Files;

import java.io.File;
import java.io.IOException;

/**
 * Prompt curto e rcfile da sessao interativa.
 *
 * O rcfile roda depois do /etc/bash.bashrc do Debian (que
 * redefine PS1 e apaga o do ambiente) e manda no prompt.
 * Tambem define bash()/sh(): sem PTY, um "bash" puro dentro
 * da sessao herdaria o pipe e viraria shell nao-interativo
 * (sem prompt, linhas soltas na tela); a funcao transforma
 * so a chamada sem argumentos (ou -i) em bash interativo
 * com o mesmo rcfile e sem readline (quem edita a linha e
 * a UI; readline em pipe ecoava cada comando de volta).
 * Com argumentos (script, -c, ...) passa intacto pro
 * binario; "command bash" ignora a funcao. O exit do bash
 * aninhado volta pro prompt da sessao sem residuo.
 */
final class LinuxPrompt {

    /** Rc proprio da sessao interativa (guest). */
    static final String GUEST_RCFILE =
            LinuxRuntime.GUEST_HOME + "/.opus-bashrc";

/**
 * Prompt curto: so o fim do caminho
 * (../projetoatual/), encurtando conforme as colunas
 * reais que a UI grava em ~/.opus-prompt-cols
 * (zoom/largura). Caminho que cabe no orcamento
 * (40% das colunas, 16..48) mostra inteiro; home
 * vira ~/ e raiz /; pwd/caminho real intactos.
 *
 * Vai no rcfile, nao so no ambiente: o bash
 * interativo le /etc/bash.bashrc do Debian, que
 * redefine PS1 e apaga o do ambiente (provado no
 * aparelho: prompt longo com PS1 curto no env).
 * O rcfile roda depois e manda.
 */
public static final String PROMPT_PS1 = "$( _op_cols=80;"
            + " [ -r \"$HOME/.opus-prompt-cols\" ]"
            + " && read -r _op_cols"
            + " < \"$HOME/.opus-prompt-cols\";"
            + " case \"$_op_cols\" in \"\"|*[!0-9]*)"
            + " _op_cols=80;; esac;"
            + " _op_budget=$(( _op_cols * 2 / 5 ));"
            + " [ \"$_op_budget\" -lt 16 ]"
            + " && _op_budget=16;"
            + " [ \"$_op_budget\" -gt 48 ]"
            + " && _op_budget=48;"
            + " _op_p=\"$PWD\";"
            + " [ \"$_op_p\" = \"$HOME\" ] && _op_p=\"~\";"
            + " case \"$_op_p\" in \"$HOME\"/*)"
            + " _op_p=\"~${_op_p#$HOME}\";; esac;"
            + " if [ \"${#_op_p}\" -le \"$_op_budget\" ];"
            + " then [ \"$_op_p\" = \"/\" ]"
            + " && printf \"/\""
            + " || printf \"%s/\" \"$_op_p\";"
            + " else _op_tail=\"${_op_p##*/}\";"
            + " _op_rest=\"${_op_p%/*}\";"
            + " while [ -n \"$_op_rest\" ]"
            + " && [ \"$_op_rest\" != \"/\" ]"
            + " && [ \"$_op_rest\" != \"~\" ]; do"
            + " _op_comp=\"${_op_rest##*/}\";"
            + " [ $(( ${#_op_tail} + ${#_op_comp} + 5 ))"
            + " -gt \"$_op_budget\" ] && break;"
            + " _op_tail=\"$_op_comp/$_op_tail\";"
            + " _op_rest=\"${_op_rest%/*}\"; done;"
            + " _op_out=\"../$_op_tail/\";"
            + " if [ \"${#_op_out}\" -gt \"$_op_budget\" ];"
            + " then _op_keep=$(( _op_budget - 4 ));"
            + " [ \"$_op_keep\" -lt 1 ] && _op_keep=1;"
            + " _op_out=\"../${_op_tail: -_op_keep}/\";"
            + " fi; printf \"%s\" \"$_op_out\"; fi )\\$ ";

    /** Conteudo do rcfile: bashrc do usuario + prompt. */
    static String promptRcContent() {
        return "# Opus IDE: prompt curto do Console Linux.\n"
                + "[ -r \"$HOME/.bashrc\" ]"
                + " && . \"$HOME/.bashrc\"\n"
                + "PS1='" + PROMPT_PS1 + "'\n"
                + "bash() {\n"
                + "  case \"$*\" in\n"
                + "    \"\"|-i) command bash --noediting"
                + " --rcfile \"$HOME/.opus-bashrc\""
                + " +m -i ;;\n"
                + "    *) command bash \"$@\" ;;\n"
                + "  esac\n"
                + "}\n"
                + "sh() {\n"
                + "  if [ $# -eq 0 ]; then\n"
                + "    command env PS1='$ ' sh -i\n"
                + "  else\n"
                + "    command sh \"$@\"\n"
                + "  fi\n"
                + "}\n";
    }

    /**
     * Grava o rcfile na home do guest se mudou. Roda a
     * cada inicio de sessao: instalacao existente recebe
     * a correcao sem reinstalar o Debian.
     */
    static boolean ensurePromptRc(LinuxPaths paths) {
        try {
            paths.home.mkdirs();
            File rc = new File(paths.home, ".opus-bashrc");
            String content = promptRcContent();
            if (rc.isFile()
                    && content.equals(Files.readText(rc))) {
                return true;
            }
            Files.writeText(rc, content);
            return rc.isFile();
        } catch (IOException e) {
            return false;
        }
    }

    private LinuxPrompt() {}
}
