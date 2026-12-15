"""arena.py: leva o seu Jogador do livro 3 para jogar baralho na Arena.

Uso:
    python3 adapters/python/arena.py APELIDO SENHA MODO [--jogador modulo:Classe | --sorteio]

MODO é um destes:
    computador VARIANTE        uma partida contra o computador da Arena
    fila VARIANTE              espera um adversário na fila
    desafiar OUTRO VARIANTE    desafia outro jogador pelo apelido
    partida ID                 entra numa partida que já existe

VARIANTE é vinte-e-um, paciencia, burro, cacheta, escopa, buraco, truco ou poquer.
Sem --jogador nem --sorteio, você escolhe a jogada pelo teclado.
O endereço vem de ARENA_URL (padrão http://localhost:8080).

No baralho as cartas escondidas ficam com a Arena: ela embaralha, dá as cartas e julga.
Por isso o adaptador não usa o seu Motor; ele pega a visão e as jogadas legais na Arena,
traduz para o contrato do livro 3 e pergunta ao seu Jogador o que fazer.
Só usa a biblioteca padrão do Python.
"""
from __future__ import annotations

import importlib
import json
import os
import random
import sys
import urllib.error
import urllib.request
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
for pasta in ("contracts", "student-engine"):
    sys.path.insert(0, str(RAIZ / pasta))

from contrato import Carta, Jogada, Naipe, Visao  # noqa: E402

# ---------------------------------------------------------------- cartas e montes

VALOR_PARA_TEXTO = {1: "A", 11: "J", 12: "Q", 13: "K"}
TEXTO_PARA_VALOR = {texto: numero for numero, texto in VALOR_PARA_TEXTO.items()}
NAIPE_PARA_NOME = {Naipe.PAUS: "paus", Naipe.COPAS: "copas", Naipe.ESPADAS: "espadas", Naipe.OUROS: "ouros"}
NOME_PARA_NAIPE = {nome: naipe for naipe, nome in NAIPE_PARA_NOME.items()}


def carta_de_json(c: dict | None) -> Carta | None:
    """{"valor": 7, "naipe": "copas"} vira Carta("7", COPAS); null (carta virada) vira None."""
    if c is None:
        return None
    if c.get("coringa"):
        return Carta("*")
    valor = c["valor"]
    return Carta(VALOR_PARA_TEXTO.get(valor, str(valor)), NOME_PARA_NAIPE[c["naipe"]])


def carta_para_json(c: Carta) -> dict:
    if c.valor == "*":
        return {"coringa": True}
    return {"valor": TEXTO_PARA_VALOR.get(c.valor) or int(c.valor), "naipe": NAIPE_PARA_NOME[c.naipe]}


def monte_do_livro(nome: str) -> str:
    """A Arena escreve "fundacao-copas"; o livro 3 escreve "fundacao-♥"."""
    partes = nome.split("-")
    return "-".join(NOME_PARA_NAIPE[p].value if p in NOME_PARA_NAIPE else p for p in partes)


def monte_da_arena(nome: str) -> str:
    for naipe, palavra in NAIPE_PARA_NOME.items():
        nome = nome.replace(naipe.value, palavra)
    return nome


def jogada_de_json(j: dict, jogador: int) -> Jogada:
    return Jogada(jogador, j["tipo"], tuple(carta_de_json(c) for c in j.get("cartas", [])),
                  monte_do_livro(j.get("origem", "")), monte_do_livro(j.get("destino", "")), j.get("valor", 0))


def jogada_para_json(j: Jogada) -> dict:
    saida: dict = {"jogo": "baralho", "tipo": j.tipo}
    if j.cartas:
        saida["cartas"] = [carta_para_json(c) for c in j.cartas]
    if j.origem:
        saida["origem"] = monte_da_arena(j.origem)
    if j.destino:
        saida["destino"] = monte_da_arena(j.destino)
    if j.valor:
        saida["valor"] = j.valor
    return saida


def visao_de_json(e: dict) -> Visao:
    """O EstadoBaralho da Arena é a Visao do livro 3, com outros nomes."""
    return Visao(
        jogador=e["jogador"],
        vez=e["vez"],
        mao=tuple(carta_de_json(c) for c in e["mao"]),
        cartas_dos_outros={int(k): v for k, v in e["cartasDosOutros"].items()},
        mesa={monte_do_livro(k): tuple(carta_de_json(c) for c in v) for k, v in e["mesa"].items()},
        placar={int(k): v for k, v in e["placar"].items()},
        extras=dict(e.get("extras", {})),
    )


# ---------------------------------------------------------------- conversa com a Arena

class Recusa(Exception):
    def __init__(self, status: int, corpo: dict) -> None:
        super().__init__(corpo.get("detail") or corpo.get("title") or f"HTTP {status}")
        self.status, self.corpo = status, corpo


class Arena:
    def __init__(self, url: str) -> None:
        self.url, self.token = url.rstrip("/"), None

    def pedir(self, metodo: str, caminho: str, corpo: dict | None = None):
        dados = None if corpo is None else json.dumps(corpo).encode()
        pedido = urllib.request.Request(self.url + caminho, data=dados, method=metodo)
        pedido.add_header("Accept", "application/json")
        if dados is not None:
            pedido.add_header("Content-Type", "application/json")
        if self.token:
            pedido.add_header("Authorization", "Bearer " + self.token)
        try:
            with urllib.request.urlopen(pedido, timeout=60) as r:
                texto = r.read().decode()
                return json.loads(texto) if texto.strip() else None
        except urllib.error.HTTPError as e:
            texto = e.read().decode()
            try:
                corpo_erro = json.loads(texto)
            except ValueError:
                corpo_erro = {"detail": texto}
            raise Recusa(e.code, corpo_erro) from None
        except urllib.error.URLError as e:
            raise SystemExit(f"Não consegui falar com a Arena em {self.url}: {e.reason}") from None


