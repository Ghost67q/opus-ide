// opus-x86-exec: shim dentro do processo x86-64 emulado
// (qemu-user). Sem binfmt_misc (sem root), o execve de um
// filho x86-64 feito pelo guest (make -> clang -> ld.lld,
// shell -> coreutils) morre com ENOEXEC: o qemu nao
// re-executa a si mesmo e o kernel nao conhece EM_X86_64.
// Este preload intercepta a familia exec/posix_spawn no
// guest e re-roteia: ELF x86-64 vira linker64 + qemu-user
// (o qemu e binario ARM sob W^X, quem carrega e o linker
// do sistema), script resolve o interpretador (env pelo
// PATH do guest), ELF ARM de sistema executa direto e ELF
// ARM sob raiz de execucao vai via linker64. Vale pra
// qualquer ferramenta host x86-64, sem excecao por nome.
//
// Ambiente (gravado pelo shim do host no plano qemu):
// OPUS_QEMU_X86_64 caminho do qemu (ligado no mesmo caminho
// dentro do proot), OPUS_X86_SYSROOT sysroot amd64,
// OPUS_X86_IN_PROOT=1 quando o qemu roda dentro do proot
// com o sysroot como raiz (prefixo -L vira / e o preload
// do guest mora em /usr/lib/x86_64-linux-gnu),
// OPUS_HOST_LD_PRELOAD/OPUS_HOST_LD_LIBRARY_PATH valores do
// host pra restaurar ao executar processo ARM (o preload
// x86 nao carrega no linker bionic).
//
// Limite: binario x86-64 estatico nao carrega preload;
// filho x86 dele continua ENOEXEC. Execve por syscall crua
// (sem passar pela libc) tambem nao e interceptado.

#include <stdarg.h>
#include <stddef.h>

typedef int pid_t;
extern char **environ;
extern int *__errno_location(void);
#define errno (*__errno_location())
#define ENOENT 2
#define EACCES 13
#define ENOMEM 12
#define ENOEXEC 8
#define ELOOP 40
#define F_OK 0
#define X_OK 1
#define O_RDONLY 0
#define O_CLOEXEC 02000000
#define RTLD_NEXT ((void *)-1L)

void *malloc(size_t n);
void free(void *p);
size_t strlen(const char *s);
char *strcpy(char *d, const char *s);
char *strchr(const char *s, int c);
char *strrchr(const char *s, int c);
int strcmp(const char *a, const char *b);
int strncmp(const char *a, const char *b, size_t n);
void *memcpy(void *d, const void *s, size_t n);
char *getenv(const char *name);
void *dlsym(void *handle, const char *name);
int access(const char *path, int mode);
int open(const char *path, int flags, ...);
long read(int fd, void *buf, size_t n);
int close(int fd);

// ---------- plano ----------

typedef struct {
    char *exec_path;
    char **argv;
    char **envp;
    int err;
    void *owned[96];
    int nowned;
} plan_t;

static void *plan_alloc(plan_t *p, size_t n) {
    void *mem = malloc(n);
    if (mem && p->nowned < 96) p->owned[p->nowned++] = mem;
    return mem;
}

static char *plan_dup(plan_t *p, const char *s) {
    if (!s) return NULL;
    size_t n = strlen(s) + 1;
    char *out = plan_alloc(p, n);
    if (out) memcpy(out, s, n);
    return out;
}

static char *plan_join2(plan_t *p, const char *a,
                        const char *b) {
    size_t na = strlen(a), nb = strlen(b);
    char *out = plan_alloc(p, na + nb + 1);
    if (!out) return NULL;
    memcpy(out, a, na);
    memcpy(out + na, b, nb + 1);
    return out;
}

static char *plan_join3(plan_t *p, const char *a,
                        const char *b, const char *c) {
    char *ab = plan_join2(p, a, b);
    return ab ? plan_join2(p, ab, c) : NULL;
}

static void plan_free(plan_t *p) {
    for (int i = 0; i < p->nowned; i++) free(p->owned[i]);
    p->nowned = 0;
}

static int argv_count(char *const argv[]) {
    int n = 0;
    while (argv && argv[n]) n++;
    return n;
}

