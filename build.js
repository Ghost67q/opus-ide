// opus/ide/build.js
// Compila a própria Opus IDE usando as ferramentas do Opus e integra
// a toolchain DENTRO do APK da IDE (sem motor em JavaScript no app):
//
//   toolchain/ecj.jar .......... compilador Java (Maven, sha1 conferido)
//   toolchain/d8.jar ........... dex (cópia de ../android/tools/lib)
//   toolchain/apksigner.jar .... assinatura (cópia de ../android/tools/lib)
//   toolchain/ecj-relocated.jar  ECJ com javax.* relocado p/ opusx.*
//   toolchain/shizuku-*.jar .... api+provider+aidl+shared do Rikka
//                                (TODAS as dependências do Maven)
//   assets/toolchain/debug.keystore (android.jar/stdlib: download oficial)
//   clang/lld/aapt2+runtime: download Termux no setup (fora do APK)
//   assets/toolchain/exec-shim.so  shim de exec (fonte toolchain/exec-shim.c)
//   lib/arm64-v8a/libproot.so + libproot-loader.so
//        PRoot 5.5.0 do Console Linux (executaveis em jniLibs,
//        fonte/patches/build em native/proot/; nao recompila aqui)
//
// Depois: ui-lib e engine-lib viram .jar e o app é compilado pelo
// compiler do Opus com os jars locais de app/libs.json ("local").
// No fim, confirma 100% a presença das bibliotecas dentro do APK.
//
// Uso:  cd ~/opus/ide && node build.js [--clean]
const fs = require('fs');
const path = require('path');
const https = require('https');
const http = require('http');
const crypto = require('crypto');
const { execFileSync } = require('child_process');

const IDE = __dirname;
const OPUS = path.resolve(IDE, '..');
const ANDROID_JAR = path.join(OPUS, 'android', 'jar', 'android.jar');
const TOOLCHAIN = path.join(IDE, 'toolchain');
const { compile } = require(path.join(OPUS, 'android', 'compiler'));

const ECJ_VERSION = '3.40.0';
const SHIZUKU_VERSION = '13.1.5';
const ANDROIDSVG_VERSION = '1.4';
const JSCH_VERSION = '0.1.55';
// cloudfare-java-url: biblioteca Java pura do acesso público Cloudflare.
// Copiada do dist local e fixada por sha256. Sem binário externo.
const CLOUDFLARE_URL_JAR = 'cloudfare-java-url-1.2.0.jar';
const CLOUDFLARE_URL_SHA256 = '713d83dea434c22568a298389888086e121499c5cd76c85bf44a847e2149227b';

const sha256 = file => crypto.createHash('sha256')
  .update(fs.readFileSync(file)).digest('hex');
const sha1 = buffer => crypto.createHash('sha1').update(buffer).digest('hex');
const human = bytes => bytes < 1024 * 1024
  ? `${(bytes / 1024).toFixed(1)} KB`
  : `${(bytes / 1024 / 1024).toFixed(1)} MB`;

const download = url => new Promise((resolve, reject) => {
  const client = url.startsWith('https:') ? https : http;
  client.get(url, { headers: { 'User-Agent': 'OpusIDE-build/2.3' } }, res => {
    if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
      res.resume();
      download(res.headers.location).then(resolve, reject);
      return;
    }
    if (res.statusCode !== 200) {
      res.resume();
      reject(new Error(`HTTP ${res.statusCode} em ${url}`));
      return;
    }
    const chunks = [];
    res.on('data', chunk => chunks.push(chunk));
    res.on('end', () => resolve(Buffer.concat(chunks)));
  }).on('error', reject);
});

const downloadVerified = async (url, dest) => {
  if (fs.existsSync(dest) && fs.statSync(dest).size > 0) return dest;
  console.log(`[toolchain] baixando ${path.basename(dest)}…`);
  const bytes = await download(url);
  try {
    const expected = (await download(`${url}.sha1`)).toString('utf8')
      .trim().split(/\s+/)[0].toLowerCase();
    const actual = sha1(bytes);
    if (expected && expected !== actual) {
      throw new Error(`sha1 não confere para ${url}: ${actual} != ${expected}`);
    }
    console.log(`[toolchain] sha1 OK ${path.basename(dest)}`);
  } catch (err) {
    if (String(err.message).includes('sha1 não confere')) throw err;
    console.log(`[toolchain] sem .sha1 para ${path.basename(dest)} (seguindo)`);
  }
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.writeFileSync(dest, bytes);
  return dest;
};

