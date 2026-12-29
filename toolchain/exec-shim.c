
// exec-shim: permite executar binários baixados pra filesDir
// (W^X bloqueia exec direto) redirecionando exec*/posix_spawn*
// pra /system/bin/linker64, e faz /proc/self/exe apontar pro
// binário real (o driver do Clang re-executa a si mesmo com
// -cc1 usando esse caminho; sem isso ele tenta "-cc1" como path).
// OPUS_SHIM_LOG=<arquivo>: loga cada exec interceptado/recusado.
//
// Resolução genérica de processo (qualquer ferramenta instalada
// pela IDE executa de dentro de qualquer subsistema):
// - Nome solto ("git"): resolve ao lado de OPUS_EXE_PATH primeiro
//   (provado: ld.lld do clang, cujo PATH pode não ter o native-bin)
//   e depois pelo PATH do ambiente efetivo (envp quando fornecido,
//   senão environ), na ordem. Vale pra execve/execv/execvp/execl*/
//   execvpe/posix_spawn/posix_spawnp/execveat(AT_FDCWD). Em execve
//   sem busca, "./nome" existente no cwd continua sendo o alvo
//   (semântica POSIX) antes do PATH.
// - Raízes executáveis: OPUS_EXEC_ROOTS (lista separada por ':')
//   define pastas de ferramentas da IDE; binário sob uma raiz (ou
//   nos padrões /toolchain/, /gradle-tools/, /native-bin/, ou
//   == OPUS_EXE_PATH, ou resolvido ao lado dele) executa via
//   /system/bin/linker64. Caminho relativo é resolvido contra o
//   cwd (ou dirfd no execveat) antes de testar as raízes.
// - Script: "#!" é interpretado (interpretador + argumento
//   opcional); /usr/bin/env resolve o programa pelo PATH (com -S e
//   VAR=valor); interpretador sob raiz também vai via linker64;
//   interpretador inexistente (ex. /bin/sh) resolve pelo nome no
//   PATH. Script sem shebang que cairia em ENOEXEC roda via
//   /system/bin/sh (só onde o shim resolveu/transformou o alvo;
//   caminho com barra fora das raízes mantém o ENOEXEC do kernel).
// - Binário de sistema (/system, /apex, /vendor, /product, /odm)
//   executa direto, sem wrap. Nome não encontrado preserva ENOENT;
//   encontrado sem permissão utilizável preserva EACCES no fim,
//   igual à semântica do execvp (continua a busca, lembra EACCES).
// - Nunca chama execvp/posix_spawnp reais (sem recursão): a busca
//   é feita aqui e o passo final é execve/posix_spawn reais.
// - ELF estrangeiro (glibc/musl: ET_EXEC, PT_INTERP que nao e o
//   linker bionic, ou PIE estatico GNU): o linker64 recusa
//   ET_EXEC ("unexpected e_type: 2") e o kernel/seccomp mata
//   glibc estatico com SIGSYS. Com OPUS_GUEST_* no ambiente
//   (proot/loader/rootfs do ambiente Linux da IDE), executa via
//   proot com binds nos mesmos caminhos do host (raizes de
//   execucao, cwd, HOME/TMPDIR, storage): argumento absoluto
//   do chamador vale igual dentro do guest. Sem OPUS_GUEST_*,
//   comportamento antigo (linker64). Vale pra qualquer
//   binario que um plugin baixar, sem excecao por ferramenta.
// - ELF x86-64 (host que o zip oficial do SDK/NDK entrega):
//   com OPUS_QEMU_X86_64/OPUS_X86_SYSROOT, roda emulado
//   (qemu-user) dentro do proot com o sysroot amd64 como
//   raiz: /bin/sh, /usr/bin/env e /tmp gravavel existem e
//   o shim do guest (opus-x86-exec.so, LD_PRELOAD x86)
//   re-roteia filho x86 (make -> clang -> ld.lld), que sem
//   binfmt_misc morreria ENOEXEC. Sem proot, qemu direto
//   com o mesmo preload (limite: /tmp do host nao grava).
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <spawn.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#ifndef AT_FDCWD
#define AT_FDCWD (-100)
#endif
#ifndef AT_SYMLINK_NOFOLLOW
#define AT_SYMLINK_NOFOLLOW 0x100
#endif
#ifndef AT_EMPTY_PATH
#define AT_EMPTY_PATH 0x1000
#endif

extern char **environ;

