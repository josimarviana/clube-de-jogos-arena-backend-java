package aluno.ranking;

import java.time.YearMonth;
import java.util.List;

/** Cap. 10: quem mais venceu num jogo, no mês (pelo horário de Brasília). */
public interface RankingDoMes {
    List<Vencedor> vencedores(String jogo, YearMonth mes);
}