// Copia só quando o conteúdo muda: preserva mtime e o cache de dex.
const copyIfChanged = (source, dest) => {
  if (!fs.existsSync(source)) throw new Error(`não encontrado: ${source}`);
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  if (fs.existsSync(dest)
      && fs.statSync(dest).size === fs.statSync(source).size
      && sha256(dest) === sha256(source)) {
    return dest;
  }
  fs.copyFileSync(source, dest);
  return dest;
};

const jarHasClass = (jar, className) => {
  const listing = execFileSync('jar', ['tf', jar], { encoding: 'utf8' });
  return listing.split(/\r?\n/).includes(`${className}.class`);
};

const requireClass = (jar, className, label) => {
  if (!jarHasClass(jar, className)) {
    throw new Error(`${label}: classe ${className} NÃO está em ${jar}`);
  }
  console.log(`[verificação] ✓ ${label} (${className})`);
};

const prepareToolchain = async () => {
  fs.mkdirSync(TOOLCHAIN, { recursive: true });

  const ecj = await downloadVerified(
    `https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/${ECJ_VERSION}/ecj-${ECJ_VERSION}.jar`,
    path.join(TOOLCHAIN, 'ecj.jar'));
  const d8 = copyIfChanged(
    path.join(OPUS, 'android', 'tools', 'lib', 'd8.jar'),
    path.join(TOOLCHAIN, 'd8.jar'));
  const apksigner = copyIfChanged(
    path.join(OPUS, 'android', 'tools', 'lib', 'apksigner.jar'),
    path.join(TOOLCHAIN, 'apksigner.jar'));

  const aarClassesJar = async (artifact, destName) => {
    const dest = path.join(TOOLCHAIN, destName);
    if (fs.existsSync(dest)) return dest;
    const aar = await downloadVerified(
      `https://repo1.maven.org/maven2/dev/rikka/shizuku/${artifact}/${SHIZUKU_VERSION}/${artifact}-${SHIZUKU_VERSION}.aar`,
      path.join(TOOLCHAIN, `shizuku-${artifact}-${SHIZUKU_VERSION}.aar`));
    const extractDir = path.join(TOOLCHAIN, `shizuku-${artifact}-aar`);
    fs.rmSync(extractDir, { recursive: true, force: true });
    fs.mkdirSync(extractDir, { recursive: true });
    execFileSync('jar', ['xf', aar], { cwd: extractDir, stdio: 'inherit' });
    const classes = path.join(extractDir, 'classes.jar');
    if (!fs.existsSync(classes)) {
      throw new Error(`AAR do Shizuku (${artifact}) sem classes.jar`);
    }
    fs.copyFileSync(classes, dest);
    fs.rmSync(extractDir, { recursive: true, force: true });
    return dest;
  };
  // O Android não tem javax.lang.model / javax.tools /
  // javax.annotation.processing, e o ECJ quebra sem elas
  // ("Failed resolution of: Ljavax/lang/model/SourceVersion;").
  // Extraímos essas classes do java.compiler.jmod do JDK do
  // Termux e dexificamos junto com a IDE.
  const javaxJar = path.join(TOOLCHAIN, 'javax-model.jar');
  {
    const prefix = process.env.PREFIX || '/data/data/com.termux/files/usr';
    const jvmDir = path.join(prefix, 'lib', 'jvm');
    let jmod = null;
    if (fs.existsSync(jvmDir)) {
      for (const entry of fs.readdirSync(jvmDir).sort().reverse()) {
        const candidate = path.join(jvmDir, entry, 'jmods', 'java.compiler.jmod');
        if (fs.existsSync(candidate)) { jmod = candidate; break; }
      }
    }
    if (!jmod) throw new Error('java.compiler.jmod não encontrado em ' + jvmDir);
    const extractDir = path.join(TOOLCHAIN, 'javax-extract');
    fs.rmSync(extractDir, { recursive: true, force: true });
    fs.mkdirSync(extractDir, { recursive: true });
    const listing = execFileSync('jar', ['tf', jmod], { encoding: 'utf8' })
      .split(/\r?\n/)
      .filter(name => /^classes\/javax\/(lang\/model|annotation\/processing|tools)\//.test(name)
        && name.endsWith('.class'));
    if (!listing.includes('classes/javax/lang/model/SourceVersion.class')) {
      throw new Error('SourceVersion não está no java.compiler.jmod');
    }
    execFileSync('jar', ['xf', jmod, ...listing],
      { cwd: extractDir, stdio: 'inherit' });
    fs.rmSync(javaxJar, { force: true });
    execFileSync('jar', ['cf', javaxJar, '-C', path.join(extractDir, 'classes'), '.'],
      { stdio: 'inherit' });
    fs.rmSync(extractDir, { recursive: true, force: true });
    console.log(`[toolchain] javax-model.jar com ${listing.length} classe(s) `
      + 'javax.lang.model/tools/processing (faltam no Android)');
  }

  // Relocação javax -> opusx: o bootclasspath do Android tem
  // javax.lang.model como API oculta, então mesmo dexando as
  // classes no APK a resolução cai na classe oculta do sistema e
  // falha ("Failed resolution of: Ljavax/lang/model/SourceVersion;").
  // Renomeando o pacote no ECJ e nas classes extraídas, a IDE usa
  // as próprias cópias. Ver scripts/relocate-javax.py.
  const relocate = (src, dest, renameEntries) => {
    const args = [path.join(IDE, 'scripts', 'relocate-javax.py'), src, dest];
    if (renameEntries) args.push('--rename-entries');
    execFileSync('python3', args, { stdio: 'inherit' });
    return dest;
  };
  const ecjRelocated = relocate(ecj,
    path.join(TOOLCHAIN, 'ecj-relocated.jar'), false);
  const javaxRelocated = relocate(javaxJar,
    path.join(TOOLCHAIN, 'javax-model-relocated.jar'), true);

  // TODAS as dependências do Shizuku: api depende de aidl+shared.
  // Sem aidl/shared a IDE fechava ao abrir com o Shizuku ligado
  // (NoClassDefFoundError de moe.shizuku.server.IShizukuService).
  const shizukuJar = await aarClassesJar('api', 'shizuku-api.jar');
  const shizukuProviderJar = await aarClassesJar('provider', 'shizuku-provider.jar');
  const shizukuAidlJar = await aarClassesJar('aidl', 'shizuku-aidl.jar');
  const shizukuSharedJar = await aarClassesJar('shared', 'shizuku-shared.jar');

  // AndroidSVG: renderiza os ícones Iconify/Lucide da ui-lib
  // (ui/icon) baixados em runtime. Mesmo caminho do Shizuku:
  // AAR do Maven -> classes.jar na toolchain -> dex do app.
  // JSch: cliente SSH do túnel srv.us (acesso público do MCP).
  const jschJar = await downloadVerified(
    `https://repo1.maven.org/maven2/com/jcraft/jsch/${JSCH_VERSION}/jsch-${JSCH_VERSION}.jar`,
    path.join(TOOLCHAIN, 'jsch.jar'));
  // cloudfare-java-url: copia o jar da biblioteca local e confere o sha256.
  const cloudflareSrc = path.join(require('os').homedir(), 'library',
    'cloudfare-java-url', 'dist', CLOUDFLARE_URL_JAR);
  if (!fs.existsSync(cloudflareSrc)) throw new Error(`biblioteca ausente: ${cloudflareSrc}`);
  const cloudflareHash = require('crypto').createHash('sha256')
    .update(fs.readFileSync(cloudflareSrc)).digest('hex');
  if (cloudflareHash !== CLOUDFLARE_URL_SHA256) {
    throw new Error(`${CLOUDFLARE_URL_JAR} com sha256 divergente: ${cloudflareHash}`);
  }
  const cloudflareJar = path.join(TOOLCHAIN, CLOUDFLARE_URL_JAR);
  fs.copyFileSync(cloudflareSrc, cloudflareJar);
  const androidSvgJar = path.join(TOOLCHAIN, 'androidsvg.jar');
  if (!fs.existsSync(androidSvgJar)) {
    const aar = await downloadVerified(
      `https://repo1.maven.org/maven2/com/caverock/androidsvg-aar/${ANDROIDSVG_VERSION}/androidsvg-aar-${ANDROIDSVG_VERSION}.aar`,
      path.join(TOOLCHAIN, `androidsvg-aar-${ANDROIDSVG_VERSION}.aar`));
    const extractDir = path.join(TOOLCHAIN, 'androidsvg-aar');
    fs.rmSync(extractDir, { recursive: true, force: true });
    fs.mkdirSync(extractDir, { recursive: true });
    execFileSync('jar', ['xf', aar], { cwd: extractDir, stdio: 'inherit' });
    const classes = path.join(extractDir, 'classes.jar');
    if (!fs.existsSync(classes)) {
      throw new Error('AAR do AndroidSVG sem classes.jar');
    }
    fs.copyFileSync(classes, androidSvgJar);
    fs.rmSync(extractDir, { recursive: true, force: true });
  }

  const assets = path.join(IDE, 'app', 'src', 'main', 'assets', 'toolchain');
  // android.jar: download oficial na 1ª abertura (Toolchain.java)
  // stdlib 2.1.0, mesma versao do compilador embutido.
  // kotlin-stdlib: download oficial Maven Central na 1ª abertura
  copyIfChanged(
    path.join(OPUS, 'android', 'tools', 'debug.keystore'),
    path.join(assets, 'debug.keystore'));
  // Módulo do compilador Kotlin: kotlin-compiler-embeddable
  // reduzido com R8 e dexificado (toolchain/kotlin-compiler.zip),
  // carregado via DexClassLoader só ao compilar .kt.
  const kotlinModule = path.join(TOOLCHAIN, 'kotlin-compiler.zip');
  if (!fs.existsSync(kotlinModule)) {
    throw new Error('módulo Kotlin ausente: ' + kotlinModule
      + ' (gere com scripts/build-kotlin-module.sh)');
  }
  copyIfChanged(kotlinModule, path.join(assets, 'kotlin-compiler.zip'));
  // Templates de projeto/debug: templates/ -> assets/templates.zip
  execFileSync('zip', ['-qr',
    path.join(IDE, 'app', 'src', 'main', 'assets', 'templates.zip'),
    '.'], { cwd: path.join(IDE, 'templates') });

  // Recursos Java das bibliotecas (.properties, .rsc do parser
  // do ECJ, .props, .kotlin_builtins, META-INF/services):
  // dexificar o jar joga isso fora, e o ECJ quebra sem o bundle
  // de mensagens e sem parser1.rsc ("missing file parser1.rsc").
  // Eles vão para
  // app/src/main/resources e o compiler do Opus coloca no APK no
  // caminho original, onde o classloader encontra.
  const javaRes = path.join(IDE, 'app', 'src', 'main', 'resources');
  fs.rmSync(javaRes, { recursive: true, force: true });
  fs.mkdirSync(javaRes, { recursive: true });
  let resourceCount = 0;
  for (const jar of [d8]) {
    const listing = execFileSync('jar', ['tf', jar], { encoding: 'utf8' })
      .split(/\r?\n/)
      .filter(name => /\.(properties|rsc|props|kotlin_builtins)$/.test(name)
        || name.startsWith('META-INF/services/'));
    const entries = listing.filter(name => !name.endsWith('/'));
    if (entries.length) {
      execFileSync('jar', ['xf', jar, ...entries],
        { cwd: javaRes, stdio: 'inherit' });
      resourceCount += entries.length;
    }
  }
  // Provider NIO "jar" da IDE (o Android nao traz o do JDK e
  // o ambiente IntelliJ do kotlinc abre o modulo como
  // FileSystem): registrado via META-INF/services.
  const nioService = path.join(javaRes,
    'META-INF/services/java.nio.file.spi.FileSystemProvider');
  fs.mkdirSync(path.dirname(nioService), { recursive: true });
  fs.writeFileSync(nioService, 'opusx.nio.JarFileSystemProvider\n'
    + 'opusx.nio.JrtFileSystemProvider\n');
  console.log(`[toolchain] ${resourceCount} recurso(s) Java (.properties/.rsc/services) `
    + 'extraídos para o APK');


  console.log('[toolchain] bibliotecas que entram no APK:');
  for (const file of [d8, javaxRelocated,
    shizukuJar, shizukuProviderJar, shizukuAidlJar, shizukuSharedJar,
    path.join(assets, 'debug.keystore')]) {
    console.log(`  ${path.relative(IDE, file)} · ${human(fs.statSync(file).size)}`
      + ` · sha256 ${sha256(file).slice(0, 16)}…`);
  }

  requireClass(shizukuJar, 'rikka/shizuku/Shizuku', 'Rikka Shizuku API');
  requireClass(shizukuProviderJar, 'rikka/shizuku/ShizukuProvider', 'Rikka ShizukuProvider');
  requireClass(javaxRelocated, 'opusx/lang/model/SourceVersion',
    'javax.lang.model relocado (opusx)');
  requireClass(javaxRelocated, 'opusx/tools/JavaFileObject',
    'javax.tools relocado (opusx)');
  requireClass(shizukuAidlJar, 'moe/shizuku/server/IShizukuService',
    'Rikka Shizuku aidl');
  requireClass(shizukuSharedJar, 'rikka/shizuku/ShizukuApiConstants',
    'Rikka Shizuku shared');
  requireClass(androidSvgJar, 'com/caverock/androidsvg/SVG', 'AndroidSVG');
  requireClass(d8, 'com/android/tools/r8/D8', 'D8');
  requireClass(jschJar, 'com/jcraft/jsch/JSch', 'JSch (srv.us)');
  requireClass(cloudflareJar, 'cloudfare/url/CloudflareTunnel', 'cloudfare-java-url');
  return { d8, javaxJar: javaxRelocated, jschJar, cloudflareJar,
    shizukuJar, shizukuProviderJar, shizukuAidlJar, shizukuSharedJar,
    androidSvgJar };
};

