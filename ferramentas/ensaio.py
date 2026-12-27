"""ensaio.py: o ensaio geral do torneio entre escolas, com robôs (cap. 32).

Uso:
    ARENA_SENHA=... python3 ferramentas/ensaio.py ADMIN [--url URL] [--semente N] [--lances N] [--dos-seus-jeitos]

ADMIN é um apelido que está em arena.admins; a senha dele vem de ARENA_SENHA, nunca da linha de comando.
O ensaio cadastra 41 robôs (10 por escola e um sem escola), abre três torneios, joga lances sorteados até o fim
e mostra a soma por escola de cada um. Só usa o contrato e a biblioteca padrão do Python.

    --lances N            depois de N lances, quem tem a vez abandona (padrão: 60)
    --dos-seus-jeitos     parte dos robôs digita o nome da escola de outro jeito

RODE NUMA ARENA DE TESTE. Ele cria contas e partidas de mentira, que ficam no banco.
Se a Arena cair no meio, ele espera e tenta de novo: é assim que se ensaia uma queda.
"""
import argparse
import json
import os
import random
import secrets
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone

ESCOLAS = ["Instituto Buriti Dourado", "Escola Vizinha", "Escola Rio Bom", "Escola Sertão das Veredas"]
PROVAS = [  # jogo, variante, formato, rodadas, robôs por escola, robôs sem escola
    ("damas", None, "suico", 6, 6, 0),
    ("xadrez", None, "eliminatorio", None, 2, 0),
    ("baralho", "escopa", "suico", 4, 2, 1),
]
paradas = []        # (quando a Arena parou de responder, por quantos segundos)


class Conta:
    def __init__(self, url, apelido, senha=None, escola=None):
        self.url, self.apelido, self.token = url + "/api/v1", apelido, None
        self.senha = senha or secrets.token_urlsafe(12)
        self.escola = escola

    def pedir(self, metodo, caminho, corpo=None):
        """Um pedido. Sem resposta, espera um segundo e pergunta de novo, por até cinco minutos."""
        dados = None if corpo is None else json.dumps(corpo).encode()
        cabecalhos = {"Content-Type": "application/json"}
        if self.token:
            cabecalhos["Authorization"] = "Bearer " + self.token
        inicio = time.time()
        while True:
            pedido = urllib.request.Request(self.url + caminho, dados, cabecalhos, method=metodo)
            try:
                with urllib.request.urlopen(pedido, timeout=60) as r:
                    texto = r.read()
                    status = r.status
                break
            except urllib.error.HTTPError as e:
                texto, status = e.read(), e.code
                if status < 500:
                    break
            except OSError:
                pass
            if time.time() - inicio > 300:
                sys.exit("a Arena não respondeu por cinco minutos")
            time.sleep(1)
        if time.time() - inicio > 2:
            paradas.append((inicio, time.time() - inicio))
        return status, json.loads(texto) if texto else None

    def entrar(self, cadastrar=True):
        if cadastrar:
            ficha = {"apelido": self.apelido, "email": self.apelido + "@clube.test", "senha": self.senha}
            if self.escola:
                ficha["escola"] = self.escola
            exigir(self.pedir("POST", "/jogadores", ficha), 201)
        self.token = exigir(self.pedir("POST", "/sessoes", {"apelido": self.apelido, "senha": self.senha}), 200, 201)["token"]
        return self


def exigir(resposta, *aceitos):
    status, corpo = resposta
    if status not in aceitos:
        sys.exit(f"a Arena respondeu {status}: {corpo}")
    return corpo


def de_outro_jeito(nome, i):
    return [nome, nome.lower(), nome.upper(), "  " + nome.replace(" ", "  ")][i % 4]


def jogar(partida, robos, limite, sorte):
    """Joga uma partida até o fim, cada robô na sua vez."""
    olha = next(iter(robos.values()))
    while True:
        p = exigir(olha.pedir("GET", "/partidas/" + partida), 200)
        if p["situacao"]["terminou"]:
            return
        robo = robos[p["assentos"][p["estado"]["vez"]]["apelido"]]
        if p["numero"] >= limite:
            exigir(robo.pedir("POST", f"/partidas/{partida}/abandono"), 200, 409)
            continue
        legais = exigir(robo.pedir("GET", f"/partidas/{partida}/lances-legais"), 200, 409)
        if isinstance(legais, list) and legais:
            # 409: a Arena caiu depois de guardar e antes de responder; o lance já está lá
            exigir(robo.pedir("POST", f"/partidas/{partida}/lances",
                              {"numero": p["numero"] + 1, "lance": sorte.choice(legais)}), 200, 201, 409)