static void shim_log(const char *what, const char *path,
                     const char *detail, int err) {
    int saved = errno;
    const char *log = getenv("OPUS_SHIM_LOG");
    if (!log || !log[0]) { errno = saved; return; }
    int fd = open(log, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (fd < 0) { errno = saved; return; }
    char buf[2048];
    int n = snprintf(buf, sizeof(buf),
        "[shim] %s path=%s %s errno=%d (%s) OPUS_EXE_PATH=%s\n",
        what, path ? path : "(null)", detail ? detail : "",
        err, err ? strerror(err) : "-",
        getenv("OPUS_EXE_PATH") ? getenv("OPUS_EXE_PATH") : "(null)");
    if (n > 0) {
        if (n >= (int)sizeof(buf)) n = (int)sizeof(buf) - 1;
        ssize_t w = write(fd, buf, (size_t)n); (void)w;
    }
    close(fd);
    errno = saved;
}

// ---------- utilidades de string/caminho ----------

static char *xstrdup(const char *s) {
    if (!s) return NULL;
    size_t n = strlen(s) + 1;
    char *out = malloc(n);
    if (out) memcpy(out, s, n);
    return out;
}

static char *xstrndup(const char *s, size_t n) {
    char *out = malloc(n + 1);
    if (!out) return NULL;
    memcpy(out, s, n);
    out[n] = '\0';
    return out;
}

// Junta dir + '/' + name (dir vazio = só name; dir "/" sem duplicar).
static char *join_path(const char *dir, const char *name) {
    if (!dir || !dir[0]) return xstrdup(name);
    size_t dl = strlen(dir), nl = strlen(name);
    int sep = dir[dl - 1] != '/';
    char *out = malloc(dl + sep + nl + 1);
    if (!out) return NULL;
    memcpy(out, dir, dl);
    if (sep) out[dl++] = '/';
    memcpy(out + dl, name, nl + 1);
    return out;
}

// Absolutiza contra base (cwd se base NULL) e normaliza "."/".."
// lexicalmente (sem realpath: symlink sob raiz continua sob raiz).
static char *normalize_abs(const char *path, const char *base) {
    if (!path) return NULL;
    char *joined;
    if (path[0] == '/') {
        joined = xstrdup(path);
    } else {
        char cwdbuf[4096];
        const char *b = base;
        if (!b) {
            if (!getcwd(cwdbuf, sizeof(cwdbuf))) return NULL;
            b = cwdbuf;
        }
        joined = join_path(b, path);
    }
    if (!joined) return NULL;
    // Colapsa componentes no lugar.
    char *out = malloc(strlen(joined) + 2);
    if (!out) { free(joined); return NULL; }
    size_t olen = 0;
    out[olen++] = '/';
    out[olen] = '\0';
    char *save = NULL;
    for (char *tok = strtok_r(joined, "/", &save); tok;
         tok = strtok_r(NULL, "/", &save)) {
        if (strcmp(tok, ".") == 0) continue;
        if (strcmp(tok, "..") == 0) {
            if (olen > 1) {
                olen--; // tira '/' final
                while (olen > 1 && out[olen - 1] != '/') olen--;
                out[olen] = '\0';
            }
            continue;
        }
        size_t tl = strlen(tok);
        if (olen > 1) out[olen++] = '/';
        memcpy(out + olen, tok, tl);
        olen += tl;
        out[olen] = '\0';
    }
    free(joined);
    return out;
}

static const char *env_lookup(char *const envp[], const char *name) {
    char *const *src = envp ? envp : environ;
    size_t nl = strlen(name);
    for (int i = 0; src && src[i]; i++) {
        if (strncmp(src[i], name, nl) == 0 && src[i][nl] == '=')
            return src[i] + nl + 1;
    }
    return NULL;
}

// PATH do ambiente efetivo: envp quando fornecido; se envp não
// traz PATH, environ; por fim o padrão do Android.
static const char *effective_path(char *const envp[]) {
    const char *p = env_lookup(envp, "PATH");
    if (!p && envp) p = env_lookup(NULL, "PATH");
    if (!p) p = "/system/bin:/system/xbin";
    return p;
}

// OPUS_EXE_PATH do processo atual (environ manda; envp é reserva).
static const char *self_exe_env(char *const envp[]) {
    const char *exe = getenv("OPUS_EXE_PATH");
    if ((!exe || !exe[0]) && envp) exe = env_lookup(envp, "OPUS_EXE_PATH");
    return (exe && exe[0]) ? exe : NULL;
}

// ---------- raízes executáveis ----------

static int under_prefix(const char *abs, const char *root) {
    size_t rl = strlen(root);
    while (rl > 1 && root[rl - 1] == '/') rl--;
    if (strncmp(abs, root, rl) != 0) return 0;
    return abs[rl] == '\0' || abs[rl] == '/' || rl == 1;
}

static int under_explicit_roots(const char *abs, char *const envp[]) {
    const char *roots = env_lookup(envp, "OPUS_EXEC_ROOTS");
    if (!roots && envp) roots = env_lookup(NULL, "OPUS_EXEC_ROOTS");
    if (!roots || !roots[0]) return 0;
    char *copy = xstrdup(roots);
    if (!copy) return 0;
    int hit = 0;
    char *save = NULL;
    for (char *tok = strtok_r(copy, ":", &save); tok && !hit;
         tok = strtok_r(NULL, ":", &save)) {
        if (!tok[0]) continue;
        char *root = normalize_abs(tok, NULL);
        if (root) {
            hit = under_prefix(abs, root);
            free(root);
        }
    }
    free(copy);
    return hit;
}

static int matches_pattern(const char *abs, char *const envp[]) {
    if (strstr(abs, "/toolchain/")) return 1;
    if (strstr(abs, "/gradle-tools/")) return 1;
    if (strstr(abs, "/native-bin/")) return 1;
    const char *exe = self_exe_env(envp);
    if (exe) {
        char *exe_abs = normalize_abs(exe, NULL);
        if (exe_abs) {
            int eq = strcmp(abs, exe_abs) == 0;
            free(exe_abs);
            if (eq) return 1;
        }
    }
    return 0;
}

static int is_system_path(const char *abs) {
    static const char *prefixes[] = {
        "/system/", "/apex/", "/vendor/", "/product/", "/odm/",
        "/bin/", NULL
    };
    for (int i = 0; prefixes[i]; i++)
        if (strncmp(abs, prefixes[i], strlen(prefixes[i])) == 0) return 1;
    return 0;
}

enum cand_source { SRC_SLASH, SRC_BESIDE, SRC_CWD, SRC_PATH, SRC_DIRFD };

// Wrap via linker64? Raiz explícita sempre; padrão/ao-lado só
// fora das partições de sistema (lá exec direto já funciona).
static int wrap_eligible(const char *abs, int source,
                         char *const envp[]) {
    if (under_explicit_roots(abs, envp)) return 1;
    if (is_system_path(abs)) return 0;
    if (source == SRC_BESIDE) return 1;
    return matches_pattern(abs, envp);
}

// ---------- candidatos ----------

typedef struct {
    char *abs;
    int source;
} cand_t;

typedef struct {
    cand_t *items;
    int n, cap;
    int saw_eacces;
    int passthrough; // caminho com barra fora das raízes: exec real
    int err;         // erro final sem candidato (ENOENT/EACCES/...)
} cands_t;

static int cands_add(cands_t *c, char *abs, int source) {
    if (!abs) return 0;
    for (int i = 0; i < c->n; i++) {
        if (strcmp(c->items[i].abs, abs) == 0) { free(abs); return 1; }
    }
    if (c->n == c->cap) {
        int cap = c->cap ? c->cap * 2 : 8;
        cand_t *grown = realloc(c->items, sizeof(cand_t) * cap);
        if (!grown) { free(abs); return 0; }
        c->items = grown;
        c->cap = cap;
    }
    c->items[c->n].abs = abs;
    c->items[c->n].source = source;
    c->n++;
    return 1;
}

static void cands_free(cands_t *c) {
    for (int i = 0; i < c->n; i++) free(c->items[i].abs);
    free(c->items);
    memset(c, 0, sizeof(*c));
}

// Candidato utilizável? Sob raiz/ao-lado basta ler (linker lê;
// W^X bloqueia exec mesmo com +x). Fora, precisa +x como o kernel.
static int cand_usable(const char *abs, int source, char *const envp[],
                       int *err_out) {
    struct stat st;
    if (stat(abs, &st) != 0) { *err_out = errno; return 0; }
    if (S_ISDIR(st.st_mode)) { *err_out = EACCES; return 0; }
    int need = wrap_eligible(abs, source, envp) ? R_OK : X_OK;
    if (access(abs, need) != 0) { *err_out = errno; return 0; }
    return 1;
}

// Ao lado de OPUS_EXE_PATH (ld.lld do clang). NULL se não existe.
static char *beside_exe_path(const char *name, char *const envp[]) {
    const char *exe = self_exe_env(envp);
    if (!exe) return NULL;
    const char *slash = strrchr(exe, '/');
    if (!slash) return NULL;
    char *dir = xstrndup(exe, (size_t)(slash - exe));
    if (!dir) return NULL;
    char *joined = join_path(dir[0] ? dir : "/", name);
    free(dir);
    if (!joined) return NULL;
    char *abs = normalize_abs(joined, NULL);
    free(joined);
    return abs;
}

static void collect_path_cands(cands_t *c, const char *name,
                               char *const envp[]) {
    const char *path = effective_path(envp);
    char *copy = xstrdup(path);
    if (!copy) return;
    // strtok_r pula entradas vazias; PATH vazio/:: = cwd. Trata
    // manualmente pra preservar a ordem e as entradas vazias.
    char *p = copy;
    for (;;) {
        char *colon = strchr(p, ':');
        if (colon) *colon = '\0';
        char *joined = join_path(p[0] ? p : ".", name);
        char *abs = joined ? normalize_abs(joined, NULL) : NULL;
        free(joined);
        if (abs) {
            int err = 0;
            if (cand_usable(abs, SRC_PATH, envp, &err)) {
                cands_add(c, abs, SRC_PATH);
            } else {
                if (err == EACCES) c->saw_eacces = 1;
                free(abs);
            }
        }
        if (!colon) break;
        p = colon + 1;
    }
    free(copy);
}

// Nome solto: ao-lado, depois (sem busca) ./nome, depois PATH.
static void collect_bare(cands_t *c, const char *name,
                         char *const envp[], int search) {
    char *beside = beside_exe_path(name, envp);
    if (beside) {
        int err = 0;
        if (cand_usable(beside, SRC_BESIDE, envp, &err)) {
            cands_add(c, beside, SRC_BESIDE);
        } else {
            if (err == EACCES) c->saw_eacces = 1;
            free(beside);
        }
    }
    if (!search) {
        char *cwd_abs = normalize_abs(name, NULL);
        struct stat st;
        if (cwd_abs && stat(cwd_abs, &st) == 0) {
            // ./nome existe: é o alvo POSIX, sem cair no PATH.
            int err = 0;
            if (cand_usable(cwd_abs, SRC_CWD, envp, &err)) {
                cands_add(c, cwd_abs, SRC_CWD);
            } else {
                c->saw_eacces = 1;
                free(cwd_abs);
            }
            if (c->n == 0) c->err = EACCES;
            return;
        }
        if (cwd_abs && errno == EACCES) c->saw_eacces = 1;
        free(cwd_abs);
    }
    collect_path_cands(c, name, envp);
    if (c->n == 0) c->err = c->saw_eacces ? EACCES : ENOENT;
}

// Caminho com barra (ou relativo ao dirfd): candidato único.
// Fora das raízes, passthrough pro exec real (kernel decide,
// inclusive ENOEXEC de script sem shebang) — exceto script com
// shebang que o kernel não resolveria, tratado no plano.
static void collect_slash(cands_t *c, const char *path,
                          const char *base, int source,
                          char *const envp[]) {
    char *abs = normalize_abs(path, base);
    if (!abs) { c->err = ENOMEM; return; }
    int eligible = wrap_eligible(abs, source, envp);
    struct stat st;
    if (stat(abs, &st) != 0) {
        int err = errno;
        free(abs);
        if (eligible) c->err = err;
        else c->passthrough = 1;
        return;
    }
    if (S_ISDIR(st.st_mode)) {
        free(abs);
        if (eligible) c->err = EACCES;
        else c->passthrough = 1;
        return;
    }
    if (eligible && access(abs, R_OK) != 0) {
        c->err = errno;
        free(abs);
        return;
    }
    if (!eligible && access(abs, X_OK) != 0) {
        free(abs);
        c->passthrough = 1;
        return;
    }
    cands_add(c, abs, source);
}

// ---------- plano de execução ----------

typedef struct {
    int passthrough;
    int err;
    char *exec_path;  // owned
    char **argv;      // owned array, elementos emprestados/owned
    char **env;       // owned array ou NULL (usa envp original)
    char *env_entry;  // owned (OPUS_EXE_PATH=...)
    char *owned[160]; // strings referenciadas por argv/env
    int nowned;
} plan_t;

static void plan_free(plan_t *p) {
    free(p->exec_path);
    free(p->argv);
    free(p->env);
    free(p->env_entry);
    for (int i = 0; i < p->nowned; i++) free(p->owned[i]);
    memset(p, 0, sizeof(*p));
}

static char *plan_own(plan_t *p, char *s) {
    if (s && p->nowned < 160) p->owned[p->nowned++] = s;
    return s;
}

static int argv_count(char *const argv[]) {
    int n = 0;
    while (argv && argv[n]) n++;
    return n;
}

// Ambiente do filho com OPUS_EXE_PATH = programa final (sem isso o
// ld.lld filho herdava o caminho do clang e /proc/self/exe
// apontava pro driver, nao pro linker) + extras VAR=valor do env.
// Guest (proot): LD_PRELOAD/LD_LIBRARY_PATH do host saem (shim
// bionic nao carrega em glibc e lib do host sombreia a do
// rootfs), PROOT_LOADER/PROOT_TMP_DIR entram,
// PROOT_DONT_POLLUTE_ROOTFS=1 idem (sem ele o PRoot cria
// placeholder de bind dentro do rootfs compartilhado e a
// instancia que termina remove o placeholder que outra
// instancia paralela ainda usa: arquivo some da visao do
// guest no meio do build) e o PATH ganha os
// diretorios padrao do guest na frente (filho que chama "sh"
// pelo nome acha o do rootfs; o PATH do host continua atras,
// com binds nos mesmos caminhos).
static int env_name_is(const char *entry, const char *name) {
    size_t nl = strlen(name);
    return strncmp(entry, name, nl) == 0 && entry[nl] == '=';
}

static char *env_join2(const char *name, const char *value) {
    size_t nl = strlen(name), vl = strlen(value);
    char *out = malloc(nl + 1 + vl + 1);
    if (!out) return NULL;
    memcpy(out, name, nl);
    out[nl] = '=';
    memcpy(out + nl + 1, value, vl + 1);
    return out;
}

static const char *guest_env(char *const envp[], const char *name) {
    const char *v = env_lookup(envp, name);
    if (!v && envp) v = env_lookup(NULL, name);
    return (v && v[0]) ? v : NULL;
}

static int plan_set_env_guest(plan_t *p, const char *prog,
                              char *const envp[], char *extras[],
                              int nextras, int guest) {
    char *const *src = envp ? envp : environ;
    int n = 0;
    while (src && src[n]) n++;
    p->env = malloc(sizeof(char *) * (n + nextras + 8));
    if (!p->env) return 0;
    p->env_entry = env_join2("OPUS_EXE_PATH", prog);
    if (!p->env_entry) return 0;
    const char *guest_loader = guest
        ? guest_env(envp, "OPUS_GUEST_LOADER") : NULL;
    const char *guest_tmp = guest
        ? guest_env(envp, "OPUS_GUEST_TMP") : NULL;
    int j = 0;
    for (int i = 0; i < n; i++) {
        if (env_name_is(src[i], "OPUS_EXE_PATH")) continue;
        // guest==2 (qemu dentro do proot): LD_LIBRARY_PATH
        // do host FICA (o qemu bionic precisa das .so dele);
        // quem limpa pro guest x86 e o -E do qemu.
        if (guest && (env_name_is(src[i], "LD_PRELOAD") ||
                      (guest == 1 &&
                       env_name_is(src[i], "LD_LIBRARY_PATH")) ||
                      env_name_is(src[i], "PROOT_LOADER") ||
                      env_name_is(src[i], "PROOT_TMP_DIR") ||
                      env_name_is(src[i],
                                  "PROOT_DONT_POLLUTE_ROOTFS") ||
                      env_name_is(src[i], "PATH")))
            continue;
        int overridden = 0;
        for (int k = 0; k < nextras; k++) {
            const char *eq = strchr(extras[k], '=');
            if (eq && strncmp(src[i], extras[k],
                              (size_t)(eq - extras[k]) + 1) == 0)
                overridden = 1;
        }
        if (!overridden) p->env[j++] = src[i];
    }
    for (int k = 0; k < nextras; k++) p->env[j++] = extras[k];
    if (guest) {
        const char *old_path = effective_path(envp);
        const char *guest_dirs =
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
            "/usr/bin:/sbin:/bin";
        size_t need = strlen(guest_dirs) + 1 + strlen(old_path) + 1;
        char *path_value = malloc(need);
        if (!path_value) return 0;
        snprintf(path_value, need, "%s:%s", guest_dirs, old_path);
        char *path_entry = env_join2("PATH", path_value);
        free(path_value);
        if (!path_entry) return 0;
        p->env[j++] = plan_own(p, path_entry);
        if (guest_loader) {
            char *e = env_join2("PROOT_LOADER", guest_loader);
            if (!e) return 0;
            p->env[j++] = plan_own(p, e);
        }
        if (guest_tmp) {
            char *e = env_join2("PROOT_TMP_DIR", guest_tmp);
            if (!e) return 0;
            p->env[j++] = plan_own(p, e);
        }
        {
            char *e = env_join2("PROOT_DONT_POLLUTE_ROOTFS",
                                "1");
            if (!e) return 0;
            p->env[j++] = plan_own(p, e);
        }
    }
    p->env[j++] = p->env_entry;
    p->env[j] = NULL;
    return 1;
}

static int plan_set_env(plan_t *p, const char *prog,
                        char *const envp[], char *extras[],
                        int nextras) {
    return plan_set_env_guest(p, prog, envp, extras, nextras, 0);
}


// Lê o começo do arquivo. Retorna bytes lidos ou -1 (errno).
static int read_head(const char *abs, char *buf, size_t cap) {
    int fd = open(abs, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    ssize_t n = read(fd, buf, cap - 1);
    int saved = errno;
    close(fd);
    errno = saved;
    if (n < 0) return -1;
    buf[n] = '\0';
    return (int)n;
}

// Resolve interpretador/programa solto: ao-lado + PATH, primeiro
// utilizável. Retorna caminho absoluto owned ou NULL.
static char *resolve_program(const char *name, char *const envp[],
                             int *source_out) {
    cands_t c;
    memset(&c, 0, sizeof(c));
    collect_bare(&c, name, envp, 1);
    char *out = NULL;
    if (c.n > 0) {
        out = c.items[0].abs;
        *source_out = c.items[0].source;
        c.items[0].abs = NULL;
    }
    cands_free(&c);
    return out;
}


// ---------- ELF estrangeiro (glibc/musl) via proot ----------
//
// O linker bionic so carrega ET_DYN com interp dele. Binario
// Linux comum que plugin baixa (protoc e afins) e ET_EXEC
// estatico glibc ou ET_DYN com interp ld-linux/ld-musl: via
// linker64 morre "unexpected e_type: 2"/interp ausente, direto
// morre W^X/SIGSYS (seccomp). O proot do ambiente Linux carrega
// os dois (loader proprio + tratamento de SIGSYS), com o
// rootfs Debian pras libs dinamicas; estatico nem precisa do
// rootfs (root vazio + binds basta, provado no aparelho).

static unsigned rd16le(const unsigned char *b) {
    return (unsigned)b[0] | ((unsigned)b[1] << 8);
}
static unsigned rd32le(const unsigned char *b) {
    return (unsigned)b[0] | ((unsigned)b[1] << 8) |
           ((unsigned)b[2] << 16) | ((unsigned)b[3] << 24);
}
static unsigned long long rd64le(const unsigned char *b) {
    return (unsigned long long)rd32le(b) |
           ((unsigned long long)rd32le(b + 4) << 32);
}

static int host_machine(void) {
#if defined(__aarch64__)
    return 183;
#elif defined(__arm__)
    return 40;
#elif defined(__x86_64__)
    return 62;
#elif defined(__i386__)
    return 3;
#else
    return -1;
#endif
}

// 1 = estrangeiro (guest), 0 = nativo/desconhecido (linker64).
static int elf_foreign(const char *abs) {
    int fd = open(abs, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    unsigned char eh[64];
    ssize_t hn = read(fd, eh, sizeof(eh));
    if (hn < 52 || memcmp(eh, "\x7f" "ELF", 4) != 0) {
        close(fd);
        return 0;
    }
    int elf64 = eh[4] == 2;
    if (eh[5] == 2) { close(fd); return 0; } // big-endian: nao e daqui
    unsigned type = rd16le(eh + 16);
    unsigned machine = rd16le(eh + 18);
    if ((int)machine != host_machine()) { close(fd); return 0; }
    if (type == 2) { close(fd); return 1; } // ET_EXEC
    if (type != 3) { close(fd); return 0; } // nem ET_DYN
    unsigned long long phoff = elf64 ? rd64le(eh + 32)
                                     : rd32le(eh + 28);
    unsigned phentsize = rd16le(eh + (elf64 ? 54 : 42));
    unsigned phnum = rd16le(eh + (elf64 ? 56 : 44));
    if (phoff == 0 || phentsize < (elf64 ? 56u : 32u) ||
        phnum == 0 || phnum > 128) {
        close(fd);
        return eh[7] == 3; // sem phdr: OSABI GNU = estatico
    }
    int foreign = -1;
    for (unsigned i = 0; i < phnum && foreign < 0; i++) {
        unsigned char ph[56];
        if (pread(fd, ph, elf64 ? 56 : 32,
                  (off_t)(phoff + (unsigned long long)i *
                          phentsize)) < (elf64 ? 56 : 32))
            break;
        unsigned ptype = rd32le(ph);
        if (ptype != 3) continue; // PT_INTERP
        unsigned long long off = elf64 ? rd64le(ph + 8)
                                       : rd32le(ph + 4);
        unsigned long long filesz = elf64 ? rd64le(ph + 32)
                                          : rd32le(ph + 16);
        char interp[256];
        size_t want = filesz > 0 && filesz < sizeof(interp)
            ? (size_t)filesz : sizeof(interp) - 1;
        ssize_t in = pread(fd, interp, want, (off_t)off);
        if (in <= 0) break;
        interp[in] = '\0';
        // Interp bionic: /system/bin/linker64, /apex/.../linker.
        foreign = strstr(interp, "linker") &&
                  (strncmp(interp, "/system/", 8) == 0 ||
                   strncmp(interp, "/apex/", 6) == 0 ||
                   strncmp(interp, "/vendor/", 8) == 0)
            ? 0 : 1;
    }
    close(fd);
    if (foreign >= 0) return foreign;
    // ET_DYN sem interp: PIE estatico. GNU = glibc (SIGSYS
    // direto); SYSV = bionic, linker64 resolve.
    return eh[7] == 3;
}

// Guest configurado? OPUS_GUEST_PROOT/ROOT existentes.
static int guest_configured(char *const envp[],
                            const char **proot_out,
                            const char **root_out) {
    const char *proot = guest_env(envp, "OPUS_GUEST_PROOT");
    const char *root = guest_env(envp, "OPUS_GUEST_ROOT");
    if (!proot || !root) return 0;
    struct stat st;
    if (stat(proot, &st) != 0 || S_ISDIR(st.st_mode)) return 0;
    if (stat(root, &st) != 0 || !S_ISDIR(st.st_mode)) return 0;
    *proot_out = proot;
    *root_out = root;
    return 1;
}

typedef struct {
    char **items;
    int n, cap;
    char *bound[64]; // caminhos guest ja ligados (owned)
    int nbound;
} argv_builder_t;

static int ab_push(argv_builder_t *b, char *s) {
    if (!s) return 0;
    if (b->n + 2 > b->cap) {
        int cap = b->cap ? b->cap * 2 : 32;
        char **grown = realloc(b->items, sizeof(char *) * cap);
        if (!grown) return 0;
        b->items = grown;
        b->cap = cap;
    }
    b->items[b->n++] = s;
    b->items[b->n] = NULL;
    return 1;
}

// Bind host->guest se o host existe e o guest ainda nao esta
// coberto por bind anterior (mesmo caminho ou pai ligado).
static int ab_bind(plan_t *p, argv_builder_t *b,
                   const char *host, const char *guest) {
    struct stat st;
    if (!host || !host[0] || stat(host, &st) != 0) return 1;
    char *g = normalize_abs(guest, NULL);
    if (!g) return 0;
    for (int i = 0; i < b->nbound; i++) {
        if (under_prefix(g, b->bound[i])) { free(g); return 1; }
    }
    if (b->nbound >= 64) { free(g); return 1; }
    char *spec;
    if (strcmp(host, g) == 0) {
        spec = xstrdup(host);
    } else {
        size_t need = strlen(host) + 1 + strlen(g) + 1;
        spec = malloc(need);
        if (spec) snprintf(spec, need, "%s:%s", host, g);
    }
    if (!spec) { free(g); return 0; }
    b->bound[b->nbound++] = g;
    return ab_push(b, "-b") && ab_push(b, plan_own(p, spec));
}

// Formas alias do mesmo diretorio no Android: getFilesDir
// devolve /data/user/0/<pkg>/..., o Gradle canonicaliza e
// passa argumento /data/data/<pkg>/... (mesmo inode, bind
// numa forma nao cobre a outra no guest). Storage idem.
// Bind nas duas formas: argumento absoluto do chamador vale
// igual dentro do guest, venha na forma que vier.
static const char *const kPathAliases[][2] = {
    {"/data/data", "/data/user/0"},
    {"/data/user/0", "/data/data"},
    {"/storage/emulated/0", "/storage/self/primary"},
    {"/storage/self/primary", "/storage/emulated/0"},
    {"/storage/emulated/0", "/sdcard"},
    {"/sdcard", "/storage/emulated/0"},
    {NULL, NULL},
};

static int ab_bind_same(plan_t *p, argv_builder_t *b,
                        const char *path) {
    if (!path || !path[0] || path[0] != '/') return 1;
    char *abs = normalize_abs(path, NULL);
    if (!abs) return 0;
    int ok = ab_bind(p, b, abs, abs);
    for (int i = 0; ok && kPathAliases[i][0]; i++) {
        const char *from = kPathAliases[i][0];
        const char *to = kPathAliases[i][1];
        size_t fl = strlen(from);
        if (strncmp(abs, from, fl) != 0) continue;
        if (abs[fl] != '\0' && abs[fl] != '/') continue;
        size_t need = strlen(to) + strlen(abs + fl) + 1;
        char *variant = malloc(need);
        if (!variant) { ok = 0; break; }
        snprintf(variant, need, "%s%s", to, abs + fl);
        ok = ab_bind(p, b, abs, variant);
        free(variant);
    }
    free(abs);
    return ok;
}

// Binds padrao do guest: sistema, tmp/home, resolv.conf,
// raizes de execucao, cwd, pasta do alvo, HOME/TMPDIR e
// storage — mesmos caminhos do host, pra argumento
// absoluto do chamador valer dentro do guest. cwd sai em
// cwdbuf (o -w do proot usa o mesmo).
static int ab_bind_standard(plan_t *p, argv_builder_t *b,
                            const char *root,
                            const char *target,
                            char *const envp[],
                            char *cwdbuf, size_t cwdcap) {
    const char *cwd = getcwd(cwdbuf, cwdcap)
        ? cwdbuf : "/";
    if (cwd != cwdbuf) snprintf(cwdbuf, cwdcap, "%s", cwd);
    int ok = ab_bind(p, b, "/dev", "/dev");
    ok = ok && ab_bind(p, b, "/proc", "/proc");
    ok = ok && ab_bind(p, b, "/sys", "/sys");
    // Bionic dentro do guest (filho /system/bin/... do binario
    // estrangeiro) acha interp e libs nos caminhos reais.
    ok = ok && ab_bind(p, b, "/system", "/system");
    ok = ok && ab_bind(p, b, "/apex", "/apex");
    ok = ok && ab_bind(p, b, "/linkerconfig/ld.config.txt",
                       "/linkerconfig/ld.config.txt");
    const char *guest_tmp = guest_env(envp, "OPUS_GUEST_TMP");
    if (ok && guest_tmp)
        ok = ab_bind(p, b, guest_tmp, "/tmp");
    const char *guest_home = guest_env(envp, "OPUS_GUEST_HOME");
    if (ok && guest_home)
        ok = ab_bind(p, b, guest_home, "/root");
    const char *resolv = guest_env(envp, "OPUS_RESOLV");
    if (ok && resolv) {
        char *etc = join_path(root, "etc");
        struct stat st;
        if (etc && stat(etc, &st) == 0 && S_ISDIR(st.st_mode))
            ok = ab_bind(p, b, resolv, "/etc/resolv.conf");
        free(etc);
    }
    // Raizes de execucao: onde mora ferramenta baixada e a
    // copia de trabalho do projeto (args absolutos).
    const char *roots = env_lookup(envp, "OPUS_EXEC_ROOTS");
    if (!roots && envp) roots = env_lookup(NULL, "OPUS_EXEC_ROOTS");
    if (ok && roots) {
        char *copy = xstrdup(roots);
        char *save = NULL;
        for (char *tok = copy ? strtok_r(copy, ":", &save) : NULL;
             ok && tok; tok = strtok_r(NULL, ":", &save))
            ok = ab_bind_same(p, b, tok);
        free(copy);
    }
    ok = ok && ab_bind_same(p, b, cwdbuf);
    // Pasta do alvo (fora das raizes tambem executa).
    if (ok) {
        char *dir = xstrdup(target);
        char *slash = dir ? strrchr(dir, '/') : NULL;
        if (slash && slash != dir) {
            *slash = '\0';
            ok = ab_bind_same(p, b, dir);
        }
        free(dir);
    }
    ok = ok && ab_bind_same(p, b, guest_env(envp, "HOME"));
    ok = ok && ab_bind_same(p, b, guest_env(envp, "TMPDIR"));
    ok = ok && ab_bind_same(p, b, "/storage/emulated/0");
    return ok;
}

static int ab_proot_head(plan_t *p, argv_builder_t *b,
                         const char *proot,
                         const char *root) {
    return ab_push(b, plan_own(p, xstrdup(proot))) &&
           ab_push(b, "-0") &&
           ab_push(b, "--link2symlink") &&
           ab_push(b, "--kill-on-exit") &&
           ab_push(b, "-r") &&
           ab_push(b, plan_own(p, xstrdup(root)));
}

static void ab_free_bound(argv_builder_t *b) {
    for (int i = 0; i < b->nbound; i++) free(b->bound[i]);
    b->nbound = 0;
}

// Plano guest: proot -0 --link2symlink --kill-on-exit -r root
// -b ... -w cwd target args.
static int build_guest_plan(plan_t *p, char *target,
                            char **cur, char *const envp[],
                            char *extras[], int nextras,
                            const char *proot, const char *root) {
    argv_builder_t b;
    memset(&b, 0, sizeof(b));
    char cwdbuf[4096];
    int ok = ab_proot_head(p, &b, proot, root) &&
             ab_bind_standard(p, &b, root, target, envp,
                              cwdbuf, sizeof(cwdbuf));
    ok = ok && ab_push(&b, "-w") &&
         ab_push(&b, plan_own(p, xstrdup(cwdbuf))) &&
         ab_push(&b, plan_own(p, target));
    int cn = argv_count(cur);
    for (int i = 1; ok && i < cn; i++) ok = ab_push(&b, cur[i]);
    ab_free_bound(&b);
    if (!ok) {
        free(b.items);
        return 0;
    }
    p->exec_path = xstrdup(proot);
    p->argv = b.items;
    free(cur);
    return p->exec_path &&
           plan_set_env_guest(p, target, envp, extras, nextras, 1);
}


// ---------- ELF x86-64 via qemu-user ----------
//
// O zip oficial do SDK/NDK so traz host x86_64 (aidl,
// llvm-rs-cc, clang do NDK) e plugin baixa binario
// linux-x86_64: linker/kernel recusam EM_X86_64. Com
// OPUS_QEMU_X86_64/OPUS_X86_SYSROOT no ambiente, executa
// emulado. O qemu roda DENTRO do proot com o sysroot
// amd64 como raiz (quando OPUS_GUEST_* existe): so assim
// /bin/sh, /usr/bin/env, coreutils e /tmp gravavel
// existem pro guest — make com -O cria tmpfile em /tmp
// fixo e receita chama /bin/sh. Filho x86 do guest nao
// re-executa sozinho (sem binfmt_misc o kernel recusa
// EM_X86_64): o preload x86 opus-x86-exec.so dentro do
// guest intercepta a familia exec e re-roteia pra
// linker64 + qemu de novo (make -> clang -> ld.lld).
// Ambiente do guest vai por -E do qemu; OPUS_HOST_*
// guarda preload/libs do host pra filho ARM restaurar.
// Sem proot: qemu direto com o mesmo preload; limite
// honesto: /tmp continua o do host (nao gravavel).

static int elf_machine_of(const char *abs) {
    int fd = open(abs, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    unsigned char eh[20];
    ssize_t hn = read(fd, eh, sizeof(eh));
    close(fd);
    if (hn < 20 || memcmp(eh, "\x7f" "ELF", 4) != 0)
        return -1;
    return (int)rd16le(eh + 18);
}

static int qemu_configured(char *const envp[],
                           const char **qemu_out,
                           const char **sysroot_out) {
    const char *qemu = guest_env(envp, "OPUS_QEMU_X86_64");
    const char *sysroot = guest_env(envp, "OPUS_X86_SYSROOT");
    if (!qemu || !sysroot) return 0;
    struct stat st;
    if (stat(qemu, &st) != 0 || S_ISDIR(st.st_mode))
        return 0;
    if (stat(sysroot, &st) != 0 || !S_ISDIR(st.st_mode))
        return 0;
    *qemu_out = qemu;
    *sysroot_out = sysroot;
    return 1;
}

static int append_lib_dir(char *buf, size_t cap,
                          const char *dir) {
    struct stat st;
    if (!dir || stat(dir, &st) != 0 || !S_ISDIR(st.st_mode))
        return 1;
    size_t len = strlen(buf);
    size_t need = len + (len ? 1 : 0) + strlen(dir) + 1;
    if (need > cap) return 0;
    snprintf(buf + len, cap - len, "%s%s",
             len ? ":" : "", dir);
    return 1;
}

// Libs x86 do guest: vizinhas do alvo (build-tools/lib64,
// NDK lib64, pasta do alvo) + as do sysroot. in_proot:
// sysroot e a raiz, caminho do guest e /usr/lib/...;
// fora, caminho do host dentro do sysroot.
static int qemu_libs(char *buf, size_t cap,
                     const char *target,
                     const char *sysroot, int in_proot) {
    buf[0] = '\0';
    char *dir = xstrdup(target);
    char *slash = dir ? strrchr(dir, '/') : NULL;
    if (slash && slash != dir) *slash = '\0';
    int ok = dir != NULL;
    if (ok) {
        char *lib64 = join_path(dir, "lib64");
        ok = append_lib_dir(buf, cap, lib64);
        free(lib64);
        char *parent = xstrdup(dir);
        char *pslash = parent ? strrchr(parent, '/') : NULL;
        if (pslash && pslash != parent) {
            *pslash = '\0';
            char *plib64 = join_path(parent, "lib64");
            ok = ok && append_lib_dir(buf, cap, plib64);
            free(plib64);
        }
        free(parent);
        ok = ok && append_lib_dir(buf, cap, dir);
    }
    free(dir);
    if (in_proot) {
        ok = ok && append_lib_dir(
            buf, cap, "/usr/lib/x86_64-linux-gnu");
        ok = ok && append_lib_dir(
            buf, cap, "/lib/x86_64-linux-gnu");
    } else {
        char *syslibs = join_path(
            sysroot, "usr/lib/x86_64-linux-gnu");
        ok = ok && append_lib_dir(buf, cap, syslibs);
        free(syslibs);
        syslibs = join_path(sysroot, "lib/x86_64-linux-gnu");
        ok = ok && append_lib_dir(buf, cap, syslibs);
        free(syslibs);
    }
    return ok;
}

// Entradas -E do qemu pro ambiente do guest x86.
static int ab_qemu_env(plan_t *p, argv_builder_t *b,
                       char *const envp[],
                       const char *qemu,
                       const char *sysroot,
                       const char *libs, int in_proot) {
    const char *host_preload =
        env_lookup(envp, "LD_PRELOAD");
    if (!host_preload && envp)
        host_preload = env_lookup(NULL, "LD_PRELOAD");
    const char *host_libs =
        env_lookup(envp, "LD_LIBRARY_PATH");
    if (!host_libs && envp)
        host_libs = env_lookup(NULL, "LD_LIBRARY_PATH");
    const char *old_path = effective_path(envp);
    char guest_path[4096];
    if (in_proot) {
        snprintf(guest_path, sizeof(guest_path),
                 "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
                 "/usr/bin:/sbin:/bin:%s", old_path);
    } else {
        snprintf(guest_path, sizeof(guest_path),
                 "%s/bin:%s/usr/bin:%s",
                 sysroot, sysroot, old_path);
    }
    char preload[4096];
    if (in_proot) {
        snprintf(preload, sizeof(preload),
                 "/usr/lib/x86_64-linux-gnu/"
                 "opus-x86-exec.so");
    } else {
        snprintf(preload, sizeof(preload),
                 "%s/usr/lib/x86_64-linux-gnu/"
                 "opus-x86-exec.so", sysroot);
    }
    const char *names[] = {
        "LD_LIBRARY_PATH", "LD_PRELOAD", "PATH",
        "OPUS_QEMU_X86_64", "OPUS_X86_SYSROOT",
        "OPUS_X86_IN_PROOT", "OPUS_HOST_LD_PRELOAD",
        "OPUS_HOST_LD_LIBRARY_PATH", NULL,
    };
    const char *values[] = {
        libs, preload, guest_path, qemu, sysroot,
        in_proot ? "1" : "",
        host_preload ? host_preload : "",
        host_libs ? host_libs : "", NULL,
    };
    int ok = 1;
    for (int i = 0; ok && names[i]; i++) {
        char *entry = env_join2(names[i], values[i]);
        ok = entry && ab_push(b, "-E") &&
             ab_push(b, plan_own(p, entry));
    }
    return ok;
}

static int build_qemu_plan(plan_t *p, char *target,
                           char **cur, char *const envp[],
                           char *extras[], int nextras,
                           const char *qemu,
                           const char *sysroot) {
    const char *proot = NULL;
    const char *guest_root = NULL;
    int in_proot = guest_configured(envp, &proot,
                                    &guest_root);
    char libs[4096];
    if (!qemu_libs(libs, sizeof(libs), target, sysroot,
                   in_proot))
        return 0;
    argv_builder_t b;
    memset(&b, 0, sizeof(b));
    int ok = 1;
    if (in_proot) {
        char cwdbuf[4096];
        ok = ab_proot_head(p, &b, proot, sysroot) &&
             ab_bind_standard(p, &b, sysroot, target,
                              envp, cwdbuf,
                              sizeof(cwdbuf));
        // Qemu, sysroot e preload/libs do host nos mesmos
        // caminhos: o shim do guest re-executa linker64 +
        // qemu e filho ARM restaura OPUS_HOST_* daqui.
        ok = ok && ab_bind_same(p, &b, qemu);
        ok = ok && ab_bind_same(p, &b, sysroot);
        const char *host_preload =
            env_lookup(envp, "LD_PRELOAD");
        if (!host_preload && envp)
            host_preload = env_lookup(NULL, "LD_PRELOAD");
        if (ok && host_preload && host_preload[0] == '/') {
            char *dir = xstrdup(host_preload);
            char *slash = dir ? strrchr(dir, '/') : NULL;
            if (slash && slash != dir) {
                *slash = '\0';
                ok = ab_bind_same(p, &b, dir);
            }
            free(dir);
        }
        const char *host_libs =
            env_lookup(envp, "LD_LIBRARY_PATH");
        if (!host_libs && envp)
            host_libs = env_lookup(NULL,
                                   "LD_LIBRARY_PATH");
        if (ok && host_libs) {
            char *copy = xstrdup(host_libs);
            char *save = NULL;
            for (char *tok = copy
                     ? strtok_r(copy, ":", &save) : NULL;
                 ok && tok;
                 tok = strtok_r(NULL, ":", &save))
                ok = ab_bind_same(p, &b, tok);
            free(copy);
        }
        ok = ok && ab_push(&b, "-w") &&
             ab_push(&b, plan_own(p, xstrdup(cwdbuf)));
    }
    ok = ok && ab_push(&b, "/system/bin/linker64") &&
         ab_push(&b, plan_own(p, xstrdup(qemu))) &&
         ab_push(&b, "-L") &&
         ab_push(&b, plan_own(p, xstrdup(
             in_proot ? "/" : sysroot))) &&
         ab_qemu_env(p, &b, envp, qemu, sysroot, libs,
                     in_proot) &&
         ab_push(&b, plan_own(p, target));
    int cn = argv_count(cur);
    for (int i = 1; ok && i < cn; i++) ok = ab_push(&b, cur[i]);
    ab_free_bound(&b);
    if (!ok) {
        free(b.items);
        return 0;
    }
    p->exec_path = xstrdup(in_proot ? proot
                                    : "/system/bin/linker64");
    p->argv = b.items;
    free(cur);
    if (!p->exec_path) return 0;
    // Ambiente do processo proot/qemu (host): preload sai,
    // libs do host ficam pro qemu linkar, PATH ganha o
    // guest na frente. Sem proot, ambiente normal.
    return in_proot
        ? plan_set_env_guest(p, target, envp, extras,
                             nextras, 2)
        : plan_set_env(p, target, envp, extras, nextras);
}

// Monta o plano pra um candidato. Script pode trocar o alvo pelo
// interpretador (laço com teto, igual ao limite do kernel).
static void build_plan(plan_t *p, const cand_t *cand,
                       char *const argv[], char *const envp[],
                       int search) {
    memset(p, 0, sizeof(*p));
    char *target = xstrdup(cand->abs);
    int source = cand->source;
    // argv corrente (array owned; argv[0] pode ser nome solto).
    int n = argv_count(argv);
    char **cur = malloc(sizeof(char *) * (n + 1));
    if (!target || !cur) { p->err = ENOMEM; free(target); free(cur); return; }
    for (int i = 0; i < n; i++) cur[i] = argv[i];
    cur[n] = NULL;
    char *extras[8];
    int nextras = 0;

    for (int depth = 0; depth <= 4; depth++) {
        int eligible = wrap_eligible(target, source, envp);
        char head[512];
        int hn = read_head(target, head, sizeof(head));
        if (hn < 0) {
            int read_err = errno;
            // Sem leitura: sob raiz é EACCES; fora, kernel decide.
            if (depth == 0 && !eligible &&
                (source == SRC_SLASH || source == SRC_DIRFD)) {
                p->passthrough = 1;
                p->exec_path = target;
                free(cur);
                return;
            }
            if (access(target, X_OK) == 0 && !eligible) {
                // +x sem leitura fora de raiz: exec direto.
                p->exec_path = target;
                p->argv = cur;
                if (!plan_set_env(p, target, envp, extras, nextras))
                    p->err = ENOMEM;
                return;
            }
            p->err = read_err ? read_err : EACCES;
            free(target);
            free(cur);
            return;
        }
        int is_elf = hn >= 4 && memcmp(head, "\x7f" "ELF", 4) == 0;
        int is_script = hn >= 2 && head[0] == '#' && head[1] == '!';
        if (is_elf) {
            // Estrangeiro (glibc/musl) com guest configurado:
            // proot, esteja sob raiz ou nao (kernel/linker64 nao
            // executam; sistema continua direto).
            const char *qemu = NULL;
            const char *sysroot = NULL;
            if (!is_system_path(target) &&
                elf_machine_of(target) == 62 &&
                host_machine() != 62 &&
                qemu_configured(envp, &qemu, &sysroot)) {
                if (!build_qemu_plan(p, target, cur, envp,
                                     extras, nextras,
                                     qemu, sysroot))
                    p->err = ENOMEM;
                return;
            }
            const char *guest_proot = NULL;
            const char *guest_root = NULL;
            if (!is_system_path(target) && elf_foreign(target) &&
                guest_configured(envp, &guest_proot, &guest_root)) {
                if (!build_guest_plan(p, target, cur, envp,
                                      extras, nextras,
                                      guest_proot, guest_root))
                    p->err = ENOMEM;
                return;
            }
            if (eligible) {
                int cn = argv_count(cur);
                char **wrapped = malloc(sizeof(char *) * (cn + 3));
                if (!wrapped) { p->err = ENOMEM; free(target); free(cur); return; }
                wrapped[0] = "/system/bin/linker64";
                wrapped[1] = plan_own(p, target);
                int j = 2;
                for (int i = 1; i < cn; i++) wrapped[j++] = cur[i];
                wrapped[j] = NULL;
                p->exec_path = xstrdup("/system/bin/linker64");
                p->argv = wrapped;
                free(cur);
            } else {
                if (depth == 0 &&
                    (source == SRC_SLASH || source == SRC_DIRFD)) {
                    // Direto fora de raiz: não mexe em nada.
                    p->passthrough = 1;
                    p->exec_path = target;
                    free(cur);
                    return;
                }
                p->exec_path = target;
                p->argv = cur;
            }
            if (!p->exec_path ||
                !plan_set_env(p, target, envp, extras, nextras))
                p->err = ENOMEM;
            return;
        }
        if (!is_script) {
            // ENOEXEC: script sem shebang roda via sh onde o shim
            // resolveu/transformou; barra fora de raiz = kernel.
            if (depth == 0 && !eligible &&
                (source == SRC_SLASH || source == SRC_DIRFD)) {
                p->passthrough = 1;
                p->exec_path = target;
                free(cur);
                return;
            }
            int cn = argv_count(cur);
            char **sh_argv = malloc(sizeof(char *) * (cn + 3));
            if (!sh_argv) { p->err = ENOMEM; free(target); free(cur); return; }
            sh_argv[0] = "/system/bin/sh";
            sh_argv[1] = plan_own(p, target);
            int j = 2;
            for (int i = 1; i < cn; i++) sh_argv[j++] = cur[i];
            sh_argv[j] = NULL;
            p->exec_path = xstrdup("/system/bin/sh");
            p->argv = sh_argv;
            free(cur);
            if (!p->exec_path ||
                !plan_set_env(p, "/system/bin/sh", envp, extras, nextras))
                p->err = ENOMEM;
            return;
        }
        // Script com shebang: "#!interpretador [argumento]".
        char *line = head + 2;
        char *eol = strchr(line, '\n');
        if (eol) *eol = '\0';
        while (*line == ' ' || *line == '\t') line++;
        char *interp_end = line;
        while (*interp_end && *interp_end != ' ' && *interp_end != '\t' &&
               *interp_end != '\r')
            interp_end++;
        char *optarg = NULL;
        if (*interp_end) {
            *interp_end = '\0';
            optarg = interp_end + 1;
            while (*optarg == ' ' || *optarg == '\t') optarg++;
            char *tail = optarg + strlen(optarg);
            while (tail > optarg &&
                   (tail[-1] == ' ' || tail[-1] == '\t' || tail[-1] == '\r'))
                *--tail = '\0';
            if (!optarg[0]) optarg = NULL;
        }
        if (!line[0]) { // "#!" vazio: kernel daria ENOEXEC
            p->err = ENOEXEC;
            free(target);
            free(cur);
            return;
        }
        char *interp = xstrdup(line);
        char *opt = optarg ? xstrdup(optarg) : NULL;
        if (!interp || (optarg && !opt)) {
            p->err = ENOMEM;
            free(interp); free(opt); free(target); free(cur);
            return;
        }
        const char *base = strrchr(interp, '/');
        base = base ? base + 1 : interp;
        char *next_target = NULL;
        int next_source = SRC_PATH;
        char **next_argv = NULL;
        if (strcmp(base, "env") == 0) {
            // env: programa é o 1º token útil do argumento
            // (pula -S/-i/-u NOME e VAR=valor, que entra no env).
            char *prog = NULL;
            char *prog_args[8];
            int nprog_args = 0;
            if (opt) {
                char *save = NULL;
                int skip_next = 0;
                for (char *tok = strtok_r(opt, " \t", &save); tok;
                     tok = strtok_r(NULL, " \t", &save)) {
                    if (skip_next) { skip_next = 0; continue; }
                    if (!prog && tok[0] == '-' && tok[1]) {
                        if (strcmp(tok, "-u") == 0 ||
                            strcmp(tok, "--unset") == 0)
                            skip_next = 1;
                        continue; // -S, -i, -- etc.
                    }
                    if (!prog && strchr(tok, '=') &&
                        strchr(tok, '=') != tok) {
                        if (nextras < 8) {
                            char *kv = xstrdup(tok);
                            if (kv) extras[nextras++] = plan_own(p, kv);
                        }
                        continue;
                    }
                    if (!prog) prog = tok;
                    else if (nprog_args < 8) prog_args[nprog_args++] = tok;
                }
            }
            if (!prog) {
                p->err = ENOENT;
                free(interp); free(opt); free(target); free(cur);
                return;
            }
            char *prog_owned = xstrdup(prog);
            char *args_owned[8];
            for (int i = 0; i < nprog_args; i++)
                args_owned[i] = xstrdup(prog_args[i]);
            if (strchr(prog, '/')) {
                next_target = normalize_abs(prog, NULL);
                next_source = SRC_SLASH;
            } else {
                next_target = resolve_program(prog, envp, &next_source);
            }
            if (!next_target || !prog_owned) {
                p->err = next_target ? ENOMEM : ENOENT;
                free(next_target); free(prog_owned);
                for (int i = 0; i < nprog_args; i++) free(args_owned[i]);
                free(interp); free(opt); free(target); free(cur);
                return;
            }
            int cn = argv_count(cur);
            next_argv = malloc(sizeof(char *) * (cn + nprog_args + 3));
            if (!next_argv) {
                p->err = ENOMEM;
                free(next_target); free(prog_owned);
                for (int i = 0; i < nprog_args; i++) free(args_owned[i]);
                free(interp); free(opt); free(target); free(cur);
                return;
            }
            int j = 0;
            next_argv[j++] = plan_own(p, prog_owned);
            for (int i = 0; i < nprog_args; i++)
                next_argv[j++] = plan_own(p, args_owned[i]);
            next_argv[j++] = plan_own(p, target);
            for (int i = 1; i < cn; i++) next_argv[j++] = cur[i];
            next_argv[j] = NULL;
            free(interp);
            free(opt);
            free(cur);
            target = next_target;
            source = next_source;
            cur = next_argv;
            continue;
        }
        // Interpretador comum.
        int interp_exists = 0;
        if (strchr(interp, '/')) {
            next_target = normalize_abs(interp, NULL);
            next_source = SRC_SLASH;
            struct stat st;
            interp_exists = next_target && stat(next_target, &st) == 0 &&
                            !S_ISDIR(st.st_mode);
            if (!interp_exists && next_target) {
                // /bin/sh e afins não existem no Android: resolve
                // pelo nome no PATH/ao-lado.
                int src2 = SRC_PATH;
                char *by_name = resolve_program(base, envp, &src2);
                if (by_name) {
                    free(next_target);
                    next_target = by_name;
                    next_source = src2;
                    interp_exists = 1;
                }
            }
        } else {
            next_target = resolve_program(interp, envp, &next_source);
            interp_exists = next_target != NULL;
        }
        if (!next_target || !interp_exists) {
            // Sem interpretador: se o script é de fora e direto,
            // o kernel produz o ENOENT; sob raiz, erro nosso.
            free(next_target);
            free(interp);
            free(opt);
            if (depth == 0 && !eligible &&
                (source == SRC_SLASH || source == SRC_DIRFD)) {
                p->passthrough = 1;
                p->exec_path = target;
            } else {
                p->err = ENOENT;
                free(target);
            }
            free(cur);
            return;
        }
        int interp_eligible = wrap_eligible(next_target, next_source, envp);
        if (!eligible && !interp_eligible &&
            (source == SRC_SLASH || source == SRC_DIRFD) &&
            next_source == SRC_SLASH) {
            // Script de sistema com interpretador de sistema:
            // kernel resolve o shebang, não mexe.
            free(next_target);
            free(interp);
            free(opt);
            p->passthrough = 1;
            p->exec_path = target;
            free(cur);
            return;
        }
        int cn = argv_count(cur);
        next_argv = malloc(sizeof(char *) * (cn + 4));
        if (!next_argv) {
            p->err = ENOMEM;
            free(next_target); free(interp); free(opt);
            free(target); free(cur);
            return;
        }
        int j = 0;
        next_argv[j++] = plan_own(p, interp);
        if (opt) next_argv[j++] = plan_own(p, opt);
        next_argv[j++] = plan_own(p, target);
        for (int i = 1; i < cn; i++) next_argv[j++] = cur[i];
        next_argv[j] = NULL;
        free(cur);
        target = next_target;
        source = next_source;
        cur = next_argv;
        (void)search;
    }
    p->err = ELOOP; // script chamando script sem fim
    free(target);
    free(cur);
}

// ---------- exec / spawn ----------

typedef int (*execve_fn)(const char *, char *const *, char *const *);
typedef int (*posix_spawn_fn)(pid_t *, const char *,
    const posix_spawn_file_actions_t *,
    const posix_spawnattr_t *, char *const *, char *const *);

static void log_plan(const char *what, const char *path,
                     const plan_t *p) {
    char detail[1200];
    snprintf(detail, sizeof(detail), "-> %s%s%s",
             p->exec_path ? p->exec_path : "?",
             p->argv && p->argv[1] ? " " : "",
             p->argv && p->argv[1] ? p->argv[1] : "");
    shim_log(what, path, detail, 0);
}

// Coleta candidatos conforme a forma do caminho. dir_base != NULL
// só no execveat com dirfd específico (path relativo a ele).
static void collect(cands_t *c, const char *path, char *const envp[],
                    int search, const char *dir_base) {
    memset(c, 0, sizeof(*c));
    if (dir_base) {
        collect_slash(c, path, dir_base, SRC_DIRFD, envp);
    } else if (strchr(path, '/')) {
        collect_slash(c, path, NULL, SRC_SLASH, envp);
    } else {
        collect_bare(c, path, envp, search);
    }
}

static int do_exec(const char *path, char *const argv[],
                   char *const envp[], const char *what, int search,
                   const char *dir_base, int dirfd, int flags) {
    execve_fn real_fn = (execve_fn)dlsym(RTLD_NEXT, "execve");
    if (!path) return real_fn(path, argv, envp); // EFAULT do kernel
    if (!path[0] && !(flags & AT_EMPTY_PATH)) {
        errno = ENOENT;
        shim_log(what, path, "vazio", ENOENT);
        return -1;
    }
    cands_t c;
    collect(&c, path, envp, search, dir_base);
    if (c.passthrough) {
        shim_log(what, path, "direto (fora das raízes)", 0);
        int r;
        if (dir_base || (flags & AT_EMPTY_PATH)) {
            typedef int (*execveat_fn)(int, const char *,
                char *const *, char *const *, int);
            execveat_fn real_at =
                (execveat_fn)dlsym(RTLD_NEXT, "execveat");
            if (real_at) {
                r = real_at(dirfd, path, argv, envp, flags);
            } else if (dir_base) {
                char *abs = normalize_abs(path, dir_base);
                r = abs ? real_fn(abs, argv, envp) : -1;
                if (!abs) errno = ENOMEM;
                int saved = errno;
                free(abs);
                errno = saved;
            } else {
                errno = ENOSYS;
                r = -1;
            }
        } else {
            r = real_fn(path, argv, envp);
        }
        shim_log(what, path, "direto recusou", errno);
        cands_free(&c);
        return r;
    }
    if (c.n == 0) {
        int err = c.err ? c.err : ENOENT;
        shim_log(what, path, "não resolvido", err);
        cands_free(&c);
        errno = err;
        return -1;
    }
    int final_err = c.saw_eacces ? EACCES : ENOENT;
    for (int i = 0; i < c.n; i++) {
        plan_t p;
        build_plan(&p, &c.items[i], argv, envp, search);
        if (p.passthrough) {
            // Candidato único fora de raiz (script de sistema).
            shim_log(what, path, "direto (fora das raízes)", 0);
            int r = real_fn(p.exec_path ? p.exec_path : path,
                            argv, envp);
            shim_log(what, path, "direto recusou", errno);
            plan_free(&p);
            cands_free(&c);
            return r;
        }
        if (p.err) {
            if (p.err == EACCES) final_err = EACCES;
            else if (final_err != EACCES) final_err = p.err;
            plan_free(&p);
            continue;
        }
        log_plan(what, path, &p);
        int r = real_fn(p.exec_path, p.argv, p.env ? p.env : envp);
        int err = errno;
        shim_log(what, path, "recusou", err);
        plan_free(&p);
        // Semântica execvp: falha de acesso/existência continua a
        // busca; outro erro também tenta o próximo candidato.
        if (err == EACCES) final_err = EACCES;
        else if (final_err != EACCES) final_err = err;
        (void)r;
    }
    cands_free(&c);
    errno = final_err;
    return -1;
}

static int do_spawn(pid_t *pid, const char *path,
    const posix_spawn_file_actions_t *actions,
    const posix_spawnattr_t *attr,
    char *const argv[], char *const envp[], const char *what,
    int search) {
    posix_spawn_fn real_fn =
        (posix_spawn_fn)dlsym(RTLD_NEXT, "posix_spawn");
    if (!path) return real_fn(pid, path, actions, attr, argv, envp);
    if (!path[0]) {
        shim_log(what, path, "vazio", ENOENT);
        return ENOENT;
    }
    cands_t c;
    collect(&c, path, envp, search, NULL);
    if (c.passthrough) {
        shim_log(what, path, "direto (fora das raízes)", 0);
        int r = real_fn(pid, path, actions, attr, argv, envp);
        if (r != 0) shim_log(what, path, "direto recusou", r);
        cands_free(&c);
        return r;
    }
    if (c.n == 0) {
        int err = c.err ? c.err : ENOENT;
        shim_log(what, path, "não resolvido", err);
        cands_free(&c);
        return err;
    }
    int final_err = c.saw_eacces ? EACCES : ENOENT;
    for (int i = 0; i < c.n; i++) {
        plan_t p;
        build_plan(&p, &c.items[i], argv, envp, search);
        if (p.passthrough) {
            shim_log(what, path, "direto (fora das raízes)", 0);
            int r = real_fn(pid, p.exec_path ? p.exec_path : path,
                            actions, attr, argv, envp);
            if (r != 0) shim_log(what, path, "direto recusou", r);
            plan_free(&p);
            cands_free(&c);
            return r;
        }
        if (p.err) {
            if (p.err == EACCES) final_err = EACCES;
            else if (final_err != EACCES) final_err = p.err;
            plan_free(&p);
            continue;
        }
        log_plan(what, path, &p);
        int r = real_fn(pid, p.exec_path, actions, attr, p.argv,
                        p.env ? p.env : envp);
        if (r == 0) {
            plan_free(&p);
            cands_free(&c);
            return 0;
        }
        shim_log(what, path, "recusou", r);
        plan_free(&p);
        if (r == EACCES) final_err = EACCES;
        else if (final_err != EACCES) final_err = r;
    }
    cands_free(&c);
    return final_err;
}

int execve(const char *path, char *const argv[], char *const envp[]) {
    return do_exec(path, argv, envp, "execve", 0, NULL, AT_FDCWD, 0);
}
int execv(const char *path, char *const argv[]) {
    return do_exec(path, argv, environ, "execv", 0, NULL, AT_FDCWD, 0);
}
int execvp(const char *path, char *const argv[]) {
    return do_exec(path, argv, environ, "execvp", 1, NULL, AT_FDCWD, 0);
}
int execvpe(const char *path, char *const argv[], char *const envp[]) {
    return do_exec(path, argv, envp, "execvpe", 1, NULL, AT_FDCWD, 0);
}
int execveat(int dirfd, const char *path, char *const argv[],
             char *const envp[], int flags) {
    if (path && path[0] && (flags & AT_SYMLINK_NOFOLLOW) &&
        !(flags & AT_EMPTY_PATH)) {
        struct stat st;
        if (fstatat(dirfd, path, &st, AT_SYMLINK_NOFOLLOW) == 0 &&
            S_ISLNK(st.st_mode)) {
            errno = ELOOP;
            return -1;
        }
    }
    if (!path || (flags & AT_EMPTY_PATH) || path[0] == '/' ||
        dirfd == AT_FDCWD) {
        if (flags & AT_EMPTY_PATH) {
            // fd já aberto: só o kernel resolve; passthrough.
            typedef int (*execveat_fn)(int, const char *,
                char *const *, char *const *, int);
            execveat_fn real_at =
                (execveat_fn)dlsym(RTLD_NEXT, "execveat");
            if (!real_at) { errno = ENOSYS; return -1; }
            return real_at(dirfd, path, argv, envp, flags);
        }
        return do_exec(path, argv, envp, "execveat", 0, NULL,
                       dirfd, flags);
    }
    // Relativo ao dirfd: resolve a pasta do fd e trata como barra.
    char fdpath[64];
    snprintf(fdpath, sizeof(fdpath), "/proc/self/fd/%d", dirfd);
    typedef ssize_t (*readlink_fn2)(const char *, char *, size_t);
    readlink_fn2 real_rl = (readlink_fn2)dlsym(RTLD_NEXT, "readlink");
    char dirbuf[4096];
    ssize_t dn = real_rl ? real_rl(fdpath, dirbuf, sizeof(dirbuf) - 1) : -1;
    if (dn < 0) {
        typedef int (*execveat_fn)(int, const char *,
            char *const *, char *const *, int);
        execveat_fn real_at = (execveat_fn)dlsym(RTLD_NEXT, "execveat");
        if (!real_at) { errno = EBADF; return -1; }
        return real_at(dirfd, path, argv, envp, flags);
    }
    dirbuf[dn] = '\0';
    return do_exec(path, argv, envp, "execveat", 0, dirbuf,
                   dirfd, flags);
}

static char **collect_argv(const char *first, va_list ap,
                           char ***env_out) {
    int cap = 16, n = 0;
    char **argv = malloc(sizeof(char *) * cap);
    if (!argv) return NULL;
    const char *arg = first;
    while (arg) {
        if (n + 1 >= cap) {
            cap *= 2;
            char **grown = realloc(argv, sizeof(char *) * cap);
            if (!grown) { free(argv); return NULL; }
            argv = grown;
        }
        argv[n++] = (char *)arg;
        arg = va_arg(ap, const char *);
    }
    argv[n] = NULL;
    if (env_out) *env_out = va_arg(ap, char **);
    return argv;
}
int execl(const char *path, const char *arg, ...) {
    va_list ap; va_start(ap, arg);
    char **argv = collect_argv(arg, ap, NULL);
    va_end(ap);
    if (!argv) { errno = ENOMEM; return -1; }
    int r = do_exec(path, argv, environ, "execl", 0, NULL, AT_FDCWD, 0);
    int saved = errno;
    free(argv);
    errno = saved;
    return r;
}
int execlp(const char *path, const char *arg, ...) {
    va_list ap; va_start(ap, arg);
    char **argv = collect_argv(arg, ap, NULL);
    va_end(ap);
    if (!argv) { errno = ENOMEM; return -1; }
    int r = do_exec(path, argv, environ, "execlp", 1, NULL, AT_FDCWD, 0);
    int saved = errno;
    free(argv);
    errno = saved;
    return r;
}
int execle(const char *path, const char *arg, ...) {
    va_list ap; va_start(ap, arg);
    char **envp = NULL;
    char **argv = collect_argv(arg, ap, &envp);
    va_end(ap);
    if (!argv) { errno = ENOMEM; return -1; }
    int r = do_exec(path, argv, envp, "execle", 0, NULL, AT_FDCWD, 0);
    int saved = errno;
    free(argv);
    errno = saved;
    return r;
}

int posix_spawn(pid_t *pid, const char *path,
    const posix_spawn_file_actions_t *actions,
    const posix_spawnattr_t *attr,
    char *const argv[], char *const envp[]) {
    return do_spawn(pid, path, actions, attr, argv, envp,
                    "posix_spawn", 0);
}
int posix_spawnp(pid_t *pid, const char *path,
    const posix_spawn_file_actions_t *actions,
    const posix_spawnattr_t *attr,
    char *const argv[], char *const envp[]) {
    return do_spawn(pid, path, actions, attr, argv, envp,
                    "posix_spawnp", 1);
}

static const char *self_exe(void) {
    const char *exe = getenv("OPUS_EXE_PATH");
    return (exe && exe[0]) ? exe : NULL;
}
typedef ssize_t (*readlink_fn)(const char *, char *, size_t);
ssize_t readlink(const char *path, char *buf, size_t size) {
    const char *exe = self_exe();
    if (exe && path && strcmp(path, "/proc/self/exe") == 0) {
        size_t len = strlen(exe);
        if (len > size) len = size;
        memcpy(buf, exe, len);
        return (ssize_t)len;
    }
    readlink_fn real_fn = (readlink_fn)dlsym(RTLD_NEXT, "readlink");
    return real_fn(path, buf, size);
}
typedef ssize_t (*readlinkat_fn)(int, const char *, char *, size_t);
ssize_t readlinkat(int dirfd, const char *path, char *buf, size_t size) {
    const char *exe = self_exe();
    if (exe && path && strcmp(path, "/proc/self/exe") == 0) {
        size_t len = strlen(exe);
        if (len > size) len = size;
        memcpy(buf, exe, len);
        return (ssize_t)len;
    }
    readlinkat_fn real_fn =
        (readlinkat_fn)dlsym(RTLD_NEXT, "readlinkat");
    return real_fn(dirfd, path, buf, size);
}

// resolv.conf: JDK/Gradle lê /etc/resolv.conf (inexistente no
// Android); OPUS_RESOLV aponta pro arquivo gerado pela IDE.
static const char *resolv_redirect(const char *path) {
    if (!path) return NULL;
    if (strcmp(path, "/etc/resolv.conf") == 0) {
        const char *r = getenv("OPUS_RESOLV");
        if (r && r[0]) return r;
    }
    return NULL;
}
typedef int (*open_fn)(const char *, int, ...);
int open(const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap; va_start(ap, flags);
        mode = va_arg(ap, mode_t); va_end(ap);
    }
    open_fn real_fn = (open_fn)dlsym(RTLD_NEXT, "open");
    const char *redir = resolv_redirect(path);
    if (redir) path = redir;
    return real_fn(path, flags, mode);
}
typedef int (*openat_fn)(int, const char *, int, ...);
int openat(int dirfd, const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap; va_start(ap, flags);
        mode = va_arg(ap, mode_t); va_end(ap);
    }
    openat_fn real_fn = (openat_fn)dlsym(RTLD_NEXT, "openat");
    const char *redir = resolv_redirect(path);
    if (redir) { dirfd = AT_FDCWD; path = redir; }
    return real_fn(dirfd, path, flags, mode);
}
typedef ssize_t (*readlink_chk_fn)(const char *, char *, size_t, size_t);
ssize_t __readlink_chk(const char *path, char *buf, size_t size,
                       size_t bufsize) {
    const char *exe = self_exe();
    if (exe && path && strcmp(path, "/proc/self/exe") == 0) {
        size_t len = strlen(exe);
        if (len > size) len = size;
        memcpy(buf, exe, len);
        return (ssize_t)len;
    }
    readlink_chk_fn real_fn =
        (readlink_chk_fn)dlsym(RTLD_NEXT, "__readlink_chk");
    return real_fn(path, buf, size, bufsize);
}
typedef ssize_t (*readlinkat_chk_fn)(int, const char *, char *,
                                     size_t, size_t);
ssize_t __readlinkat_chk(int dirfd, const char *path, char *buf,
                         size_t size, size_t bufsize) {
    const char *exe = self_exe();
    if (exe && path && strcmp(path, "/proc/self/exe") == 0) {
        size_t len = strlen(exe);
        if (len > size) len = size;
        memcpy(buf, exe, len);
        return (ssize_t)len;
    }
    readlinkat_chk_fn real_fn =
        (readlinkat_chk_fn)dlsym(RTLD_NEXT, "__readlinkat_chk");
    return real_fn(dirfd, path, buf, size, bufsize);
}
typedef char *(*realpath_fn)(const char *, char *);
char *realpath(const char *path, char *resolved) {
    const char *exe = self_exe();
    if (exe && path && strcmp(path, "/proc/self/exe") == 0) {
        if (resolved) { strcpy(resolved, exe); return resolved; }
        return strdup(exe);
    }
    realpath_fn real_fn = (realpath_fn)dlsym(RTLD_NEXT, "realpath");
    return real_fn(path, resolved);
}