const javaSources = dir => {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...javaSources(full));
    else if (entry.name.endsWith('.java')) out.push(full);
  }
  return out.sort();
};

const buildLibrary = (name, extraClasspath) => {
  const root = path.join(IDE, name);
  const src = path.join(root, 'src', 'main', 'java');
  const build = path.join(root, 'build');
  const classes = path.join(build, 'classes');
  const jar = path.join(build, `${name}.jar`);
  fs.rmSync(classes, { recursive: true, force: true });
  fs.mkdirSync(classes, { recursive: true });

  const sources = javaSources(src);
  console.log(`[${name}] javac ${sources.length} arquivo(s) Java`);
  execFileSync('javac', [
    '-proc:none', '-Xlint:-options', '-source', '8', '-target', '8',
    '-bootclasspath', ANDROID_JAR,
    '-cp', [ANDROID_JAR, ...extraClasspath].join(path.delimiter),
    '-d', classes, ...sources,
  ], { stdio: 'inherit' });

  fs.rmSync(jar, { force: true });
  execFileSync('jar', ['cf', jar, '-C', classes, '.'], { stdio: 'inherit' });
  console.log(`[${name}] ${jar} (${human(fs.statSync(jar).size)})`);
  return jar;
};

const verifyApk = apk => {
  console.log('[verificação] conferindo o APK final…');
  const listing = execFileSync('jar', ['tf', apk], { encoding: 'utf8' })
    .split(/\r?\n/).filter(Boolean);
  const requiredEntries = [
    'AndroidManifest.xml',
    'assets/toolchain/exec-shim.so',
    'assets/toolchain/x86-exec-shim.so',
    'assets/toolchain/native.zip',
    'assets/toolchain/debug.keystore',
    'assets/toolchain/kotlin-compiler.zip',
    'assets/templates.zip',
    // Console Linux: executaveis do PRoot extraidos pra
    // nativeLibraryDir (W^X). Pequenos (~183 KB + ~2 KB);
    // a trava de .so pesada abaixo continua valendo pras
    // demais (clang/lld/aapt2 seguem fora do APK).
    'lib/arm64-v8a/libproot.so',
    'lib/arm64-v8a/libproot-loader.so',
  ];
  for (const entry of requiredEntries) {
    if (!listing.includes(entry)) {
      throw new Error(`APK sem a entrada obrigatória: ${entry}`);
    }
    console.log(`[verificação] ✓ entrada ${entry}`);
  }
  const heavyNative = listing.filter(name =>
    /^lib\/arm64-v8a\/(libLLVM|libclang|liblld|libaapt2)/.test(name));
  if (heavyNative.length) {
    throw new Error('APK ainda leva .so pesada no jniLibs: '
      + heavyNative.join(', '));
  }
  console.log('[verificação] ✓ sem clang/lld/aapt2 no APK (download no setup)');
  const heavyDex = ['Lorg/eclipse/jdt/internal/compiler/batch/Main;',
    'Lcom/android/apksig/ApkSigner;'];
  const dexEntries = listing.filter(name => /^classes\d*\.dex$/.test(name));
  if (!dexEntries.length) throw new Error('APK sem classes.dex');
  console.log(`[verificação] ✓ ${dexEntries.length} dex: ${dexEntries.join(', ')}`);

  const tmp = path.join(IDE, 'dist', '.verify');
  fs.rmSync(tmp, { recursive: true, force: true });
  fs.mkdirSync(tmp, { recursive: true });
  execFileSync('jar', ['xf', apk, ...dexEntries], { cwd: tmp, stdio: 'inherit' });
  const dexText = dexEntries
    .map(name => fs.readFileSync(path.join(tmp, name)).toString('latin1'))
    .join('\n');
  for (const className of heavyDex) {
    if (dexText.includes(className)) {
      throw new Error(`APK ainda leva no dex (download no setup): ${className}`);
    }
  }
  console.log('[verificação] ✓ sem ECJ/apksig no dex (download no setup)');
  const requiredClasses = [
    'Lrikka/shizuku/Shizuku;',
    'Lrikka/shizuku/ShizukuProvider;',
    'Lcom/android/tools/r8/D8;',
    'Lcom/opus/ui/theme/Theme;',
    'Lcom/opus/ui/icon/Icon;',
    'Lcom/caverock/androidsvg/SVG;',
    'Lcom/opus/ide/screens/editor/sora/EditorHost;',
    'Lio/github/rosemoe/sora/widget/CodeEditor;',
    'Lio/github/rosemoe/sora/langs/java/JavaLanguage;',
    'Landroidx/collection/MutableIntList;',
    'Lcom/opus/engine/BuildEngine;',
    'Lcom/opus/engine/ShizukuBridge;',
    'Lcom/jcraft/jsch/JSch;',
    'Lcloudfare/url/CloudflareTunnel;',
    'Lcom/opus/ide/core/MainActivity;',
    'Lopusx/lang/model/SourceVersion;',
    'Lopusx/lang/RuntimeVersion;',
    'Lopusx/jdk/Runtime;',
    'Lopusx/tools/JavaFileObject;',
    'Lopusx/annotation/processing/Processor;',
    'Lmoe/shizuku/server/IShizukuService;',
    'Lrikka/shizuku/ShizukuApiConstants;',
  ];
  for (const className of requiredClasses) {
    if (!dexText.includes(className)) {
      throw new Error(`APK sem a classe obrigatória no dex: ${className}`);
    }
    console.log(`[verificação] ✓ dex ${className}`);
  }
  fs.rmSync(tmp, { recursive: true, force: true });

  try {
    const badging = execFileSync('aapt', ['dump', 'badging', apk], { encoding: 'utf8' });
    const first = badging.split(/\r?\n/).slice(0, 3).join('\n');
    console.log(`[verificação] badging:\n${first}`);
  } catch {
    console.log('[verificação] aapt dump badging indisponível (ignorado)');
  }
  const verify = execFileSync('java', [
    '-cp', path.join(TOOLCHAIN, 'apksigner.jar'),
    'com.android.apksigner.ApkSignerTool', 'verify', '--verbose', apk,
  ], { encoding: 'utf8' });
  console.log(`[verificação] apksigner verify:\n${verify.trim()}`);
};

