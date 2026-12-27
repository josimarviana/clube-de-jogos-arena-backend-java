"""relatorio.py: escreve a primeira metade do relatório do torneio (cap. 32).

Uso:
    python3 ferramentas/relatorio.py TORNEIO [TORNEIO ...] [--url URL] > relatorio.md

Lê os torneios pelas rotas abertas do contrato, sem senha, e escreve em Markdown: os campeões, a soma por escola e
a taça pela colocação (com quatro escolas, 4 pontos para a primeira de cada jogo, 3 para a segunda...).
A outra metade é sua: o que aconteceu, por quê, e o que muda. Só usa a biblioteca padrão do Python.
"""
import argparse
import json
import os
import urllib.request


def ler(url, caminho):
    with urllib.request.urlopen(url.rstrip("/") + "/api/v1" + caminho, timeout=30) as r:
        return json.load(r)


def taca(torneios):
    """Cada jogo pesa igual: vale a colocação da escola nele. Empate na posição dá os mesmos pontos às duas."""
    escolas = {e["escola"] for t in torneios for e in t["escolas"]}
    pontos = dict.fromkeys(escolas, 0)
    for t in torneios:
        for e in t["escolas"]:
            pontos[e["escola"]] += len(escolas) + 1 - e["posicao"]
    return sorted(pontos.items(), key=lambda par: (-par[1], par[0]))


def relatorio(torneios, partidas):
    linhas = ["# Relatório do torneio", "", "## O que foi jogado", "",
              "| Jogo | Formato | Inscritos | Rodadas | Partidas | Campeão |", "|---|---|---|---|---|---|"]
    for t, n in zip(torneios, partidas):
        linhas.append(f"| {t['variante'] if t['jogo'] == 'baralho' else t['jogo']} | {t['formato']} | {t['inscritos']} | {t['rodadaAtual']} | {n} "
                      f"| {t.get('campeao', 'ainda não há')} |")
    for t in torneios:
        linhas += ["", f"## {t['nome']}: por escola", "", "| Posição | Escola | Pontos | Pessoas |", "|---|---|---|---|"]
        linhas += [f"| {e['posicao']} | {e['escola']} | {e['pontos']:g} | {e['jogadores']} |" for e in t["escolas"]]
    linhas += ["", "## A taça, pela colocação em cada jogo", "", "| Escola | Pontos |", "|---|---|"]
    linhas += [f"| {escola} | {p} |" for escola, p in taca(torneios)]
    for titulo, pergunta in [("O que aconteceu", "Em ordem, com a hora. Só fatos, sem nome de quem errou."),
                             ("Quem sentiu", "Quantas pessoas, e por quanto tempo?"),
                             ("Por quê", "Pergunte por quê até chegar a algo que dê para mudar."),
                             ("O que funcionou", "O que evitou que fosse pior?"),
                             ("O que muda", "Uma linha por tarefa, com quem faz e até quando.")]:
        linhas += ["", "## " + titulo, "", f"_{pergunta}_"]
    return "\n".join(linhas) + "\n"


def main():
    a = argparse.ArgumentParser(description="A primeira metade do relatório do torneio, em Markdown.")
    a.add_argument("torneio", nargs="+")
    a.add_argument("--url", default=os.environ.get("ARENA_URL", "http://localhost:8080"))
    o = a.parse_args()
    torneios = [ler(o.url, "/torneios/" + t) for t in o.torneio]
    partidas = [sum(len(r["partidas"]) for r in ler(o.url, f"/torneios/{t}/rodadas")) for t in o.torneio]
    print(relatorio(torneios, partidas), end="")


if __name__ == "__main__":
    main()