static const char *env_get(char *const envp[],
                           const char *name) {
    size_t nl = strlen(name);
    char *const *src = envp ? envp : environ;
    for (int i = 0; src && src[i]; i++) {
        if (strncmp(src[i], name, nl) == 0 &&
            src[i][nl] == '=')
            return src[i] + nl + 1;
    }
    if (envp) {
        const char *v = getenv(name);
        if (v && v[0]) return v;
    }
    return NULL;
}

// Ambiente pra processo ARM (linker64/qemu/sistema): o
// preload e o caminho de libs do guest sao x86 e nao
// carregam no bionic; restaura os valores do host.
static char **host_env(plan_t *p, char *const envp[]) {
    char *const *src = envp ? envp : environ;
    int n = argv_count(src);
    char **out = plan_alloc(p, sizeof(char *) * (n + 3));
    if (!out) return NULL;
    const char *host_preload =
        env_get(envp, "OPUS_HOST_LD_PRELOAD");
    const char *host_libs =
        env_get(envp, "OPUS_HOST_LD_LIBRARY_PATH");
    int j = 0;
    for (int i = 0; i < n; i++) {
        if (strncmp(src[i], "LD_PRELOAD=", 11) == 0 ||
            strncmp(src[i], "LD_LIBRARY_PATH=", 16) == 0)
            continue;
        out[j++] = src[i];
    }
    if (host_preload && host_preload[0]) {
        out[j] = plan_join2(p, "LD_PRELOAD=", host_preload);
        if (!out[j]) return NULL;
        j++;
    }
    if (host_libs && host_libs[0]) {
        out[j] = plan_join2(p, "LD_LIBRARY_PATH=", host_libs);
        if (!out[j]) return NULL;
        j++;
    }
    out[j] = NULL;
    return out;
}

static int under_roots(const char *abs, char *const envp[]) {
    const char *roots = env_get(envp, "OPUS_EXEC_ROOTS");
    if (!roots) return 0;
    size_t al = strlen(abs);
    const char *p = roots;
    while (*p) {
        const char *colon = strchr(p, ':');
        size_t rl = colon ? (size_t)(colon - p) : strlen(p);
        while (rl > 1 && p[rl - 1] == '/') rl--;
        if (rl > 0 && al >= rl &&
            strncmp(abs, p, rl) == 0 &&
            (abs[rl] == '\0' || abs[rl] == '/' || rl == 1))
            return 1;
        if (!colon) break;
        p = colon + 1;
    }
    return 0;
}

// Resolve nome solto pelo PATH do guest; caminho com barra
// vale como esta. NULL = nao encontrado.
static char *resolve_name(plan_t *p, const char *name,
                          char *const envp[]) {
    if (!name || !name[0]) return NULL;
    if (strchr(name, '/')) return plan_dup(p, name);
    const char *path = env_get(envp, "PATH");
    if (!path) path = "/usr/local/bin:/usr/bin:/bin";
    for (int pass = 0; pass < 2; pass++) {
        const char *cur = path;
        for (;;) {
            const char *colon = strchr(cur, ':');
            size_t dl = colon ? (size_t)(colon - cur)
                              : strlen(cur);
            char *dir = plan_alloc(p, dl + 1);
            if (!dir) return NULL;
            memcpy(dir, cur, dl);
            dir[dl] = '\0';
            char *cand = plan_join3(p, dir[0] ? dir : ".",
                                    "/", name);
            if (cand &&
                access(cand, pass == 0 ? X_OK : F_OK) == 0)
                return cand;
            if (!colon) break;
            cur = colon + 1;
        }
    }
    return NULL;
}

static int read_head(const char *path, char *buf, int cap) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    long n = read(fd, buf, (size_t)cap - 1);
    int saved = errno;
    close(fd);
    if (n < 0) { errno = saved; return -1; }
    buf[n] = '\0';
    return (int)n;
}

static int elf_machine(const char *head, int hn) {
    if (hn < 20 || head[0] != 0x7f || head[1] != 'E' ||
        head[2] != 'L' || head[3] != 'F')
        return -1;
    return (unsigned char)head[18] |
           ((unsigned char)head[19] << 8);
}

static int build_plan(plan_t *p, const char *target,
                      char *const argv[],
                      char *const envp[], int depth);