// exec-shim.so: compila da fonte (toolchain/exec-shim.c) com o
// clang do Termux; sem clang, mantém o .so já no asset.
// clang/lld/aapt2 + runtime NÃO vão no APK: a tela de setup
// baixa os pacotes aarch64 oficiais do Termux pra
// filesDir/toolchain/native-bin (NativeBin.java).
const stageExecShim = () => {
  const src = path.join(TOOLCHAIN, 'exec-shim.c');
  const dest = path.join(IDE, 'app', 'src', 'main', 'assets',
    'toolchain', 'exec-shim.so');
  try {
    execFileSync('clang', ['-shared', '-fPIC', '-O2', '-o', dest, src, '-ldl'],
      { stdio: 'inherit' });
    console.log(`[nativo] exec-shim.so compilado · ${human(fs.statSync(dest).size)}`);
  } catch {
    if (!fs.existsSync(dest)) throw new Error('exec-shim.so ausente e sem clang pra compilar');
    console.log('[nativo] exec-shim.so do asset (sem clang no Termux)');
  }
};

// Shim dentro do guest x86-64 (opus-x86-exec.so): preload
// amd64 que re-roteia filho x86 (make -> clang -> ld.lld)
// pro qemu, sem binfmt_misc. -nostdlib: simbolo resolve na
// libc do guest ao carregar; nao precisa de sysroot amd64
// na maquina de build.
const stageX86ExecShim = () => {
  const src = path.join(TOOLCHAIN, 'x86-exec-shim.c');
  const dest = path.join(IDE, 'app', 'src', 'main', 'assets',
    'toolchain', 'x86-exec-shim.so');
  try {
    execFileSync('clang', ['-target', 'x86_64-linux-gnu',
      '-shared', '-fPIC', '-O2', '-nostdlib', '-o', dest, src],
      { stdio: 'inherit' });
    console.log(`[nativo] x86-exec-shim.so compilado · ${human(fs.statSync(dest).size)}`);
  } catch {
    if (!fs.existsSync(dest)) throw new Error('x86-exec-shim.so ausente e sem clang pra compilar');
    console.log('[nativo] x86-exec-shim.so do asset (sem clang no Termux)');
  }
};

