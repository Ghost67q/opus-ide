# Processos externos: infraestrutura universal

Toda ferramenta externa (git, clang/lld, aapt2, JDK/Gradle,
cmake/ninja via comando nativo, SDK/NDK, plugin, Linux)
executa pela mesma camada. Nada de exceção por ferramenta.

## Camada Java: `com.opus.engine.process`

- `ExecEnvironment` — ambiente consistente: PATH,
  LD_LIBRARY_PATH e OPUS_EXEC_ROOTS com dedupe e ordem
  estável, HOME/TMPDIR, shim (LD_PRELOAD), variáveis
  removidas. `create()` é limpo, `inherited()`/`from(map)`
  partem de foto herdada; mistura só com pedido.
- `ExecutableResolver` — nome solto pelo PATH do ambiente,
  absoluto direto, relativo contra o cwd; classifica
  ELF/script/sistema/ausente e lê classe/máquina/tipo do
  ELF, o PT_INTERP e se é estrangeiro (glibc/musl).
- `ProcessCommand` — envelopa: ELF sob raiz de execução
  vai de `/system/bin/linker64` (W^X bloqueia exec direto
  da pasta do app), script vai do interpretador do `#!`
  (`/usr/bin/env` resolvido no PATH), sistema vai direto,
  estrangeiro com guest configurado vai de proot.
- `ExternalProcess` — start/run com argumentos separados
  (sem shell), cwd, timeout que mata a árvore via /proc,
  captura com teto, exit code.
- `ExecDiagnostic` — causa genérica nomeada no log:
  `exec [CAUSA]: ...` (não encontrado, sem permissão,
  diretório sem acesso, fs noexec, biblioteca ausente,
  arquitetura errada, formato inválido, env ausente,
  timeout, saída com erro).

## Shim nativo: `toolchain/exec-shim.c`

Processo filho (daemon Gradle, worker, driver clang)
chama ferramenta pelo nome solto sem passar pela camada
Java. O shim, via LD_PRELOAD, resolve esse nome ao lado
de OPUS_EXE_PATH (ld.lld) e depois pelo PATH do ambiente
efetivo, reconhece raízes de OPUS_EXEC_ROOTS (mais os
padrões /toolchain/, /gradle-tools/, /native-bin/) e
executa ELF sob raiz via linker64, script pelo
interpretador, sistema direto. Semântica de errno do
execvp preservada (ENOENT/EACCES). Também mantém
/proc/self/exe apontando pro binário real e o redirect
de /etc/resolv.conf (OPUS_RESOLV).

Caso que motivou: settings.gradle.kts chamava `git`
solto, o shim só procurava em jdk/bin, caía no execvp
real e o git da pasta do app morria com EACCES (13).

## ELF estrangeiro (glibc/musl) via guest Linux

Plugin de build baixa a ferramenta dele do Maven e ela é
binário Linux comum: protoc estático ET_EXEC, ferramenta
dinâmica com PT_INTERP `/lib/ld-linux-aarch64.so.1`, musl
equivalente. O linker64 recusa ET_EXEC (`has unexpected
e_type: 2`) e o kernel/seccomp mata glibc estático com
SIGSYS. Não se troca o artefato nem se corrige por
ferramenta: a IDE configura o ambiente e o Gradle baixa e
resolve sozinho, como no Android Studio.

Detecção, mesma regra no Java e no shim: ET_EXEC, PT_INTERP
que não é o linker bionic (`/system|/apex|/vendor/...linker`),
ou PIE estático GNU (ET_DYN sem interp, OS/ABI 3).
Arquitetura diferente da do aparelho não é guest (erro do
linker nomeia). Sistema continua direto.