// Plano qemu: linker64 + qemu -L prefixo, ambiente do
// guest via -E (libs vizinhas do alvo + sysroot, preload
// deste shim, PATH Linux na frente dentro do proot).
static int qemu_plan(plan_t *p, const char *target,
                     char *const argv[],
                     char *const envp[]) {
    const char *qemu = env_get(envp, "OPUS_QEMU_X86_64");
    const char *sysroot = env_get(envp, "OPUS_X86_SYSROOT");
    if (!qemu || !sysroot) { p->err = ENOEXEC; return 0; }
    int in_proot = env_get(envp, "OPUS_X86_IN_PROOT") != NULL;
    const char *prefix = in_proot ? "/" : sysroot;
    // Libs x86 vizinhas do alvo (build-tools/lib64, NDK
    // lib64) e as do sysroot.
    char *libs = plan_dup(p, "");
    char *dir = plan_dup(p, target);
    char *slash = dir ? strrchr(dir, '/') : NULL;
    if (slash && slash != dir) *slash = '\0';
    const char *cands[3];
    cands[0] = dir ? plan_join2(p, dir, "/lib64") : NULL;
    char *parent = dir ? plan_dup(p, dir) : NULL;
    char *pslash = parent ? strrchr(parent, '/') : NULL;
    if (pslash && pslash != parent) *pslash = '\0';
    cands[1] = parent ? plan_join2(p, parent, "/lib64")
                      : NULL;
    cands[2] = dir;
    for (int i = 0; i < 3; i++) {
        if (!cands[i] || access(cands[i], F_OK) != 0)
            continue;
        libs = plan_join3(p, libs, libs[0] ? ":" : "",
                          cands[i]);
        if (!libs) { p->err = ENOMEM; return 0; }
    }
    const char *guest_libs = in_proot
        ? "/usr/lib/x86_64-linux-gnu:"
          "/lib/x86_64-linux-gnu"
        : NULL;
    if (guest_libs) {
        libs = plan_join3(p, libs, libs[0] ? ":" : "",
                          guest_libs);
    } else {
        libs = plan_join3(p, libs, libs[0] ? ":" : "",
                          plan_join2(p, sysroot,
                              "/usr/lib/x86_64-linux-gnu"));
        libs = plan_join3(p, libs, ":",
                          plan_join2(p, sysroot,
                              "/lib/x86_64-linux-gnu"));
    }
    if (!libs) { p->err = ENOMEM; return 0; }
    char *preload = in_proot
        ? plan_dup(p, "/usr/lib/x86_64-linux-gnu/"
                      "opus-x86-exec.so")
        : plan_join2(p, sysroot, "/usr/lib/x86_64-linux-gnu/"
                                 "opus-x86-exec.so");
    const char *old_path = env_get(envp, "PATH");
    char *guest_path;
    if (in_proot) {
        guest_path = plan_join2(p,
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
            "/usr/bin:/sbin:/bin:",
            old_path ? old_path : "/usr/bin:/bin");
    } else {
        guest_path = plan_dup(p,
            old_path ? old_path : "/usr/bin:/bin");
    }
    if (!preload || !guest_path) {
        p->err = ENOMEM;
        return 0;
    }
    int cn = argv_count(argv);
    char **wrapped =
        plan_alloc(p, sizeof(char *) * (cn + 14));
    if (!wrapped) { p->err = ENOMEM; return 0; }
    int j = 0;
    wrapped[j++] = "/system/bin/linker64";
    wrapped[j++] = plan_dup(p, qemu);
    wrapped[j++] = "-L";
    wrapped[j++] = plan_dup(p, prefix);
    wrapped[j++] = "-E";
    wrapped[j++] = plan_join2(p, "LD_LIBRARY_PATH=", libs);
    wrapped[j++] = "-E";
    wrapped[j++] = plan_join2(p, "LD_PRELOAD=", preload);
    wrapped[j++] = "-E";
    wrapped[j++] = plan_join2(p, "PATH=", guest_path);
    wrapped[j++] = plan_dup(p, target);
    for (int i = 1; i < cn; i++) wrapped[j++] = argv[i];
    wrapped[j] = NULL;
    p->exec_path = "/system/bin/linker64";
    p->argv = wrapped;
    p->envp = host_env(p, envp);
    if (!p->envp) { p->err = ENOMEM; return 0; }
    return 1;
}

