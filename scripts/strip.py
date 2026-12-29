import zipfile
src=zipfile.ZipFile("kotlin-compiler-embeddable.jar")
skip=("org/jetbrains/kotlin/ir/backend/js/","org/jetbrains/kotlin/serialization/js/",
"org/jetbrains/kotlin/backend/js/","org/jetbrains/kotlin/js/",
"org/jetbrains/kotlin/daemon/","org/jetbrains/kotlin/cli/js/",
"org/jetbrains/kotlin/cli/common/repl/","org/jetbrains/kotlin/scripting/",
"org/jetbrains/kotlin/org/jline/","org/jetbrains/kotlin/wasm/",
"org/jetbrains/kotlin/ir/backend/wasm/","org/jetbrains/kotlin/native/",
"org/jetbrains/kotlin/cli/native/","org/jetbrains/kotlin/konan/")
out=zipfile.ZipFile("kotlin-stripped.jar","w",zipfile.ZIP_DEFLATED)
kept=removed=0
for item in src.infolist():
    if item.filename.startswith(skip):
        removed+=1
        continue
    out.writestr(item, src.read(item.filename))
    kept+=1
out.close()
print("kept",kept,"removed",removed)
