package aluno.partidas;

import arena.juiz.Juiz;
import java.util.Optional;

/** Cap. 5: de onde a Arena tira o juiz de cada jogo. Os testes trocam este bean por um juiz falso. */
public interface Juizes {
    Optional<Juiz> doJogo(String jogo);
}
