package devforge.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import devforge.crypto.TokenCrypto;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class GitHubService {

    private static final String API = "https://api.github.com";
    private static final int MAX_FILE_CHARS = 12000;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final TokenCrypto crypto;
    private final ObjectMapper mapper;

    public GitHubService(TokenCrypto crypto, ObjectMapper mapper) {
        this.crypto = crypto;
        this.mapper = mapper;
    }

    public record Repo(String fullName, String htmlUrl, boolean isPrivate) {
    }

    private record Target(String owner, String name) {
    }

    public List<Repo> listRepos(JsonNode user) {
        String token = tokenFor(user);
        JsonNode data = call("GET", API + "/user/repos?per_page=20&sort=updated&direction=desc", token, null);
        List<Repo> repos = new ArrayList<>();
        data.forEach((repo) -> repos.add(new Repo(
                repo.path("full_name").asText(),
                repo.path("html_url").asText(),
                repo.path("private").asBoolean(false))));
        return repos;
    }

    public String readFile(JsonNode user, String repo, String path) {
        String token = tokenFor(user);
        Target target = parseRepo(repo);
        JsonNode data = call("GET",
                API + "/repos/" + target.owner() + "/" + target.name() + "/contents/" + encodePath(path), token, null);
        if (data.isArray() || !data.hasNonNull("content")) {
            throw new IllegalStateException("O caminho informado não corresponde a um arquivo.");
        }
        String content = new String(Base64.getMimeDecoder().decode(data.path("content").asText()),
                StandardCharsets.UTF_8);
        return content.length() > MAX_FILE_CHARS ? content.substring(0, MAX_FILE_CHARS) : content;
    }

    public String applyApprovedRequest(JsonNode user, String action, JsonNode payload) {
        String token = tokenFor(user);

        if ("create_repo".equals(action)) {
            ObjectNode body = mapper.createObjectNode();
            body.put("name", payload.path("name").asText());
            body.put("description", payload.path("description").asText(""));
            body.put("private", payload.path("private").asBoolean(false));
            body.put("auto_init", true);
            JsonNode data = call("POST", API + "/user/repos", token, body.toString());
            return data.path("html_url").asText();
        }

        if (!"create_file".equals(action) && !"edit_file".equals(action)) {
            throw new IllegalStateException("Ação não reconhecida pelo sistema.");
        }

        Target target = parseRepo(payload.path("repo").asText());
        JsonNode repoInfo = call("GET", API + "/repos/" + target.owner() + "/" + target.name(), token, null);
        String ownerLogin = repoInfo.path("owner").path("login").asText("");
        if (!ownerLogin.equalsIgnoreCase(user == null ? "" : user.path("github_login").asText(""))) {
            throw new IllegalStateException(
                    "Por política de segurança, o sistema altera apenas repositórios pertencentes à conta GitHub vinculada.");
        }

        String path = payload.path("path").asText();
        JsonNode existing;
        try {
            existing = call("GET",
                    API + "/repos/" + target.owner() + "/" + target.name() + "/contents/" + encodePath(path), token, null);
        } catch (HttpStatusException error) {
            if (error.status() != 404) {
                throw error;
            }
            existing = null;
        }

        if (existing != null && existing.isArray()) {
            throw new IllegalStateException("O caminho informado corresponde a um diretório.");
        }
        if ("create_file".equals(action) && existing != null) {
            throw new IllegalStateException("O arquivo já existe. Utilize a solicitação de edição.");
        }
        if ("edit_file".equals(action) && existing == null) {
            throw new IllegalStateException("Arquivo não encontrado. Utilize a solicitação de criação.");
        }

        ObjectNode body = mapper.createObjectNode();
        body.put("message", ("create_file".equals(action) ? "Criar " : "Atualizar ") + path + " via DevForge");
        body.put("content", Base64.getEncoder()
                .encodeToString(payload.path("content").asText().getBytes(StandardCharsets.UTF_8)));
        if (existing != null) {
            body.put("sha", existing.path("sha").asText());
        }

        JsonNode data = call("PUT",
                API + "/repos/" + target.owner() + "/" + target.name() + "/contents/" + encodePath(path),
                token, body.toString());
        String htmlUrl = data.path("content").path("html_url").asText(null);
        if (htmlUrl != null && !htmlUrl.isBlank()) {
            return htmlUrl;
        }
        return "https://github.com/" + payload.path("repo").asText() + "/blob/"
                + data.path("commit").path("sha").asText() + "/" + path;
    }

    private String tokenFor(JsonNode user) {
        String encrypted = user == null ? null : user.path("github_token_enc").asText(null);
        if (encrypted == null || encrypted.isBlank()) {
            throw new IllegalStateException("Conta GitHub não vinculada. Utilize o comando /login.");
        }
        return crypto.decrypt(encrypted);
    }

    private Target parseRepo(String repo) {
        String[] parts = (repo == null ? "" : repo).split("/");
        if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalStateException("Informe o repositório no formato dono/nome.");
        }
        return new Target(parts[0], parts[1]);
    }

    private static String encodePath(String path) {
        return Arrays.stream((path == null ? "" : path).split("/"))
                .map((segment) -> URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
    }

    private JsonNode call(String method, String url, String token, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DevForge")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .timeout(Duration.ofSeconds(30));
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IllegalStateException("Falha na comunicação com o GitHub: " + error.getMessage(), error);
        }
        if (response.statusCode() >= 400) {
            throw new HttpStatusException(response.statusCode(), messageOf(response.body()));
        }
        if (response.body() == null || response.body().isBlank()) {
            return mapper.createObjectNode();
        }
        try {
            return mapper.readTree(response.body());
        } catch (Exception error) {
            throw new IllegalStateException("Resposta inválida do GitHub.", error);
        }
    }

    private String messageOf(String body) {
        try {
            JsonNode json = mapper.readTree(body);
            if (json != null && json.hasNonNull("message")) {
                return json.path("message").asText();
            }
        } catch (Exception ignored) {
            // corpo sem JSON
        }
        return "Falha na API do GitHub.";
    }

    private static final class HttpStatusException extends RuntimeException {
        private final int status;

        HttpStatusException(int status, String message) {
            super(message);
            this.status = status;
        }

        int status() {
            return status;
        }
    }
}
