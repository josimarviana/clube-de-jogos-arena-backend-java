package apoio;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Cap. 23: um relógio que só anda quando o teste manda. A Arena precisa pegar a hora de um bean java.time.Clock. */
public class RelogioDeTeste extends Clock {

    private Instant agora = Instant.now();

    public synchronized void avancar(Duration d) {
        agora = agora.plus(d);
    }

    @Override
    public synchronized Instant instant() {
        return agora;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Configuration(proxyBeanMethods = false)
    public static class Config {
        @Bean
        @Primary
        RelogioDeTeste relogioDeTeste() {
            return new RelogioDeTeste();
        }
    }
}
