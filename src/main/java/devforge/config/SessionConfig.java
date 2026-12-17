package devforge.config;

import jakarta.servlet.ServletContext;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SessionConfig {

    /**
     * O cookie de sessão só é marcado como Secure quando BASE_URL usa HTTPS,
     * igual ao express-session configurado anteriormente.
     */
    @Bean
    public ServletContextInitializer secureSessionCookie(AppConfig config) {
        return (ServletContext context) -> {
            try {
                context.getSessionCookieConfig().setSecure(config.isHttps());
            } catch (IllegalStateException ignored) {
                // Contexto já inicializado: mantém o valor vindo das propriedades.
            }
        };
    }
}
