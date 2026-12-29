import zipfile,os
dex=zipfile.ZipFile("d8-out.zip")
out=zipfile.ZipFile("../toolchain/kotlin-compiler.zip","w",zipfile.ZIP_DEFLATED)
written=set()
def put(name,data):
    if name in written:
        return False
    written.add(name)
    out.writestr(name,data)
    return True
for item in dex.infolist():
    put(item.filename, dex.read(item.filename))
# Runtime do proprio compilador: stdlib + reflect (+annotations
# se presente), dexificados como dexes adicionais do modulo.
next_dex=len(dex.infolist())+1
for extra in ("stdlib-dex.zip","reflect-dex.zip","annotations-dex.zip","trove-dex.zip","stubs-dex.zip"):
    if not os.path.exists(extra):
        continue
    z=zipfile.ZipFile(extra)
    for item in z.infolist():
        put("classes%d.dex" % next_dex, z.read(item.filename))
        next_dex+=1
resources=0
for name in ("kotlin-stripped.jar","kotlin-stdlib-2.1.0.jar",
             "kotlin-reflect-2.1.0.jar","annotations.jar","trove4j.jar"):
    if not os.path.exists(name):
        continue
    jar=zipfile.ZipFile(name)
    for item in jar.infolist():
        entry=item.filename
        if entry.endswith(".class") or entry.endswith("/"):
            continue
        if entry.startswith("META-INF/") and (entry.endswith((".SF",".RSA",".DSA")) or entry=="META-INF/MANIFEST.MF"):
            continue
        if put(entry, jar.read(entry)):
            resources+=1
out.close()
print("dexes",next_dex-1,"resources",resources,"entries",len(written))