// Script: interpretador do #! (env resolve o programa pelo
// PATH do guest; interpretador ausente no caminho escrito
// resolve pelo nome). Recursao com teto, igual ao kernel.
static int script_plan(plan_t *p, const char *target,
                       char *const argv[],
                       char *const envp[], int depth,
                       char *head) {
    char *line = head + 2;
    char *eol = strchr(line, '\n');
    if (eol) *eol = '\0';
    while (*line == ' ' || *line == '\t') line++;
    char *end = line;
    while (*end && *end != ' ' && *end != '\t' &&
           *end != '\r')
        end++;
    char *opt = NULL;
    if (*end) {
        *end = '\0';
        opt = end + 1;
        while (*opt == ' ' || *opt == '\t') opt++;
        char *tail = opt + strlen(opt);
        while (tail > opt && (tail[-1] == ' ' ||
               tail[-1] == '\t' || tail[-1] == '\r'))
            *--tail = '\0';
        if (!opt[0]) opt = NULL;
    }
    if (!line[0]) { p->err = ENOEXEC; return 0; }
    char *interp = plan_dup(p, line);
    char *opt_owned = opt ? plan_dup(p, opt) : NULL;
    if (!interp) { p->err = ENOMEM; return 0; }
    const char *base = strrchr(interp, '/');
    base = base ? base + 1 : interp;
    int cn = argv_count(argv);
    if (strcmp(base, "env") == 0 && opt_owned) {
        // env [-S] [VAR=valor] programa [args]: o programa
        // e o primeiro token util; VAR=valor entra no env
        // do filho (sem isso o script perde a variavel).
        char *prog = NULL;
        char *prog_args[8];
        int nprog_args = 0;
        char *extras[8];
        int nextras = 0;
        char *cur = opt_owned;
        int skip_next = 0;
        while (*cur) {
            while (*cur == ' ' || *cur == '\t') cur++;
            if (!*cur) break;
            char *tok = cur;
            while (*cur && *cur != ' ' && *cur != '\t')
                cur++;
            if (*cur) *cur++ = '\0';
            if (skip_next) { skip_next = 0; continue; }
            if (!prog && tok[0] == '-' && tok[1]) {
                if (strcmp(tok, "-u") == 0 ||
                    strcmp(tok, "--unset") == 0)
                    skip_next = 1;
                continue;
            }
            if (!prog && strchr(tok, '=') &&
                strchr(tok, '=') != tok) {
                if (nextras < 8) extras[nextras++] = tok;
                continue;
            }
            if (!prog) prog = tok;
            else if (nprog_args < 8)
                prog_args[nprog_args++] = tok;
        }
        if (!prog) { p->err = ENOENT; return 0; }
        char *resolved = resolve_name(p, prog, envp);
        if (!resolved) { p->err = ENOENT; return 0; }
        char **next = plan_alloc(p,
            sizeof(char *) * (cn + nprog_args + 3));
        if (!next) { p->err = ENOMEM; return 0; }
        int j = 0;
        next[j++] = prog;
        for (int i = 0; i < nprog_args; i++)
            next[j++] = prog_args[i];
        next[j++] = plan_dup(p, target);
        for (int i = 1; i < cn; i++) next[j++] = argv[i];
        next[j] = NULL;
        if (!build_plan(p, resolved, next, envp, depth + 1))
            return 0;
        if (nextras > 0 && p->envp) {
            // VAR=valor do env por cima do ambiente do plano.
            int en = argv_count(p->envp);
            char **merged = plan_alloc(p,
                sizeof(char *) * (en + nextras + 1));
            if (!merged) { p->err = ENOMEM; return 0; }
            int m = 0;
            for (int i = 0; i < en; i++) {
                int overridden = 0;
                for (int k = 0; k < nextras; k++) {
                    const char *eq = strchr(extras[k], '=');
                    if (eq && strncmp(p->envp[i], extras[k],
                            (size_t)(eq - extras[k]) + 1) == 0)
                        overridden = 1;
                }
                if (!overridden) merged[m++] = p->envp[i];
            }
            for (int k = 0; k < nextras; k++)
                merged[m++] = extras[k];
            merged[m] = NULL;
            p->envp = merged;
        }
        return 1;
    }
    char *resolved = NULL;
    if (strchr(interp, '/')) {
        if (access(interp, F_OK) == 0) {
            resolved = interp;
        } else {
            resolved = resolve_name(p, base, envp);
        }
    } else {
        resolved = resolve_name(p, interp, envp);
    }
    if (!resolved) { p->err = ENOENT; return 0; }
    char **next = plan_alloc(p, sizeof(char *) * (cn + 4));
    if (!next) { p->err = ENOMEM; return 0; }
    int j = 0;
    next[j++] = interp;
    if (opt_owned) next[j++] = opt_owned;
    next[j++] = plan_dup(p, target);
    for (int i = 1; i < cn; i++) next[j++] = argv[i];
    next[j] = NULL;
    return build_plan(p, resolved, next, envp, depth + 1);
}