`GuestExec.configure` liga o guest num `ExecEnvironment`
(proot/loader do APK, rootfs, tmp, home) e vira
`OPUS_GUEST_PROOT/LOADER/ROOT/TMP/HOME` no ambiente.
Configurado em Gradle (daemon e filhos), build nativo e
git. Execução: `proot -0 --link2symlink --kill-on-exit
-r <root>` com binds no mesmo caminho do host (/dev, /proc,
/sys, /system, /apex, ld.config.txt, tmp→/tmp, home→/root,
resolv.conf, raízes de execução, cwd, pasta do alvo,
HOME/TMPDIR, storage), pra argumento absoluto do chamador
valer igual no guest. Bind mesmo-caminho vai nas duas
formas alias do Android (/data/data/<pkg> ↔
/data/user/0/<pkg>, storage emulated/self/sdcard): o
getFilesDir devolve uma forma, o Gradle canonicaliza e
passa argumento na outra, e bind numa forma só não cobre
a outra no guest (protoc rodava, .proto sumia). Ambiente do guest sem LD_PRELOAD/
LD_LIBRARY_PATH do host, com PROOT_LOADER/PROOT_TMP_DIR,
PROOT_DONT_POLLUTE_ROOTFS=1 e PATH com diretórios padrão
do guest na frente. O DONT_POLLUTE vale em toda instância
PRoot da IDE (shim, ProcessCommand guest/qemu e Console
Linux): sem ele o PRoot cria placeholder de bind dentro
do rootfs compartilhado e a instância que termina remove
o placeholder que outra paralela ainda usa — arquivo
some da visão do guest no meio do build (clang, fonte e
pasta de saída sumindo em ndk-builds paralelos). Com ele,
o glue é temporário por instância em PROOT_TMP_DIR. Filho do
guest acha sh/libs do rootfs pelo PATH e binário bionic
pelo /system; neto estrangeiro chamado por filho bionic
volta pelo shim.

Rootfs Debian instalado = guest completo. Sem rootfs, root
vazio + binds: binário estático roda igual, dinâmico
precisa do Linux da preparação da IDE (aviso curto no log
do build Gradle, nada baixa sozinho). Daemon Gradle
reaproveitado mantém shim/ambiente antigos: marcador
`gradle-tools/.daemon-exec-env` com shim+guest+qemu; mudou,
daemon encerra uma vez e o novo já nasce com o ambiente.

## Interpretadores host e detecção de host

Script de SDK/NDK/plugin com shebang padrão
(`#!/usr/bin/env bash`, `#!/bin/bash`, `#!/bin/sh`) tem
que executar: interpretador ausente no PATH do daemon
vira ENOENT com cara de arquivo ausente (ndk-build do
NDK 26 morria na linha 3, exit 126, sendo falta de
bash). A preparação instala bash ARM oficial do Termux
(fecho NEEDED: readline/ncurses/libandroid-support/
libiconv) em `gradle-tools/interpreters/bin`, no PATH
do daemon antes de `/system/bin`, junto do wrapper
`uname`/`arch` apresentando host **Linux x86_64** — é a
arquitetura das ferramentas host que SDK/NDK entregam
e que o emulador executa; script que detecta host pra
escolher prebuilt (ndk-build: HOST_TAG) precisa desse
valor, não do aarch64 do aparelho. Projeto com build
nativo sem interpretadores instalados falha nomeado na
preparação. Limite: python3/perl nativos não são
provisionados no host (dentro do guest x86 o sysroot
tem o ambiente Linux; script `#!/usr/bin/python3` fora
dele continua sem interpretador).

## ELF x86-64 via qemu-user dentro do proot

O zip oficial do SDK/NDK só traz host x86_64 (aidl,
llvm-rs-cc, clang do NDK, dexdump) e plugin baixa
binário linux-x86_64: `e_machine=62` fora de caminho
de sistema executa emulado quando
`OPUS_QEMU_X86_64`/`OPUS_X86_SYSROOT` estão no ambiente
— shim e camada Java montam o mesmo plano. O qemu roda
**dentro do proot com o sysroot amd64 como raiz**
(binds mesmos do guest, mais qemu/sysroot/preload e
libs do host nos mesmos caminhos): só assim `/bin/sh`,
`/usr/bin/env`, coreutils e `/tmp` gravável existem
pro guest (make com `-O` cria tmpfile em `/tmp` fixo,
ignorando TMPDIR; receita chama `/bin/sh`). Ambiente
do guest vai por `-E` do qemu (LD_LIBRARY_PATH com
lib64 vizinha do alvo + sysroot, PATH Linux na frente,
`OPUS_HOST_*` com preload/libs do host pra filho ARM
restaurar). Filho x86 do guest não re-executa sozinho
— sem binfmt_misc o kernel recusa EM_X86_64 — então o
preload x86 `opus-x86-exec.so` (`toolchain/
x86-exec-shim.c`) dentro do guest intercepta a família
exec/posix_spawn e re-roteia: ELF x86 vira linker64 +
qemu de novo, script resolve interpretador (env pelo
PATH do guest), ELF ARM sob raiz vai de linker64 com
ambiente do host restaurado. É a cadeia make → clang →
ld.lld e shell → coreutils funcionando sem exceção por
ferramenta. Sem proot configurado, qemu direto com o
mesmo preload; limite: `/tmp` continua o do host (não
gravável) e make com output-sync pode falhar.

