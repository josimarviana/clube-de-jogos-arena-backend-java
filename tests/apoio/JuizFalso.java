package apoio;

import arena.juiz.Estado;
import arena.juiz.EstadoDamas;
import arena.juiz.Juiz;
import arena.juiz.Lance;
import arena.juiz.LanceDamas;
import arena.juiz.LanceIlegalException;
import arena.juiz.PartidaJulgada;
import arena.juiz.Situacao;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Um juiz de damas de mentira (caps. 5 e 14). Só aceita os lances 1-5 e 32-28, alternados, e a partida
 * acaba depois de quatro lances, com vitória das brancas. Serve para provar que o servidor não sabe as regras:
 * quem sabe é o juiz que ele recebeu.
 */
public final class JuizFalso implements Juiz {

    public static final List<String> TABULEIRO = List.of(
            "FALSO...", "........", "........", "........", "........", "........", "........", "........");

    /** Quantas vezes o servidor chamou jogar(), em todas as partidas. */
    public final List<Lance> jogados = new ArrayList<>();

    @Override
    public String jogo() {
        return "damas";
    }

    @Override
    public Set<String> variantes() {
        return Set.of("padrao");
    }

    @Override
    public Set<String> regras(String variante) {
        return Set.of("padrao");
    }

    @Override
    public int[] jogadores(String variante) {
        return new int[] {2, 2};
    }

    @Override
    public PartidaJulgada nova(String variante, String regra, long semente, int jogadores) {
        return new PartidaJulgada() {
            int feitos = 0;

            List<Lance> legais() {
                return feitos >= 4 ? List.of()
                        : List.of(feitos % 2 == 0 ? new LanceDamas("damas", 1, 5, List.of(), false, "1-5")
                                                  : new LanceDamas("damas", 32, 28, List.of(), false, "32-28"));
            }

            public int vez() {
                return feitos >= 4 ? -1 : feitos % 2;
            }

            public List<Lance> lancesLegais() {
                return legais();
            }

            public boolean ehLegal(int assento, Lance lance) {
                return assento == vez() && lance instanceof LanceDamas d && !legais().isEmpty()
                        && d.de() == ((LanceDamas) legais().get(0)).de() && d.para() == ((LanceDamas) legais().get(0)).para();
            }

            public Lance jogar(int assento, Lance lance) {
                if (!ehLegal(assento, lance)) throw new LanceIlegalException("o juiz falso não aceita esse lance", legais());
                Lance feito = legais().get(0);
                feitos++;
                jogados.add(feito);
                return feito;
            }

            public Estado estado(int assento) {
                return new EstadoDamas("damas", TABULEIRO, Math.max(vez(), 0));
            }

            public Situacao situacao() {
                return feitos >= 4 ? Situacao.porRegras(List.of(0)) : Situacao.emAndamento();
            }

            public String texto(Lance lance) {
                return lance instanceof LanceDamas d ? d.de() + "-" + d.para() : "?";
            }

            public int jogadores() {
                return 2;
            }
        };
    }
}