static int build_plan(plan_t *p, const char *target,
                      char *const argv[],
                      char *const envp[], int depth) {
    if (depth > 4) { p->err = ELOOP; return 0; }
    char head[512];
    int hn = read_head(target, head, sizeof(head));
    if (hn < 0) { p->err = errno; return 0; }
    if (hn >= 2 && head[0] == '#' && head[1] == '!')
        return script_plan(p, target, argv, envp, depth,
                           head);
    int machine = elf_machine(head, hn);
    if (machine == 62)
        return qemu_plan(p, target, argv, envp);
    if (machine < 0) { p->err = ENOEXEC; return 0; }
    // ELF de outra arquitetura (ARM): direto, ou via
    // linker64 se mora sob raiz de execucao (W^X).
    int cn = argv_count(argv);
    if (machine == 183 && under_roots(target, envp)) {
        char **wrapped =
            plan_alloc(p, sizeof(char *) * (cn + 3));
        if (!wrapped) { p->err = ENOMEM; return 0; }
        wrapped[0] = "/system/bin/linker64";
        wrapped[1] = plan_dup(p, target);
        for (int i = 1; i < cn; i++) wrapped[i + 1] = argv[i];
        wrapped[cn + 1] = NULL;
        p->exec_path = "/system/bin/linker64";
        p->argv = wrapped;
    } else {
        p->exec_path = plan_dup(p, target);
        p->argv = (char **)argv;
    }
    p->envp = host_env(p, envp);
    if (!p->exec_path || !p->envp) {
        p->err = ENOMEM;
        return 0;
    }
    return 1;
}

// ---------- familia exec ----------

typedef int (*execve_fn)(const char *, char *const *,
                         char *const *);
typedef int (*spawn_fn)(pid_t *, const char *, const void *,
                        const void *, char *const *,
                        char *const *);

static execve_fn real_execve(void) {
    return (execve_fn)dlsym(RTLD_NEXT, "execve");
}

int execve(const char *path, char *const argv[],
           char *const envp[]) {
    if (!path || !path[0]) {
        errno = ENOENT;
        return -1;
    }
    plan_t p;
    for (int i = 0; i < 96; i++) p.owned[i] = NULL;
    p.nowned = 0;
    p.err = 0;
    p.exec_path = NULL;
    p.argv = NULL;
    p.envp = NULL;
    char *target = strchr(path, '/')
        ? plan_dup(&p, path)
        : resolve_name(&p, path, envp);
    if (!target) {
        plan_free(&p);
        errno = ENOENT;
        return -1;
    }
    if (!build_plan(&p, target, argv, envp, 0)) {
        int err = p.err ? p.err : ENOEXEC;
        plan_free(&p);
        errno = err;
        return -1;
    }
    int r = real_execve()(p.exec_path, p.argv, p.envp);
    int saved = errno;
    plan_free(&p);
    errno = saved;
    return r;
}

int execv(const char *path, char *const argv[]) {
    return execve(path, argv, environ);
}

int execvpe(const char *file, char *const argv[],
            char *const envp[]);

int execvp(const char *file, char *const argv[]) {
    return execvpe(file, argv, environ);
}

