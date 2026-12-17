package devforge.db;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import devforge.config.AppConfig;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Cliente mínimo da API REST do Supabase (PostgREST), equivalente ao supabase-js
 * usado na versão anterior. A service_role key só existe no backend.
 */
@Component
public class SupabaseClient {

    private static final String JSON = "application/json";
    private static final String JSON_OBJECT = "application/vnd.pgrst.object+json";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final ObjectMapper mapper;
    private final String restUrl;
    private final String serviceKey;

    public SupabaseClient(AppConfig config, ObjectMapper mapper) {
        this.mapper = mapper;
        this.restUrl = config.getSupabaseUrl().replaceAll("/+$", "") + "/rest/v1";
        this.serviceKey = config.getSupabaseServiceRoleKey();
    }

    public static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public List<JsonNode> select(String table, String query) {
        HttpResponse<String> response = send(request(table, query).header("Accept", JSON).GET().build());
        ensureOk(response);
        List<JsonNode> rows = new ArrayList<>();
        try {
            mapper.readTree(response.body()).forEach(rows::add);
        } catch (Exception error) {
            throw new IllegalStateException("Resposta inválida do Supabase.", error);
        }
        return rows;
    }

    public JsonNode selectOne(String table, String query) {
        HttpResponse<String> response = send(request(table, query).header("Accept", JSON_OBJECT).GET().build());
        if (response.statusCode() == 406) {
            return null;
        }
        ensureOk(response);
        if (response.body() == null || response.body().isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(response.body());
        } catch (Exception error) {
            throw new IllegalStateException("Resposta inválida do Supabase.", error);
        }
    }

    public long count(String table, String query) {
        HttpResponse<String> response = send(request(table, query)
                .header("Prefer", "count=exact")
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build());
        ensureOk(response);
        String range = response.headers().firstValue("Content-Range").orElse("");
        int slash = range.lastIndexOf('/');
        if (slash < 0) {
            return 0;
        }
        String total = range.substring(slash + 1).trim();
        if (total.isEmpty() || "*".equals(total)) {
            return 0;
        }
        try {
            return Long.parseLong(total);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    public JsonNode insertReturning(String table, JsonNode row) {
        HttpResponse<String> response = send(request(table, "")
                .header("Accept", JSON_OBJECT)
                .header("Content-Type", JSON)
                .header("Prefer", "return=representation")
                .POST(HttpRequest.BodyPublishers.ofString(row.toString(), StandardCharsets.UTF_8))
                .build());
        ensureOk(response);
        try {
            return mapper.readTree(response.body());
        } catch (Exception error) {
            throw new IllegalStateException("Resposta inválida do Supabase.", error);
        }
    }

    public void insert(String table, JsonNode row) {
        HttpResponse<String> response = send(request(table, "")
                .header("Content-Type", JSON)
                .header("Prefer", "return=minimal")
                .POST(HttpRequest.BodyPublishers.ofString(row.toString(), StandardCharsets.UTF_8))
                .build());
        ensureOk(response);
    }

    public void update(String table, String query, JsonNode row) {
        HttpResponse<String> response = send(request(table, query)
                .header("Content-Type", JSON)
                .header("Prefer", "return=minimal")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(row.toString(), StandardCharsets.UTF_8))
                .build());
        ensureOk(response);
    }

    public void delete(String table, String query) {
        HttpResponse<String> response = send(request(table, query).DELETE().build());
        ensureOk(response);
    }

    public void upsert(String table, JsonNode row, String onConflict) {
        HttpResponse<String> response = send(request(table, "on_conflict=" + enc(onConflict))
                .header("Content-Type", JSON)
                .header("Prefer", "resolution=merge-duplicates,return=minimal")
                .POST(HttpRequest.BodyPublishers.ofString(row.toString(), StandardCharsets.UTF_8))
                .build());
        ensureOk(response);
    }

    private HttpRequest.Builder request(String table, String query) {
        String url = restUrl + "/" + table + (query == null || query.isBlank() ? "" : "?" + query);
        return HttpRequest.newBuilder(URI.create(url))
                .header("apikey", serviceKey)
                .header("Authorization", "Bearer " + serviceKey)
                .timeout(Duration.ofSeconds(20));
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IllegalStateException("Falha na comunicação com o Supabase: " + error.getMessage(), error);
        }
    }

    private void ensureOk(HttpResponse<String> response) {
        if (response.statusCode() < 400) {
            return;
        }
        String message = "Supabase respondeu " + response.statusCode();
        try {
            JsonNode body = mapper.readTree(response.body());
            if (body != null && body.hasNonNull("message")) {
                message = body.path("message").asText();
            }
        } catch (Exception ignored) {
            // corpo sem JSON: mantém a mensagem padrão
        }
        throw new IllegalStateException(message);
    }
}
