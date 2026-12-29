# Toolchain: decisões e armadilhas

## aapt2

Análise (GitHub/AndroidIDE/ARSCLib): a forma robusta de usar aapt2
dentro de um app Android é o binário nativo empacotado como
`libaapt2.so` em `jniLibs`, com `extractNativeLibs=true`, executado
de `applicationInfo.nativeLibraryDir` — é o que o AndroidIDE faz e
o que a Opus IDE já fazia. O binário atual é estático arm64
(aapt 2.19, NDK r27c) e o step de recursos vinha passando
("recursos vinculados · R.java gerado"); o erro seguinte era do ECJ.
Alternativas avaliadas: ARSCLib (Java puro, substitui aapt/aapt2
para ler/escrever recursos binários, mas não valida como o aapt2
nem gera R.java do mesmo jeito) — não adotada como motor principal.
Melhorias aplicadas: ambiente controlado (HOME/TMPDIR dentro do
app), stdin fechado, watchdog, versão do aapt2 no log do build e
erro com código de saída + saída completa.

## ECJ e javax.lang.model

O Android tem `javax.lang.model` no bootclasspath como API oculta.
Dexar as classes do JDK no APK não basta: a resolução cai na classe
oculta do sistema e falha com
`Failed resolution of: Ljavax/lang/model/SourceVersion;`.
Solução: relocar `javax.lang.model`, `javax.tools` e
`javax.annotation.processing` para `opusx.*` no ECJ e nas classes
extraídas do `java.compiler.jmod` (`scripts/relocate-javax.py`,
troca de mesmo tamanho nos bytes das classes).

## Shizuku

A API do Rikka tem 4 artefatos: `api`, `provider`, `aidl` e
`shared`. Só api+provider fazia a IDE fechar ao abrir com o
Shizuku ligado (`IShizukuService` faltando) e a permissão nunca
funcionar. Agora os 4 vão dexados e verificados. O pedido de
permissão usa os listeners oficiais (binder recebido/morto e
resultado), espera o binder se necessário e nunca é automático
ao abrir — só com toque do usuário. Sui é desligado no
`OpusApplication` antes do `ShizukuProvider`.
