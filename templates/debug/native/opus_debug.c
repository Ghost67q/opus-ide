/* Opus native debug: signal handler + log nativo.
   Injetado em Debug; escreve no events.log do debug Java. */
#define _GNU_SOURCE
#include <signal.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>
#include <stdlib.h>
#include <jni.h>

static int g_fd = -1;
static struct sigaction g_old[NSIG];

static void write_str(const char* s) {
    if (g_fd >= 0) { ssize_t r = write(g_fd, s, strlen(s)); (void)r; }
}

static const char* sig_name(int sig) {
    switch (sig) {
        case SIGSEGV: return "SIGSEGV (acesso invalido de memoria)";
        case SIGABRT: return "SIGABRT (abort)";
        case SIGBUS:  return "SIGBUS (erro de barramento)";
        case SIGFPE:  return "SIGFPE (erro aritmetico)";
        case SIGILL:  return "SIGILL (instrucao ilegal)";
        default:      return "sinal fatal";
    }
}

static void handler(int sig, siginfo_t* info, void* ctx) {
    (void)ctx;
    char buf[256];
    int n = 0;
    const char* pre = "[opus-debug] CRASH NATIVO: ";
    write_str(pre);
    write_str(sig_name(sig));
    if (info && info->si_addr) {
        const char* mid = " em endereco ";
        write_str(mid);
        uintptr_t a = (uintptr_t)info->si_addr;
        char hex[20]; int i = 0;
        if (!a) hex[i++] = '0';
        char tmp[20]; int t = 0;
        while (a) { int d = a & 15; tmp[t++] = d < 10 ? '0'+d : 'a'+d-10; a >>= 4; }
        while (t) hex[i++] = tmp[--t];
        hex[i] = 0;
        write_str("0x"); write_str(hex);
    }
    write_str("\n[opus-debug] a culpa e da biblioteca nativa (.so),"
              " nao do Java. Veja o log nativo acima.\n");
    if (g_fd >= 0) fsync(g_fd);
    /* devolve pro handler anterior / comportamento padrao */
    sigaction(sig, &g_old[sig], NULL);
    raise(sig);
    _exit(128 + sig);
}

JNIEXPORT void JNICALL
Java_opus_debug_DebugCore_nativeInstall(JNIEnv* env, jclass cls,
                                        jstring path) {
    (void)cls;
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p) {
        g_fd = open(p, O_WRONLY | O_CREAT | O_APPEND, 0644);
        (*env)->ReleaseStringUTFChars(env, path, p);
    }
    int sigs[] = {SIGSEGV, SIGABRT, SIGBUS, SIGFPE, SIGILL};
    for (unsigned i = 0; i < sizeof(sigs)/sizeof(sigs[0]); i++) {
        struct sigaction sa;
        memset(&sa, 0, sizeof(sa));
        sa.sa_sigaction = handler;
        sa.sa_flags = SA_SIGINFO;
        sigemptyset(&sa.sa_mask);
        sigaction(sigs[i], &sa, &g_old[sigs[i]]);
    }
    write_str("[opus-debug] debug nativo ativo\n");
}

JNIEXPORT void JNICALL
Java_opus_debug_DebugCore_nativeLog(JNIEnv* env, jclass cls,
                                    jstring msg) {
    (void)cls;
    const char* m = (*env)->GetStringUTFChars(env, msg, NULL);
    if (!m) return;
    write_str("[nativo] "); write_str(m); write_str("\n");
    (*env)->ReleaseStringUTFChars(env, msg, m);
}