# ---------------------------------------------------------------- quem escolhe

def carregar_jogador(nome: str):
    modulo, _, classe = nome.partition(":")
    return getattr(importlib.import_module(modulo), classe)()


def perguntar(visao: Visao, jogadas: list[Jogada]) -> Jogada | None:
    print("\nSua mão:", "  ".join(map(str, visao.mao)) or "(vazia)")
    for monte, cartas in visao.mesa.items():
        print(f"  {monte}:", "  ".join("##" if c is None else str(c) for c in cartas) or "(vazio)")
    for i, j in enumerate(jogadas, 1):
        print(f"  {i}. {j}")
    while True:
        texto = input("Número da jogada (ou 'desisto'): ").strip()
        if texto == "desisto":
            return None
        if texto.isdigit() and 1 <= int(texto) <= len(jogadas):
            return jogadas[int(texto) - 1]
        print("Escolha um dos números da lista.")


# ---------------------------------------------------------------- a partida

def esperar_na_fila(arena: Arena, variante: str) -> str:
    depois = arena.pedir("POST", "/api/v1/fila", {"jogo": "baralho", "variante": variante})["ultimoEvento"]
    print("Na fila. Esperando adversários...")
    while True:
        for e in arena.pedir("GET", f"/api/v1/fila/eventos?depois={depois}"):
            depois = e["numero"]
            if e["tipo"] == "partida-criada":
                return e["partida"]


def jogar(args: list[str]) -> None:
    opcoes = [a for a in args if a.startswith("--")]
    escolha = None
    if "--jogador" in args:
        escolha = carregar_jogador(args[args.index("--jogador") + 1])
        args = [a for a in args if a != args[args.index("--jogador") + 1]]
    args = [a for a in args if not a.startswith("--")]
    sorteio = "--sorteio" in opcoes
    if len(args) < 4:
        raise SystemExit(__doc__)
    apelido, senha, modo = args[0], args[1], args[2]

    arena = Arena(os.environ.get("ARENA_URL", "http://localhost:8080"))
    arena.token = arena.pedir("POST", "/api/v1/sessoes", {"apelido": apelido, "senha": senha})["token"]
    print(f"Entrou na Arena como {apelido}.")

    if modo == "computador":
        id_ = arena.pedir("POST", "/api/v1/partidas", {"jogo": "baralho", "variante": args[3]})["id"]
    elif modo == "desafiar":
        id_ = arena.pedir("POST", "/api/v1/partidas",
                          {"jogo": "baralho", "variante": args[4], "adversarios": [args[3]]})["id"]
    elif modo == "fila":
        id_ = esperar_na_fila(arena, args[3])
    elif modo == "partida":
        id_ = args[3]
    else:
        raise SystemExit(f"Modo desconhecido: {modo}")
    print("Partida", id_)

    sorte = random.Random()
    while True:
        partida = arena.pedir("GET", f"/api/v1/partidas/{id_}")
        eu = partida.get("meuAssento")
        if eu is None:
            raise SystemExit("Você não joga esta partida.")
        situacao = partida["situacao"]
        if situacao["terminou"]:
            vencedores = situacao.get("vencedores", [])
            placar = situacao.get("placar", {})
            fim = "empate" if not vencedores else "você venceu" if eu in vencedores else "você perdeu"
            print(f"Fim: {fim} ({situacao.get('motivo', 'regras')}). Placar: {placar}")
            return
        visao = visao_de_json(partida["estado"])
        if visao.vez == eu:
            legais = [jogada_de_json(j, eu) for j in arena.pedir("GET", f"/api/v1/partidas/{id_}/lances-legais")]
            jogada = (escolha.escolher(visao, list(legais)) if escolha
                      else sorte.choice(legais) if sorteio else perguntar(visao, legais))
            if jogada is None:
                arena.pedir("POST", f"/api/v1/partidas/{id_}/abandono")
                print("Você abandonou a partida.")
                return
            if jogada not in legais:
                raise SystemExit(f"O seu Jogador escolheu {jogada}, que não está entre as jogadas legais.")
            try:
                arena.pedir("POST", f"/api/v1/partidas/{id_}/lances",
                            {"numero": partida["numero"] + 1, "lance": jogada_para_json(jogada)})
            except Recusa as r:
                if r.status == 409:      # a vez mudou enquanto você pensava (o relógio, por exemplo)
                    continue
                raise
            print(f"Você jogou {jogada}.")
            continue
        for e in arena.pedir("GET", f"/api/v1/partidas/{id_}/eventos?depois={partida['ultimoEvento']}"):
            if e["tipo"] == "lance" and e["lance"]["assento"] != eu:
                print(f"O jogador {e['lance']['assento']} jogou {e['lance']['lance'].get('texto', '')}.")
            elif e["tipo"] == "empate-proposto":
                print("Um adversário propôs empate.")


def main() -> None:
    try:
        jogar(sys.argv[1:])
    except Recusa as r:
        raise SystemExit(f"A Arena recusou: {r}") from None


if __name__ == "__main__":
    main()
