package com.opus.engine;

import android.content.Context;
import android.os.Binder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Serviço que o Shizuku executa com a identidade dele (shell ou root).
 * É ele quem roda o `pm install`, então a instalação é rápida e
 * sem tela de confirmação.
 *
 * O Binder é escrito à mão (sem AIDL gerado) para a engine-lib
 * continuar Java puro.
 */
public class InstallUserService extends Binder {

    public static final String DESCRIPTOR = "com.opus.engine.IInstallUserService";
    public static final int TRANSACTION_INSTALL = 1;
    public static final int TRANSACTION_PING = 2;

    public InstallUserService() {
        attachInterface(null, DESCRIPTOR);
    }

    public InstallUserService(Context context) {
        attachInterface(null, DESCRIPTOR);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == TRANSACTION_INSTALL) {
            data.enforceInterface(DESCRIPTOR);
            String path = data.readString();
            reply.writeNoException();
            reply.writeString(doInstall(path));
            return true;
        }
        if (code == TRANSACTION_PING) {
            data.enforceInterface(DESCRIPTOR);
            reply.writeNoException();
            reply.writeInt(Process.myUid());
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    private String doInstall(String apkPath) {
        if (apkPath == null || apkPath.isEmpty()) return "ERR\ncaminho do APK vazio";
        String tmp = "/data/local/tmp/opus-install.apk";
        String script = "cp " + quote(apkPath) + " " + tmp
                + " && pm install -r -t --user 0 " + tmp
                + "; code=$?; rm -f " + tmp + "; exit $code";
        ShellResult result = shell(script);
        boolean ok = result.exit == 0 && result.output.contains("Success");
        return (ok ? "OK\n" : "ERR\n") + result.output.trim();
    }

    private static final class ShellResult {
        int exit = -1;
        String output = "";
    }

    /**
     * Shell aqui e o mecanismo, nao atalho: este servico
     * roda na identidade do Shizuku (shell/root) e o script
     * sequencia cp && pm install, limpeza do tmp sempre e
     * exit code do pm numa invocacao so. Trocar por tres
     * processos diretos muda a semantica de falha e a
     * execucao direta do pm (script do sistema) sem shell
     * nao foi provada no aparelho. Lancamento pela camada
     * central, sh absoluto do sistema (sem depender de
     * PATH), env herdado da identidade do servico.
     */
    private ShellResult shell(String script) {
        ShellResult result = new ShellResult();
        StringBuilder out = new StringBuilder();
        try {
            java.lang.Process process = ExternalProcess.builder()
                    .program("/system/bin/sh")
                    .arg("-c")
                    .arg(script)
                    .environment(ExecEnvironment.inherited())
                    .redirectErrorStream(true)
                    .start();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append('\n');
                if (out.length() > 512 * 1024) break;
            }
            result.exit = process.waitFor();
        } catch (Exception e) {
            out.append(e.getMessage());
        }
        result.output = out.toString();
        return result;
    }

    private static String quote(String path) {
        return "'" + path.replace("'", "'\\''") + "'";
    }
}
