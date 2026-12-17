package devforge.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import devforge.config.AppConfig;
import devforge.db.DbService;
import jakarta.servlet.http.HttpSession;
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
import java.util.HexFormat;

@RestController
public class AdminPanelController {

    private static final Logger log = LoggerFactory.getLogger(AdminPanelController.class);

    private final AppConfig config;
    private final DbService db;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final SecureRandom random = new SecureRandom();

    public AdminPanelController(AppConfig config, DbService db, ObjectMapper mapper) {
        this.config = config;
        this.db = db;
        this.mapper = mapper;
    }

    @GetMapping(value = "/painel", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> painel(HttpSession session) {
        String adminId = (String) session.getAttribute("adminId");
        if (adminId == null || !config.getAdminIds().contains(adminId)) {
            return Html.response(401, Html.page("DevForge",
                    "<h1>Painel administrativo — DevForge</h1>"
                            + "<p>Acesso restrito a administradores autorizados.</p>"
                            + "<p><a href=\"/painel/login\">Autenticar com Discord</a></p>"));
        }

        return Html.response(200, Html.page("DevForge Admin",
                "<h1>DevForge — Administração</h1>"
                        + "<p>Sessão autenticada: <code>" + adminId + "</code></p>"
                        + "<ul>"
                        + "<li><a href=\"/painel/api/summary\">Resumo de atividade (JSON)</a></li>"
                        + "<li><a href=\"/painel/logout\">Encerrar sessão</a></li>"
                        + "</ul>"));
    }

    @GetMapping("/painel/login")
    public ResponseEntity<String> login(HttpSession session) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String state = HexFormat.of().formatHex(bytes);
        session.setAttribute("discordState", state);

        String url = "https://discord.com/oauth2/authorize"
                + "?client_id=" + enc(config.getDiscordClientId())
                + "&redirect_uri=" + enc(config.getBaseUrl() + "/painel/callback")
                + "&response_type=code"
                + "&scope=identify"
                + "&state=" + state;
        return redirect(url);
    }

    @GetMapping(value = "/painel/callback", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> callback(@RequestParam(name = "code", required = false) String code,
                                           @RequestParam(name = "state", required = false) String state,
                                           HttpSession session) {
        try {
            Object expected = session.getAttribute("discordState");
            if (code == null || state == null || expected == null || !state.equals(expected)) {
                return Html.response(400, "Autenticação inválida.");
            }

            String form = "client_id=" + enc(config.getDiscordClientId())
                    + "&client_secret=" + enc(config.getDiscordClientSecret())
                    + "&grant_type=authorization_code"
                    + "&code=" + enc(code)
                    + "&redirect_uri=" + enc(config.getBaseUrl() + "/painel/callback");
            HttpRequest tokenRequest = HttpRequest.newBuilder(URI.create("https://discord.com/api/oauth2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> tokenResponse = http.send(tokenRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String accessToken = mapper.readTree(tokenResponse.body()).path("access_token").asText(null);
            if (accessToken == null) {
                return Html.response(401, "Não foi possível autenticar a conta Discord.");
            }

            HttpRequest meRequest = HttpRequest.newBuilder(URI.create("https://discord.com/api/users/@me"))
                    .header("Authorization", "Bearer " + accessToken)
                    .GET()
                    .build();
            HttpResponse<String> meResponse = http.send(meRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String id = mapper.readTree(meResponse.body()).path("id").asText(null);

            if (id == null || !config.getAdminIds().contains(id)) {
                return Html.response(403, "Esta conta não possui privilégios administrativos.");
            }

            session.setAttribute("adminId", id);
            session.removeAttribute("discordState");
            return redirect("/painel");
        } catch (Exception error) {
            log.error("[DevForge] Painel: {}", error.getMessage());
            return Html.response(500, "Erro ao processar a autenticação do painel.");
        }
    }

    @GetMapping("/painel/logout")
    public ResponseEntity<String> logout(HttpSession session) {
        session.invalidate();
        return redirect("/painel");
    }

    @GetMapping(value = "/painel/api/summary", produces = "application/json")
    public ResponseEntity<ObjectNode> summary(HttpSession session) {
        String adminId = (String) session.getAttribute("adminId");
        if (adminId == null || !config.getAdminIds().contains(adminId)) {
            return ResponseEntity.status(401).build();
        }

        try {
            ObjectNode body = mapper.createObjectNode();
            body.set("users", mapper.valueToTree(db.recentUsers(100)));
            body.set("requests", mapper.valueToTree(db.recentRequests(100)));
            body.set("activities", mapper.valueToTree(db.recentActivities(100)));
            return ResponseEntity.ok(body);
        } catch (Exception error) {
            log.error("[DevForge] Resumo do painel: {}", error.getMessage());
            ObjectNode body = mapper.createObjectNode();
            body.put("error", "Não foi possível carregar o resumo.");
            return ResponseEntity.status(500).body(body);
        }
    }

    private static ResponseEntity<String> redirect(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
