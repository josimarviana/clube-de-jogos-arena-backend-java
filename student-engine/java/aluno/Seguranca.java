package aluno;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Até o cap. 17 a porta fica aberta: quem joga se apresenta no cabeçalho X-Apelido.
 * Cap. 18: troque isto pelos tokens.
 */
@Configuration
public class Seguranca {
    @Bean
    SecurityFilterChain portaAberta(HttpSecurity http) throws Exception {
        return http.csrf(c -> c.disable())
                   .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                   .build();
    }
}
