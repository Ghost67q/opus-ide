# PRoot nativo (Console Linux) — arm64

Binários do PRoot embutidos na Opus IDE para rodar um guest
Linux (Debian) sem root:

- `app/src/main/jniLibs/arm64-v8a/libproot.so` — PRoot 5.5.0,
  PIE bionic (só `libc.so`/`libdl.so`; talloc linkado estático).
- `app/src/main/jniLibs/arm64-v8a/libproot-loader.so` — loader
  estático freestanding em `0x2000000000`.

São executáveis, não bibliotecas JNI: o nome `.so` faz o Android
extrair para `nativeLibraryDir` (`extractNativeLibs=true` já está
no manifest), onde o W^X ainda permite `exec`. Ao lançar, a IDE
precisa definir:

```
PROOT_LOADER=<nativeLibraryDir>/libproot-loader.so
TMPDIR=<filesDir>/tmp        (gravável; nunca /tmp do Android)
```

Sem `PROOT_LOADER` o PRoot tenta extrair o loader embutido para
um arquivo temporário e executar de lá — proibido pelo W^X dentro
do app.

## Build reproduzível

```
sh native/proot/build.sh
```

Baixa as fontes pinadas com sha256 conferido, aplica
`patches/*.patch`, compila talloc estático e o PRoot com
clang/lld e instala os dois binários em `jniLibs/arm64-v8a/`
(strip + hash impressos). Provado no aparelho via Termux
(clang 21.1.8). Cross-compile com NDK: ver cabeçalho do script.
Os binários versionados no `jniLibs` são o artefato; o
`build.js` não recompila o nativo a cada APK, só exige as duas
entradas no `verifyApk`.

Fontes pinadas:

| Projeto | Versão | URL | sha256 do tarball |
|---|---|---|---|
| PRoot | 5.5.0 | https://github.com/proot-me/proot/archive/refs/tags/v5.5.0.tar.gz | `287cfb27f58e100b0153006cb352268225bb9ad9d41d9b52ed56d01a22c13e6f` |
| talloc | 2.4.2 | https://www.samba.org/ftp/talloc/talloc-2.4.2.tar.gz | `85ecf9e465e20f98f9950a52e9a411e14320bc555fa257d87697b7e7a9b1d8a6` |

## Patches próprios (nenhum código de fork)

1. `0001-loader-image-base.patch` (`src/GNUmakefile`, 1 linha):
   o link do loader usa `-Ttext=0x2000000000`, que faz o lld
   tentar escrever um arquivo de ~128 GiB e morrer com
   `File size limit exceeded` (RLIMIT_FSIZE do Android).
   `--image-base=0x2000000000` gera o mesmo endereço virtual com
   `p_offset` pequeno (loader de ~2,4 KB).
2. `0002-sigsys-handler-loader.patch`
   (`src/loader/loader.c`, `src/loader/assembly-arm64.h`):
   o seccomp do Android responde syscall fora da allowlist com
   `SECCOMP_RET_TRAP` → SIGSYS (`si_code == SYS_SECCOMP`,
   `si_syscall` = número bloqueado), em vez de `-ENOSYS`. Guest
   glibc espera ENOSYS e faz fallback; com a disposição padrão
   ele morre com "Bad system call" (ex.: `set_robust_list` 99,
   `rseq` 293 no startup). O loader instala um handler SIGSYS
   via `rt_sigaction` cru antes de pular pro guest (sem outro
   `execve`, então o handler sobrevive; todo `execve` do guest
   passa pelo loader de novo). No trap o kernel já pulou a
   syscall e o `pc` está depois do `svc`, então devolver ENOSYS
   é escrever `x0 = -38` no ucontext interrompido
   (`uc_mcontext.regs[0]` em `ucontext+184` no aarch64;
   `si_code` em `siginfo+8`). SIGSYS de verdade (kill/tgkill,
   `si_code != SYS_SECCOMP`) restaura o padrão e se re-dispara.
3. `0003-sigsys-tracer.patch` (`src/tracee/event.c`): o handler
   do loader sozinho não basta — bash/perl resetam as
   disposições para `SIG_DFL` no filho após o `fork`, e uma
   syscall bloqueada nessa janela (ex.: `close_range` fechando
   fds) mata o filho antes do próximo `execve`/loader. O tracer
   vê o signal-delivery stop antes do tracee, independente da
   disposição: se `PTRACE_GETSIGINFO` disser
   `si_code == SYS_SECCOMP`, suprime o sinal e escreve
   `-ENOSYS` no registrador de resultado (`SYSARG_RESULT`, x0).
   SIGSYS que não é trap é entregue como está.

