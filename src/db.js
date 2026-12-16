const { createClient } = require("@supabase/supabase-js");
const cfg = require("./config");

const db = createClient(cfg.SUPABASE_URL, cfg.SUPABASE_SERVICE_ROLE_KEY, {
  auth: { persistSession: false, autoRefreshToken: false }
});

async function ensureUser(discordId, username) {
  const { error } = await db.from("users").upsert({
    discord_id: discordId,
    discord_username: username,
    last_seen_at: new Date().toISOString()
  }, { onConflict: "discord_id" });
  if (error) throw error;
}

async function getUser(id) {
  const { data, error } = await db.from("users").select("*").eq("discord_id", id).maybeSingle();
  if (error) throw error;
  return data;
}

// Conta por ação: cada comando tem seu próprio limite, como descrito em /ajuda.
async function logRequest(id, action, limit = 30, minutes = 60) {
  const since = new Date(Date.now() - minutes * 60_000).toISOString();
  const { count, error } = await db.from("request_logs")
    .select("id", { count: "exact", head: true })
    .eq("discord_id", id)
    .eq("action", action)
    .gte("created_at", since);
  if (error) throw error;
  if ((count || 0) >= limit) return false;

  const { error: insertError } = await db.from("request_logs").insert({ discord_id: id, action });
  if (insertError) throw insertError;
  return true;
}

async function addOAuthState(state, discordId, expiresAt) {
  const { error } = await db.from("oauth_states")
    .insert({ state, discord_id: discordId, expires_at: expiresAt.toISOString() });
  if (error) throw error;
}

async function consumeOAuthState(state) {
  const { data, error } = await db.from("oauth_states").select("*").eq("state", state).maybeSingle();
  if (error) throw error;
  if (!data) return null;

  await db.from("oauth_states").delete().eq("state", state);
  return new Date(data.expires_at).getTime() > Date.now() ? data.discord_id : null;
}

async function saveGithub(id, login, tokenEnc) {
  const { error } = await db.from("users").update({
    github_login: login,
    github_token_enc: tokenEnc,
    github_connected_at: new Date().toISOString()
  }).eq("discord_id", id);
  if (error) throw error;
}

async function createRequest(discordId, action, payload) {
  const { data, error } = await db.from("project_requests")
    .insert({ discord_id: discordId, action, payload, status: "pending" })
    .select("id")
    .single();
  if (error) throw error;
  return data.id;
}

async function pendingRequests() {
  const { data, error } = await db.from("project_requests")
    .select("id,discord_id,action,payload,created_at")
    .eq("status", "pending")
    .order("created_at")
    .limit(25);
  if (error) throw error;
  return data || [];
}

async function getRequest(id) {
  const { data, error } = await db.from("project_requests")
    .select("*")
    .eq("id", id)
    .eq("status", "pending")
    .maybeSingle();
  if (error) throw error;
  return data;
}

async function finishRequest(id, status, reviewer) {
  const { error } = await db.from("project_requests").update({
    status,
    reviewed_by: reviewer,
    reviewed_at: new Date().toISOString()
  }).eq("id", id).eq("status", "pending");
  if (error) throw error;
}

async function logActivity(discordId, action, details = {}) {
  const { error } = await db.from("activity_logs").insert({ discord_id: discordId, action, details });
  if (error) throw error;
}

module.exports = {
  db,
  ensureUser,
  getUser,
  logRequest,
  addOAuthState,
  consumeOAuthState,
  saveGithub,
  createRequest,
  pendingRequests,
  getRequest,
  finishRequest,
  logActivity
};
