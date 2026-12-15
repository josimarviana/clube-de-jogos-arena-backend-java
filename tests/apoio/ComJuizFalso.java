package apoio;

import aluno.partidas.Juizes;
import arena.juiz.Juiz;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Configuração de teste: troca os juízes da Arena por um registro que só tem o JuizFalso. */
@Configuration(proxyBeanMethods = false)
public class ComJuizFalso {

    public static final JuizFalso JUIZ = new JuizFalso();

    @Bean
    @Primary
    Juizes juizesDeTeste() {
        return jogo -> jogo.equals("damas") ? Optional.<Juiz>of(JUIZ) : Optional.empty();
    }
}