4. `0004-link2symlink-stat-eperm.patch`
   (`src/extension/link2symlink/link2symlink.c`): corrige a
   quebra intermitente do `apt install` (`tar: -: Cannot
   open: Operation not permitted`, debconf idem). No sysexit
   de stat, o `lstat` do caminho vindo de `/proc/self/fd`
   (`pipe:[...]`, socket, arquivo deletado) falhava sem
   checagem e o código seguia com `statl` não inicializado;
   lixo com cara de `S_ISLNK` fazia `my_readlink` falhar e
   o retorno `-1` dele era gravado no resultado do guest
   como `-EPERM`, derrubando o `fstat` de stdin/stdout em
   pipe (tar lendo de `-`, dpkg, debconf, `cat` em pipe).
   Só aparecia com `-0` + `--link2symlink` juntos, porque é
   a combinação que deixa o lixo certo na pilha do tracer.
   O patch: `lstat` que falha = não é fake hard link, deixa
   o resultado do kernel; `my_readlink` e as chamadas de
   host retornam `-errno`, nunca `-1`; stat de fake hard
   link só grava o `nlink` (escrever o `struct stat` do
   host inteiro corrompia `statx`: `ls`/`stat` mostravam
   mode/nlink/uid/size lixo); `link`/`linkat` viram
   `symlinkat` (arm64 não tem `symlink(2)`, todo `ln`
   falhava ENOENT depois de converter o arquivo); caminho
   traduzido não é trocado pelo arquivo final em
   unlink/rename/link (apagava o arquivo final e deixava
   todos os links pendurados), e `renameat2` decrementa a
   contagem como `renameat`.

## Licença e oferta de fonte

PRoot é GPL-2.0-or-later (texto em `COPYING.proot`); talloc é
LGPL-3.0-or-later e vai linkado estaticamente. A fonte
correspondente dos binários em `jniLibs` é: os tarballs pinados
acima (URLs + sha256) + os patches em `patches/` + este
`build.sh` e `talloc-config.h` — ou seja, qualquer pessoa pode
reconstruir e relinkar os binários a partir deste diretório.
Ao publicar a IDE, manter este diretório no repositório e
adicionar PRoot/talloc aos créditos (`docs/CREDITOS.md` e
`SettingsAboutSection.creditsSection`).

## Uso provado (guest Debian trixie-slim)

Rootfs pinado (30.284.291 B, sha256
`9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed`):
extrair convertendo hardlink em cópia (o Android nega hardlink
na extração: `usr/bin/perl5.40.1`), escrever `etc/resolv.conf`,
e rodar com `--link2symlink` (sem isso o dpkg morre criando
`status-old` por hardlink):

```
PROOT_LOADER=<...>/libproot-loader.so libproot.so \
  --link2symlink -0 -r <rootfs> -b /dev -b /proc -b /sys -w /root \
  /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
  /bin/bash -c 'apt-get -o APT::Sandbox::User=root update'
```

Provado no aparelho com estes binários: `bash` + `id`
(uid=0 fake), `apt-get update` exit 0, `install hello tree`
exit 0, `hello` e `tree --version` executando. Depois do
patch 0004, em loop com pipes separados igual ao APK:
`cat` em pipe 100/100 (antes ~20/30), `apt install tree`
interativo respondendo `y` 10/10 com remove entre eles,
`tree`+`jq`+`file` instalando e rodando, hard link
criando/movendo/apagando um lado sem quebrar o outro.

## Limites conhecidos

- Só arm64-v8a; sem loader 32-bit (guest armhf/i386 não roda).
- `--link2symlink` grava symlink com caminho absoluto do host
  (ex.: `var/lib/dpkg/status` → `<rootfs>/var/lib/dpkg/.l2s.*`):
  rootfs movido/renomeado quebra esses links.
- Guest que instala o próprio handler SIGSYS recebe os traps do
  Android se o tracer não consumir antes — na prática o tracer
  consome todo trap `SYS_SECCOMP`, então sandbox seccomp do
  próprio guest (ex.: Chromium) não enxerga os traps.
- Syscall bloqueada sempre vira ENOSYS, mesmo quando o guest
  preferia outro errno; é o comportamento que a glibc espera.
- `RUNPATH` do clang do Termux fica gravado no `libproot.so`
  (caminho inexistente dentro do app; o linker ignora e acha
  `libc.so`/`libdl.so` no caminho padrão).
- Fake root (`-0`) não é root: grupos reais vazam no `id`,
  `/dev` é o do Android (limitado), sem systemd, sem mount real.
