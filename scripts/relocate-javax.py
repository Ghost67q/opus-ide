#!/usr/bin/env python3
"""Reloca javax.lang.model/tools/annotation.processing para opusx.*.

O runtime do Android tem esses pacotes no bootclasspath como API
oculta: mesmo com as classes dexadas no APK, a resolução cai na
classe oculta do sistema e falha com
"Failed resolution of: Ljavax/lang/model/SourceVersion;".

A troca javax -> opusx tem o mesmo tamanho, então dá para reescrever
os bytes das classes sem mexer nos offsets do constant pool.

Uso:
  relocate-javax.py <jar-origem> <jar-destino> [--rename-entries]
"""
import sys
import zipfile

REPLACEMENTS = [
    # java.lang.Runtime.Version não existe no Android (nem no 15):
    # o ECJ (Parser) chama Runtime$Version.parse/compareTo e o
    # SourceVersion chama Runtime.version().feature(). Nomes do
    # mesmo tamanho apontam para os substitutos opusx.* da
    # engine-lib (RuntimeVersion + opusx.jdk.Runtime).
    (b"java/lang/Runtime$Version", b"opusx/lang/RuntimeVersion"),
    (b"java.lang.Runtime$Version", b"opusx.lang.RuntimeVersion"),
    (b"javax/lang/model", b"opusx/lang/model"),
    (b"javax/tools", b"opusx/tools"),
    (b"javax/annotation/processing", b"opusx/annotation/processing"),
    (b"javax.lang.model", b"opusx.lang.model"),
    (b"javax.tools", b"opusx.tools"),
    (b"javax.annotation.processing", b"opusx.annotation.processing"),
]


def relocate(data, entry_name=""):
    for old, new in REPLACEMENTS:
        assert len(old) == len(new), (old, new)
        data = data.replace(old, new)
    # Runtime.version() -> opusx.jdk.Runtime.version(): só no
    # SourceVersion, onde java/lang/Runtime só é usado para isso
    # (trocar em todo lugar quebraria getRuntime/exec do ECJ).
    if entry_name.endswith("lang/model/SourceVersion.class"):
        old, new = b"java/lang/Runtime", b"opusx/jdk/Runtime"
        assert len(old) == len(new)
        data = data.replace(old, new)
    return data



def patch_jrt(data):
    """JRTUtil.getJrtFileSystem(Path) -> provider jrt da IDE.

    O ECJ pede FileSystems.newFileSystem("jrt:/", ...) e o
    Android nao tem esse provedor nem carrega provider do
    app via META-INF/services. O metodo vira uma chamada
    para opusx.nio.JrtFileSystemProvider.emptyFileSystem()
    (zip vazio com /modules): nenhum modulo do sistema,
    classes vem do bootclasspath android.jar.
    """
    import struct
    assert data[:4] == b"\xca\xfe\xba\xbe"
    pos = 8
    cp_count = struct.unpack(">H", data[pos:pos + 2])[0]
    pos += 2
    utf8 = {}
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            length = struct.unpack(">H", data[pos:pos + 2])[0]
            utf8[i] = data[pos + 2:pos + 2 + length]
            pos += 2 + length
        elif tag in (7, 8, 16, 19, 20):
            pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            pos += 4
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag == 15:
            pos += 3
        else:
            raise ValueError("tag CP desconhecida: %d" % tag)
        i += 1
    cp_end = pos
    # Novas entradas no fim do constant pool.
    def u1(v):
        return struct.pack(">B", v)
    def u2(v):
        return struct.pack(">H", v)
    def utf8_entry(text):
        raw = text.encode()
        return u1(1) + u2(len(raw)) + raw
    base = cp_count
    extra = b"".join([
        utf8_entry("opusx/nio/JrtFileSystemProvider"),
        u1(7) + u2(base),
        utf8_entry("emptyFileSystem"),
        utf8_entry("()Ljava/nio/file/FileSystem;"),
        u1(12) + u2(base + 2) + u2(base + 3),
        u1(10) + u2(base + 1) + u2(base + 4),
    ])
    methodref = base + 5
    data = (data[:8] + u2(cp_count + 6) + data[10:cp_end]
            + extra + data[cp_end:])
    pos = cp_end + len(extra)
    # access, this, super, interfaces, fields
    pos += 6
    interfaces = struct.unpack(">H", data[pos:pos + 2])[0]
    pos += 2 + 2 * interfaces
    fields = struct.unpack(">H", data[pos:pos + 2])[0]
    pos += 2
    for _ in range(fields):
        pos += 6
        attrs = struct.unpack(">H", data[pos:pos + 2])[0]
        pos += 2
        for _ in range(attrs):
            length = struct.unpack(">I", data[pos + 2:pos + 6])[0]
            pos += 6 + length
    methods = struct.unpack(">H", data[pos:pos + 2])[0]
    pos += 2
    out = bytearray(data[:pos])
    patched = 0
    for _ in range(methods):
        start = pos
        name = utf8.get(struct.unpack(">H", data[pos + 2:pos + 4])[0])
        desc = utf8.get(struct.unpack(">H", data[pos + 4:pos + 6])[0])
        attrs = struct.unpack(">H", data[pos + 6:pos + 8])[0]
        pos += 8
        attr_blobs = []
        for _ in range(attrs):
            length = struct.unpack(">I", data[pos + 2:pos + 6])[0]
            attr_blobs.append(data[pos:pos + 6 + length])
            pos += 6 + length
        if name == b"getJrtFileSystem" and \
                desc == b"(Ljava/nio/file/Path;)Ljava/nio/file/FileSystem;":
            code_attr = None
            for blob in attr_blobs:
                attr_name = utf8.get(struct.unpack(">H", blob[0:2])[0])
                if attr_name == b"Code":
                    code_attr = blob
            assert code_attr is not None
            code = bytes([0xb8, methodref >> 8, methodref & 0xff, 0xb0])
            body = (u2(1) + u2(1) + struct.pack(">I", len(code))
                    + code + u2(0) + u2(0))
            new_code = code_attr[:2] + struct.pack(">I", len(body)) + body
            kept = [new_code if blob is code_attr else blob
                    for blob in attr_blobs]
            out += data[start:start + 8] + b"".join(kept)
            patched += 1
        else:
            out += data[start:pos]
    out += data[pos:]
    assert patched == 1, patched
    return bytes(out)

def main():
    src, dst = sys.argv[1], sys.argv[2]
    rename = "--rename-entries" in sys.argv
    changed = 0
    with zipfile.ZipFile(src) as zin, \
            zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            name = info.filename
            if rename and name.startswith("javax/"):
                name = "opusx/" + name[len("javax/"):]
            if name.endswith(".class"):
                new_data = relocate(data, info.filename)
                if info.filename.endswith(
                        "compiler/util/JRTUtil.class"):
                    new_data = patch_jrt(new_data)
                if new_data != data:
                    changed += 1
                data = new_data
            out_info = zipfile.ZipInfo(name, date_time=info.date_time)
            out_info.compress_type = zipfile.ZIP_DEFLATED
            out_info.external_attr = info.external_attr
            zout.writestr(out_info, data)
    print(f"{dst}: {changed} classe(s) relocada(s) javax -> opusx")


if __name__ == "__main__":
    main()
