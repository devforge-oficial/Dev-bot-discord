package devforge.config;

import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AppConfig {

    private static final List<String> REQUIRED = List.of(
            "DISCORD_BOT_TOKEN",
            "DISCORD_CLIENT_ID",
            "DISCORD_CLIENT_SECRET",
            "SUPABASE_URL",
            "SUPABASE_SERVICE_ROLE_KEY",
            "GITHUB_CLIENT_ID",
            "GITHUB_CLIENT_SECRET",
            "GITHUB_CALLBACK_URL",
            "TOKEN_ENCRYPTION_KEY",
            "BASE_URL",
            "SESSION_SECRET"
    );

    private final String discordBotToken;
    private final String discordClientId;
    private final String discordClientSecret;
    private final String discordGuildId;
    private final String supabaseUrl;
    private final String supabaseServiceRoleKey;
    private final String githubClientId;
    private final String githubClientSecret;
    private final String githubCallbackUrl;
    private final String tokenEncryptionKey;
    private final String baseUrl;
    private final String sessionSecret;
    private final Set<String> adminIds;

    public AppConfig() {
        List<String> missing = REQUIRED.stream()
                .filter((key) -> isBlank(get(key)))
                .collect(Collectors.toList());
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Variáveis ausentes no .env: " + String.join(", ", missing));
        }

        this.tokenEncryptionKey = get("TOKEN_ENCRYPTION_KEY");
        if (!tokenEncryptionKey.matches("^[a-fA-F0-9]{64}$")) {
            throw new IllegalStateException("TOKEN_ENCRYPTION_KEY precisa ter 64 caracteres hexadecimais.");
        }

        this.discordBotToken = get("DISCORD_BOT_TOKEN");
        this.discordClientId = get("DISCORD_CLIENT_ID");
        this.discordClientSecret = get("DISCORD_CLIENT_SECRET");
        this.discordGuildId = getOr("DISCORD_GUILD_ID", "");
        this.supabaseUrl = get("SUPABASE_URL");
        this.supabaseServiceRoleKey = get("SUPABASE_SERVICE_ROLE_KEY");
        this.githubClientId = get("GITHUB_CLIENT_ID");
        this.githubClientSecret = get("GITHUB_CLIENT_SECRET");
        this.githubCallbackUrl = get("GITHUB_CALLBACK_URL");
        this.baseUrl = get("BASE_URL").replaceAll("/+$", "");
        this.sessionSecret = get("SESSION_SECRET");
        this.adminIds = Arrays.stream(getOr("ADMIN_DISCORD_IDS", "").split(","))
                .map(String::trim)
                .filter((id) -> !id.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    static String get(String key) {
        String value = System.getenv(key);
        return value != null ? value : System.getProperty(key);
    }

    static String getOr(String key, String fallback) {
        String value = get(key);
        return value == null ? fallback : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public boolean isHttps() {
        return baseUrl.startsWith("https://");
    }

    public String getDiscordBotToken() {
        return discordBotToken;
    }

    public String getDiscordClientId() {
        return discordClientId;
    }

    public String getDiscordClientSecret() {
        return discordClientSecret;
    }

    public String getDiscordGuildId() {
        return discordGuildId;
    }

    public String getSupabaseUrl() {
        return supabaseUrl;
    }

    public String getSupabaseServiceRoleKey() {
        return supabaseServiceRoleKey;
    }

    public String getGithubClientId() {
        return githubClientId;
    }

    public String getGithubClientSecret() {
        return githubClientSecret;
    }

    public String getGithubCallbackUrl() {
        return githubCallbackUrl;
    }

    public String getTokenEncryptionKey() {
        return tokenEncryptionKey;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getSessionSecret() {
        return sessionSecret;
    }

    public Set<String> getAdminIds() {
        return adminIds;
    }
}