int execvpe(const char *file, char *const argv[],
            char *const envp[]) {
    plan_t p;
    for (int i = 0; i < 96; i++) p.owned[i] = NULL;
    p.nowned = 0;
    p.err = 0;
    p.exec_path = NULL;
    p.argv = NULL;
    p.envp = NULL;
    char *target = resolve_name(&p, file, envp);
    if (!target) {
        plan_free(&p);
        errno = ENOENT;
        return -1;
    }
    if (!build_plan(&p, target, argv, envp, 0)) {
        if (p.err == ENOEXEC) {
            // Sem shebang: glibc execvp cai pro /bin/sh.
            int cn = argv_count(argv);
            char **sh_argv = plan_alloc(&p,
                sizeof(char *) * (cn + 3));
            if (sh_argv) {
                sh_argv[0] = "sh";
                sh_argv[1] = target;
                for (int i = 1; i < cn; i++)
                    sh_argv[i + 1] = argv[i];
                sh_argv[cn + 1] = NULL;
                char *sh = resolve_name(&p, "sh", envp);
                plan_t p2;
                for (int i = 0; i < 96; i++) p2.owned[i] = NULL;
                p2.nowned = 0;
                p2.err = 0;
                p2.exec_path = NULL;
                p2.argv = NULL;
                p2.envp = NULL;
                if (sh && build_plan(&p2, sh, sh_argv, envp,
                                     0)) {
                    int r = real_execve()(p2.exec_path,
                                          p2.argv, p2.envp);
                    int saved = errno;
                    plan_free(&p2);
                    plan_free(&p);
                    errno = saved;
                    return r;
                }
                plan_free(&p2);
            }
        }
        int err = p.err ? p.err : ENOEXEC;
        plan_free(&p);
        errno = err;
        return -1;
    }
    int r = real_execve()(p.exec_path, p.argv, p.envp);
    int saved = errno;
    plan_free(&p);
    errno = saved;
    return r;
}

int execl(const char *path, const char *arg, ...) {
    va_list ap;
    va_start(ap, arg);
    // Primeiro argumento ja veio nomeado: remonta a lista.
    char *argv[256];
    int n = 0;
    argv[n++] = (char *)arg;
    char *a;
    while (n < 254 && (a = va_arg(ap, char *)) != NULL)
        argv[n++] = a;
    argv[n] = NULL;
    va_end(ap);
    return execve(path, argv, environ);
}

int execlp(const char *file, const char *arg, ...) {
    va_list ap;
    va_start(ap, arg);
    char *argv[256];
    int n = 0;
    argv[n++] = (char *)arg;
    char *a;
    while (n < 254 && (a = va_arg(ap, char *)) != NULL)
        argv[n++] = a;
    argv[n] = NULL;
    va_end(ap);
    return execvpe(file, argv, environ);
}

int execle(const char *path, const char *arg, ...) {
    va_list ap;
    va_start(ap, arg);
    char *argv[256];
    int n = 0;
    argv[n++] = (char *)arg;
    char *a;
    while (n < 254 && (a = va_arg(ap, char *)) != NULL)
        argv[n++] = a;
    argv[n] = NULL;
    char *const *envp = va_arg(ap, char *const *);
    va_end(ap);
    return execve(path, argv, envp);
}

static int spawn_common(pid_t *pid, const char *path,
                        const void *actions,
                        const void *attr,
                        char *const argv[],
                        char *const envp[], int search) {
    spawn_fn real = (spawn_fn)dlsym(RTLD_NEXT,
        search ? "posix_spawnp" : "posix_spawn");
    if (!path || !path[0]) return ENOENT;
    plan_t p;
    for (int i = 0; i < 96; i++) p.owned[i] = NULL;
    p.nowned = 0;
    p.err = 0;
    p.exec_path = NULL;
    p.argv = NULL;
    p.envp = NULL;
    char *target = search
        ? resolve_name(&p, path, envp)
        : plan_dup(&p, path);
    if (!target) {
        plan_free(&p);
        return ENOENT;
    }
    if (!build_plan(&p, target, argv, envp, 0)) {
        int err = p.err ? p.err : ENOEXEC;
        plan_free(&p);
        return err;
    }
    // O plano ja resolveu caminho/interpretador: o spawn
    // real e sempre o sem busca.
    spawn_fn real_plain =
        (spawn_fn)dlsym(RTLD_NEXT, "posix_spawn");
    int r = real_plain(pid, p.exec_path, actions, attr,
                       p.argv, p.envp);
    (void)real;
    plan_free(&p);
    return r;
}

int posix_spawn(pid_t *pid, const char *path,
                const void *actions, const void *attr,
                char *const argv[], char *const envp[]) {
    return spawn_common(pid, path, actions, attr, argv,
                        envp, 0);
}

int posix_spawnp(pid_t *pid, const char *file,
                 const void *actions, const void *attr,
                 char *const argv[], char *const envp[]) {
    return spawn_common(pid, file, actions, attr, argv,
                        envp, 1);
}
