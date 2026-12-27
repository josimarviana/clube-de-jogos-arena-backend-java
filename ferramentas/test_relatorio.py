"""Testes do relatório sem servidor: a taça pela colocação e o texto."""
import relatorio


def torneio(jogo, *escolas):
    return {"nome": jogo, "jogo": jogo, "variante": "padrao", "formato": "suico", "inscritos": 8, "rodadaAtual": 3,
            "escolas": [{"posicao": p, "escola": e, "pontos": 1.5, "jogadores": 2} for p, e in escolas]}


def test_a_taca_vale_a_colocacao_e_o_empate_da_os_mesmos_pontos():
    damas = torneio("damas", (1, "A"), (2, "B"), (2, "C"), (4, "D"))
    xadrez = torneio("xadrez", (1, "B"), (2, "A"), (3, "C"), (4, "D"))
    assert relatorio.taca([damas, xadrez]) == [("A", 7), ("B", 7), ("C", 5), ("D", 2)]


def test_quem_nao_jogou_um_dos_jogos_nao_pontua_nele():
    assert relatorio.taca([torneio("damas", (1, "A")), torneio("xadrez", (1, "A"), (2, "B"))]) == [("A", 4), ("B", 1)]


def test_o_texto_tem_os_resultados_e_as_cinco_perguntas():
    texto = relatorio.relatorio([torneio("damas", (1, "A"))], [12])
    assert "| damas | suico | 8 | 3 | 12 | ainda não há |" in texto
    assert "| 1 | A | 1.5 | 2 |" in texto
    for titulo in ("O que aconteceu", "Quem sentiu", "Por quê", "O que funcionou", "O que muda"):
        assert "## " + titulo in texto
