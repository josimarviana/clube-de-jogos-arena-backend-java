"""Testes do adaptador sem servidor: as traduções entre a Arena e o livro 3."""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import arena  # noqa: E402
from contrato import Carta, Jogada, Naipe  # noqa: E402

EXEMPLOS = Path(__file__).resolve().parents[2] / "contracts" / "exemplos"


def test_carta_ida_e_volta():
    for c in (Carta("A", Naipe.COPAS), Carta("10", Naipe.ESPADAS), Carta("K", Naipe.OUROS), Carta("*")):
        assert arena.carta_de_json(arena.carta_para_json(c)) == c
    assert arena.carta_para_json(Carta("Q", Naipe.PAUS)) == {"valor": 12, "naipe": "paus"}


def test_monte_com_naipe():
    assert arena.monte_do_livro("fundacao-copas") == "fundacao-♥"
    assert arena.monte_da_arena("fundacao-♥") == "fundacao-copas"
    assert arena.monte_do_livro("coluna-3") == "coluna-3"


def test_jogada_da_paciencia():
    j = {"jogo": "baralho", "tipo": "mover", "origem": "coluna-3", "destino": "fundacao-copas",
         "cartas": [{"valor": 1, "naipe": "copas"}]}
    jogada = arena.jogada_de_json(j, 0)
    assert jogada == Jogada(0, "mover", (Carta("A", Naipe.COPAS),), "coluna-3", "fundacao-♥")
    assert str(jogada) == "mover coluna-3 fundacao-♥ A♥"
    assert arena.jogada_para_json(jogada) == j


def test_visao_do_truco():
    e = {"jogo": "baralho", "variante": "truco", "jogador": 2, "vez": 0,
         "mao": [{"valor": 4, "naipe": "paus"}, {"valor": 7, "naipe": "copas"}],
         "cartasDosOutros": {"0": 3, "1": 3, "3": 3}, "mesa": {"vira": [{"valor": 6, "naipe": "ouros"}], "monte": [None]},
         "placar": {"0": 4, "1": 7}, "extras": {"valorDaMao": 1}}
    v = arena.visao_de_json(e)
    assert v.mao == (Carta("4", Naipe.PAUS), Carta("7", Naipe.COPAS))
    assert v.cartas_dos_outros == {0: 3, 1: 3, 3: 3}
    assert v.mesa == {"vira": (Carta("6", Naipe.OUROS),), "monte": (None,)}
    assert v.placar == {0: 4, 1: 7} and v.extras == {"valorDaMao": 1}


def test_exemplos_do_contrato():
    if not EXEMPLOS.exists():
        return
    for arquivo in EXEMPLOS.glob("JogadaBaralho-*.json"):
        j = json.loads(arquivo.read_text())
        j.pop("texto", None)
        assert arena.jogada_para_json(arena.jogada_de_json(j, 0)) == {k: v for k, v in j.items() if v}