def main():
    a = argparse.ArgumentParser(description="Ensaio geral do torneio entre escolas, com robôs.")
    a.add_argument("admin")
    a.add_argument("--url", default=os.environ.get("ARENA_URL", "http://localhost:8080"))
    a.add_argument("--semente", type=int, default=32)
    a.add_argument("--lances", type=int, default=60)
    a.add_argument("--dos-seus-jeitos", action="store_true")
    o = a.parse_args()
    if "ARENA_SENHA" not in os.environ:
        sys.exit("ponha a senha de " + o.admin + " em ARENA_SENHA")
    admin = Conta(o.url.rstrip("/"), o.admin, os.environ["ARENA_SENHA"]).entrar(cadastrar=False)
    marca = secrets.token_hex(2)
    inicio = datetime.now(timezone.utc) + timedelta(seconds=30)

    torneios, robos = [], {}
    for jogo, variante, formato, rodadas, por_escola, avulsos in PROVAS:
        pedido = {"nome": "Ensaio: " + (variante or jogo), "jogo": jogo, "formato": formato,
                  "inicio": inicio.strftime("%Y-%m-%dT%H:%M:%SZ")}
        if variante:
            pedido["variante"] = variante
        if rodadas:
            pedido["rodadas"] = rodadas
        t = exigir(admin.pedir("POST", "/torneios", pedido), 201)["id"]
        torneios.append(t)
        for i in range(por_escola):
            for escola in ESCOLAS:
                nome = de_outro_jeito(escola, i) if o.dos_seus_jeitos else escola
                robo = Conta(admin.url[:-7], f"{jogo[:2]}{len(robos)}_{marca}", escola=nome)
                robos[robo.apelido] = (robo, t)
        for _ in range(avulsos):
            robo = Conta(admin.url[:-7], f"av{len(robos)}_{marca}")
            robos[robo.apelido] = (robo, t)

    def chegar(par):
        robo, t = par
        exigir(robo.entrar().pedir("POST", f"/torneios/{t}/inscricoes"), 201)

    with ThreadPoolExecutor(4) as fila:
        list(fila.map(chegar, robos.values()))
    contas = {nome: robo for nome, (robo, _) in robos.items()}
    print(f"{len(contas)} robôs inscritos; os torneios começam às {inicio.astimezone():%H:%M:%S}", flush=True)

    comeco, jogadas, sorte = time.time(), set(), random.Random(o.semente)
    abertos = list(torneios)
    with ThreadPoolExecutor(8) as mesas:
        while abertos:
            for t in list(abertos):
                rodadas = exigir(admin.pedir("GET", f"/torneios/{t}/rodadas"), 200)
                novas = [p["id"] for r in rodadas for p in r["partidas"] if p["id"] not in jogadas]
                if novas:
                    jogadas.update(novas)
                    list(mesas.map(lambda p: jogar(p, contas, o.lances, sorte), novas))
                d = exigir(admin.pedir("GET", "/torneios/" + t), 200)
                if d["estado"] in ("encerrado", "cancelado"):
                    abertos.remove(t)
                    print(f"\n{d['nome']}: {d['estado']}, {len(rodadas)} rodadas; campeão {d.get('campeao')}")
                    for e in d["escolas"]:
                        print(f"  {e['posicao']}º {e['escola']}: {e['pontos']:g} ({e['jogadores']} jogadores)")
            time.sleep(0.3)
    print(f"\n{len(jogadas)} partidas em {time.time() - comeco:.0f} s")
    if paradas:
        maior = max(paradas, key=lambda p: p[1])
        print(f"a Arena ficou sem responder por até {maior[1]:.0f} s, e o torneio chegou ao fim")
    print("relatório: python3 ferramentas/relatorio.py " + " ".join(torneios))


if __name__ == "__main__":
    main()
