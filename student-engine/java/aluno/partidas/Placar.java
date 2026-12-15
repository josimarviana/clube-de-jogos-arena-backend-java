package aluno.partidas;

import java.util.UUID;

/**
 * Cap. 13: o placar conta os lances de cada partida. Ele é chamado na mesma transação
 * que guarda o lance: se o placar falhar, o lance não fica.
 */
public interface Placar {
    void lanceJogado(UUID partida, int numero, int assento);
    long lances(UUID partida);
}
