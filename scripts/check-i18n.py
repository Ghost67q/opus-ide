#!/usr/bin/env python3
# Paridade i18n pt-BR x en da Opus IDE.
# Uso: python3 scripts/check-i18n.py   (na raiz ~/opus/ide)
# Sai 1 se faltar chave num idioma ou chave usada no codigo
# nao existir nos assets. Orfas so sao reportadas.
import json, pathlib, re, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets/i18n"
SOURCES = ["app/src", "ui-lib/src", "engine-lib/src"]
KEY = re.compile(r'"(s(?:\d+|_[a-z0-9_]+))"')

def load(name):
    data = json.loads((ASSETS / name).read_text(encoding="utf-8"))
    return data["strings"]

def main():
    pt, en = load("pt-BR.json"), load("en.json")
    used = {}
    for src in SOURCES:
        for path in (ROOT / src).rglob("*.java"):
            text = path.read_text(encoding="utf-8", errors="ignore")
            for key in KEY.findall(text):
                # so conta se a chave aparece perto de I18n.t(
                used.setdefault(key, set()).add(str(path.relative_to(ROOT)))
    # restringe "usada" a arquivos que chamam I18n.t/EngineTexts.t
    def calls_i18n(f):
        t = (ROOT / f).read_text(encoding="utf-8", errors="ignore")
        return "I18n.t(" in t or "EngineTexts.t(" in t
    used = {k: v for k, v in used.items()
            if any(calls_i18n(f) for f in v)}
    only_pt = sorted(set(pt) - set(en))
    only_en = sorted(set(en) - set(pt))
    used_missing_pt = sorted(set(used) - set(pt))
    used_missing_en = sorted(set(used) - set(en))
    orphans = sorted(set(pt) - set(used))
    empty_mismatch = sorted(k for k in set(pt) & set(en)
                            if (pt[k] == "") != (en[k] == ""))
    print(f"pt-BR: {len(pt)} chaves | en: {len(en)} chaves | "
          f"usadas no codigo: {len(used)}")
    print(f"so no pt-BR: {len(only_pt)} {only_pt}")
    print(f"so no en: {len(only_en)} {only_en}")
    print(f"usadas sem pt-BR: {len(used_missing_pt)} {used_missing_pt}")
    print(f"usadas sem en: {len(used_missing_en)} {used_missing_en}")
    print(f"vazio num idioma so: {len(empty_mismatch)} {empty_mismatch}")
    print(f"orfas (nos assets, sem uso literal): {len(orphans)} {orphans}")
    bad = only_pt or only_en or used_missing_pt or used_missing_en \
        or empty_mismatch
    print("PARIDADE OK" if not bad else "PARIDADE QUEBRADA")
    return 1 if bad else 0

if __name__ == "__main__":
    sys.exit(main())

