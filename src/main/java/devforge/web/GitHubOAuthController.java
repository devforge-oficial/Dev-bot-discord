package devforge.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import devforge.config.AppConfig;
import devforge.crypto.TokenCrypto;
import devforge.db.DbService;
import devforge.discord.DiscordBot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

@RestController
public class GitHubOAuthController {

    private static final Logger log = LoggerFactory.getLogger(GitHubOAuthController.class);

    private static final String SUCCESS_PAGE =
            "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><title>DevForge</title></head>"
                    + "<body style=\"font-family:system-ui;max-width:480px;margin:3rem auto;padding:1rem\">"
                    + "<h1>Vinculação concluída</h1>"
                    + "<p>A conta GitHub foi conectada com sucesso. Você pode fechar esta página e retornar ao Discord.</p>"
                    + "</body></html>";

    private final AppConfig config;
    private final DbService db;
    private final TokenCrypto crypto;
    private final DiscordBot bot;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final SecureRandom random = new SecureRandom();

    public GitHubOAuthController(AppConfig config, DbService db, TokenCrypto crypto, DiscordBot bot,
                                 ObjectMapper mapper) {
        this.config = config;
        this.db = db;
        this.crypto = crypto;
        this.bot = bot;
        this.mapper = mapper;
    }

    @GetMapping(value = "/auth/github/start", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> start(@RequestParam(name = "discord_id", required = false) String discordId) {
        try {
            String id = discordId == null ? "" : discordId;
            if (!id.matches("\\d{17,20}")) {
                return Html.response(400, "Identificador Discord inválido.");
            }

            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String state = HexFormat.of().formatHex(bytes);
            db.addOAuthState(state, id, Instant.now().plus(Duration.ofMinutes(10)));

            String url = "https://github.com/login/oauth/authorize"
                    + "?client_id=" + enc(config.getGithubClientId())
                    + "&redirect_uri=" + enc(config.getGithubCallbackUrl())
                    + "&scope=" + enc("read:user repo")
                    + "&state=" + state;

            return ResponseEntity.status(302).location(URI.create(url)).build();
        } catch (Exception error) {
            log.error("[DevForge] Início do OAuth GitHub: {}", error.getMessage());
            return Html.response(500, "Não foi possível iniciar a vinculação. Tente novamente em instantes.");
        }
    }

    @GetMapping(value = "/auth/github/callback", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> callback(@RequestParam(name = "code", required = false) String code,
                                           @RequestParam(name = "state", required = false) String state) {
        try {
            if (code == null || state == null) {
                return Html.response(400, "Parâmetros de retorno inválidos.");
            }

            String discordId = db.consumeOAuthState(state);
            if (discordId == null) {
                return Html.response(400,
                        "Sessão de autenticação inválida ou expirada. Utilize novamente o comando /login.");
            }

            String tokenBody = mapper.writeValueAsString(Map.of(
                    "client_id", config.getGithubClientId(),
                    "client_secret", config.getGithubClientSecret(),
                    "code", code,
                    "redirect_uri", config.getGithubCallbackUrl()));
            HttpRequest tokenRequest = HttpRequest.newBuilder(
                            URI.create("https://github.com/login/oauth/access_token"))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(tokenBody, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> tokenResponse = http.send(tokenRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode token = mapper.readTree(tokenResponse.body());
            String accessToken = token.path("access_token").asText(null);
            if (tokenResponse.statusCode() >= 400 || accessToken == null) {
                throw new IllegalStateException("Falha na obtenção do token de acesso.");
            }

            HttpRequest profileRequest = HttpRequest.newBuilder(URI.create("https://api.github.com/user"))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "DevForge")
                    .GET()
                    .build();
            HttpResponse<String> profileResponse = http.send(profileRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode profile = mapper.readTree(profileResponse.body());
            String login = profile.path("login").asText(null);
            if (profileResponse.statusCode() >= 400 || login == null) {
                throw new IllegalStateException("Falha na validação do perfil GitHub.");
            }

            db.saveGithub(discordId, login, crypto.encrypt(accessToken));
            bot.notify(discordId,
                    "**DevForge**\nConta GitHub vinculada com êxito: https://github.com/" + login);

            return Html.response(200, SUCCESS_PAGE);
        } catch (Exception error) {
            log.error("[DevForge] GitHub OAuth: {}", error.getMessage());
            return Html.response(500,
                    "Não foi possível concluir a vinculação. Retorne ao Discord e utilize o comando /login novamente.");
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
