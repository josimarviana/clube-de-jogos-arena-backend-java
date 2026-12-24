"""Confere o contrato: o OpenAPI abre, as referências existem e cada exemplo obedece ao schema.

Uso: pip install pyyaml jsonschema && python tests/contrato/confere.py
"""
import json
import re
import sys
from pathlib import Path

import yaml
from jsonschema import Draft202012Validator

PASTA = Path(__file__).resolve().parents[2] / "contracts"
api = yaml.safe_load((PASTA / "openapi.yaml").read_text(encoding="utf-8"))
schema = json.loads((PASTA / "arena.schema.json").read_text(encoding="utf-8"))
erros = []


def existe(ref):
    arquivo, _, caminho = ref.partition("#")
    no = schema if arquivo else api
    for parte in caminho.strip("/").split("/"):
        if not isinstance(no, dict) or parte not in no:
            return False
        no = no[parte]
    return True


def refs(no):
    if isinstance(no, dict):
        for chave, valor in no.items():
            if chave == "$ref" and isinstance(valor, str):
                yield valor
            else:
                yield from refs(valor)
    elif isinstance(no, list):
        for item in no:
            yield from refs(item)


for ref in sorted(set(refs(api))):
    if not existe(ref):
        erros.append(f"openapi.yaml: a referência {ref} não existe")

versao = api["info"]["version"]
if f"**{versao}**" not in (PASTA / "README.md").read_text(encoding="utf-8"):
    erros.append(f"README.md: falta a versão {versao} na lista")

Draft202012Validator.check_schema(schema)
# O nome do arquivo começa pelo tipo no schema: LanceDamas-01-simples.json é um LanceDamas.
exemplos = sorted((PASTA / "exemplos").glob("*.json"))
for arquivo in exemplos:
    tipo = arquivo.name.split("-")[0]
    regra = {"$schema": schema["$schema"], "$defs": schema["$defs"], "$ref": f"#/$defs/{tipo}"}
    for erro in Draft202012Validator(regra).iter_errors(json.loads(arquivo.read_text(encoding="utf-8"))):
        erros.append(f"{arquivo.name}: {erro.message}")

print(f"contrato {versao}: {len(api['paths'])} rotas, {len(exemplos)} exemplos, {len(erros)} erro(s)")
print("\n".join(erros))
sys.exit(1 if erros else 0)
