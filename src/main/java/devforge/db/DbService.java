package devforge.db;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class DbService {

    private final SupabaseClient supabase;
    private final ObjectMapper mapper;

    public DbService(SupabaseClient supabase, ObjectMapper mapper) {
        this.supabase = supabase;
        this.mapper = mapper;
    }

    public void ensureUser(String discordId, String username) {
        ObjectNode row = mapper.createObjectNode();
        row.put("discord_id", discordId);
        row.put("discord_username", username);
        row.put("last_seen_at", Instant.now().toString());
        supabase.upsert("users", row, "discord_id");
    }

    public JsonNode getUser(String discordId) {
        return supabase.selectOne("users", "discord_id=eq." + SupabaseClient.enc(discordId) + "&select=*");
    }

    /** Conta por ação: cada comando tem seu próprio limite, como descrito em /ajuda. */
    public boolean logRequest(String discordId, String action, int limit, int minutes) {
        Instant since = Instant.now().minusSeconds(minutes * 60L);
        long count = supabase.count("request_logs",
                "discord_id=eq." + SupabaseClient.enc(discordId)
                        + "&action=eq." + SupabaseClient.enc(action)
                        + "&created_at=gte." + SupabaseClient.enc(since.toString()));
        if (count >= limit) {
            return false;
        }
        ObjectNode row = mapper.createObjectNode();
        row.put("discord_id", discordId);
        row.put("action", action);
        supabase.insert("request_logs", row);
        return true;
    }

    public void addOAuthState(String state, String discordId, Instant expiresAt) {
        ObjectNode row = mapper.createObjectNode();
        row.put("state", state);
        row.put("discord_id", discordId);
        row.put("expires_at", expiresAt.toString());
        supabase.insert("oauth_states", row);
    }

    public String consumeOAuthState(String state) {
        JsonNode data = supabase.selectOne("oauth_states",
                "state=eq." + SupabaseClient.enc(state) + "&select=*");
        if (data == null) {
            return null;
        }
        supabase.delete("oauth_states", "state=eq." + SupabaseClient.enc(state));
        Instant expiresAt = OffsetDateTime.parse(data.path("expires_at").asText()).toInstant();
        return expiresAt.isAfter(Instant.now()) ? data.path("discord_id").asText() : null;
    }

    public void saveGithub(String discordId, String login, String tokenEncrypted) {
        ObjectNode row = mapper.createObjectNode();
        row.put("github_login", login);
        row.put("github_token_enc", tokenEncrypted);
        row.put("github_connected_at", Instant.now().toString());
        supabase.update("users", "discord_id=eq." + SupabaseClient.enc(discordId), row);
    }

    public long createRequest(String discordId, String action, JsonNode payload) {
        ObjectNode row = mapper.createObjectNode();
        row.put("discord_id", discordId);
        row.put("action", action);
        row.set("payload", payload);
        row.put("status", "pending");
        JsonNode data = supabase.insertReturning("project_requests", row);
        return data.path("id").asLong();
    }

    public List<JsonNode> pendingRequests() {
        return supabase.select("project_requests",
                "status=eq.pending&select=id,discord_id,action,payload,created_at&order=created_at.asc&limit=25");
    }

    public JsonNode getRequest(long id) {
        return supabase.selectOne("project_requests", "id=eq." + id + "&status=eq.pending&select=*");
    }

    public void finishRequest(long id, String status, String reviewer) {
        ObjectNode row = mapper.createObjectNode();
        row.put("status", status);
        row.put("reviewed_by", reviewer);
        row.put("reviewed_at", Instant.now().toString());
        supabase.update("project_requests", "id=eq." + id + "&status=eq.pending", row);
    }

    public void logActivity(String discordId, String action, JsonNode details) {
        ObjectNode row = mapper.createObjectNode();
        row.put("discord_id", discordId);
        row.put("action", action);
        row.set("details", details == null ? mapper.createObjectNode() : details);
        supabase.insert("activity_logs", row);
    }

    public List<JsonNode> recentUsers(int limit) {
        return supabase.select("users",
                "select=discord_id,discord_username,github_login,created_at,last_seen_at&limit=" + limit);
    }

    public List<JsonNode> recentRequests(int limit) {
        return supabase.select("project_requests",
                "select=id,status,action,discord_id,created_at&order=created_at.desc&limit=" + limit);
    }

    public List<JsonNode> recentActivities(int limit) {
        return supabase.select("activity_logs",
                "select=id,discord_id,action,created_at&order=created_at.desc&limit=" + limit);
    }
}