const main = async () => {
  if (process.argv.includes('--clean')) {
    for (const dir of ['ui-lib/build', 'engine-lib/build', 'app/build', 'dist']) {
      fs.rmSync(path.join(IDE, dir), { recursive: true, force: true });
    }
    console.log('build limpo (toolchain mantida)');
  }
  if (process.argv.includes('--clean-toolchain')) {
    fs.rmSync(TOOLCHAIN, { recursive: true, force: true });
    console.log('toolchain limpa');
  }

  const toolchain = await prepareToolchain();
  stageExecShim();
  stageX86ExecShim();
  buildLibrary('ui-lib', [toolchain.androidSvgJar]);
  buildLibrary('engine-lib',
    [toolchain.d8, toolchain.shizukuJar, toolchain.jschJar, toolchain.cloudflareJar,
     toolchain.shizukuProviderJar, toolchain.shizukuAidlJar,
     toolchain.shizukuSharedJar]);

  console.log('[app] compilando com o compiler do Opus…');
  const { done } = compile(path.join(IDE, 'app'), {
    onEvent: event => {
      if (event.kind === 'step:start') console.log(`[app] ${event.stepLabel}`);
      if (event.kind === 'error') console.error(`[app] ERRO: ${event.error.message}`);
    },
  });
  const { apk } = await done;

  const dist = path.join(IDE, 'dist');
  fs.mkdirSync(dist, { recursive: true });
  const out = path.join(dist, 'OpusIDE.apk');
  fs.copyFileSync(apk, out);

  verifyApk(out);

  try {
    const download = '/storage/emulated/0/Download/OpusIDE.apk';
    fs.copyFileSync(out, download);
    console.log(`[dist] cópia em ${download}`);
  } catch {
    console.log('[dist] sem acesso a Download (ignorado)');
  }
  console.log(`\nAPK pronto: ${out} (${human(fs.statSync(out).size)})`);
  console.log('Instale esse APK no aparelho para abrir a Opus IDE.');
};

main().catch(err => {
  console.error(`\nFalha no build: ${err.message}`);
  if (err.cause) console.error(err.cause.message || err.cause);
  process.exit(1);
});
