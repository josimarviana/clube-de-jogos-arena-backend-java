package apoio;

import aluno.partidas.Placar;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Cap. 13: um placar que conta em memória e que o teste pode mandar falhar. */
@Configuration(proxyBeanMethods = false)
public class ComPlacarDeTeste {

    public static final PlacarDeTeste PLACAR = new PlacarDeTeste();

    @Bean
    @Primary
    Placar placarDeTeste() {
        return PLACAR;
    }

    public static final class PlacarDeTeste implements Placar {
        public volatile boolean falhar;
        final Map<UUID, Long> contas = new ConcurrentHashMap<>();

        @Override
        public void lanceJogado(UUID partida, int numero, int assento) {
            if (falhar) throw new IllegalStateException("o placar caiu de propósito (teste do cap. 13)");
            contas.merge(partida, 1L, Long::sum);
        }

        @Override
        public long lances(UUID partida) {
            return contas.getOrDefault(partida, 0L);
        }
    }
}