Preparação Gradle garante qemu (pacotes Termux pelo
índice, fecho NEEDED) + sysroot amd64 do Debian pelo
índice antes do build: além da libc, dash/bash/
coreutils e o fecho NEEDED conferido (libacl/libattr/
libcap/libgmp/libssl, zlib/libxml2/icu/lzma pras libs
que clang/ld.lld pedem), `bin/sh`/`bin/bash` como
cópias reais (usrmerge deixa bin/ vazio) e o preload
do guest em usr/lib. Detecta o que a estrutura exige
(AIDL/RenderScript/NDK/protobuf/composite/submódulos):
peça exigida que não instalou falha nomeada na
preparação, não no meio do build. aidl/aapt/zipalign
ARM continuam preferidos no build-tools (verificação
por arquitetura ELF, aplica mesmo com instalação
parcial); qemu é a rede pra todo o resto x86_64.
Provado no aparelho: aidl x86_64 compilando AIDL e
ndk-build real (NDK r26b) gerando .so ARM64 pela
cadeia completa. O NDK também é garantido pela IDE
na preparação (pacote oficial do manifesto, igual
platform/build-tools): declarado instala, instalado
incompleto reinstala nomeando a peça que faltava —
antes quem baixava era o AGP no meio do build e
instalação incompleta (header __type_traits ausente)
nunca se reparava. A extração de zip de distribuição
confere cada entrada do diretório central contra o
disco (tamanho, symlink materializado) e falha
nomeando o que sumiu. Saída do link nativo que some
entre compilar e linkar (ld.lld failed to open em
obj/) repete o build uma vez, nomeado. Limites: emulação é mais lenta que
nativo; binário x86 estático não carrega o preload
(filho x86 dele continua ENOEXEC); exec por syscall
crua sem libc dentro do guest não intercepta;
coreutils who/pinky/users pedem libsystemd, fora do
sysroot (build não usa).

## Ambientes isolados

Linux guest (proot) e plugin (qjs via proot) usam a
camada só pra start/diagnóstico, com ambiente limpo do
guest: PATH do host nunca entra. Gradle monta o
ambiente dele via ExecEnvironment (PATH estável com
git/jdk/native-bin/platform-tools/interpretadores, OPUS_EXEC_ROOTS
cobrindo tools/toolchain/filesDir) porque daemon
reaproveitado mantém o ambiente de quem o subiu.

## Limites

- posix_spawn no bionic não reporta falha de exec do
  filho de forma síncrona (exit 127); ELF de arquitetura
  errada sob raiz vira erro do linker no filho.
- fexecve não interceptado; execveat com AT_EMPTY_PATH
  é passthrough.
- Diagnóstico por saída é heurística conservadora
  (assinatura do linker); canExecute() pode não refletir
  SELinux.
- Nada disso contorna o Android: exec direto da pasta
  do app continua bloqueado, o caminho é o linker do
  sistema, como sempre foi.
- Guest: argv[0] original se perde (proot usa o caminho
  do alvo); `--kill-on-exit` encerra processo que o guest
  daemonizar; filho bionic dentro do guest não tem shim,
  então estrangeiro chamado por ele não roteia de novo;
  dinâmico glibc sem rootfs instalado falha no loader do
  guest com o aviso da preparação no log.
