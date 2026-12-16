const crypto = require("node:crypto");
const cfg = require("./config");
const { addOAuthState, consumeOAuthState, saveGithub } = require("./db");
const { encrypt } = require("./crypto");

const SUCCESS_PAGE =
  "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><title>DevForge</title></head>" +
  "<body style=\"font-family:system-ui;max-width:480px;margin:3rem auto;padding:1rem\">" +
  "<h1>Vinculação concluída</h1>" +
  "<p>A conta GitHub foi conectada com sucesso. Você pode fechar esta página e retornar ao Discord.</p>" +
  "</body></html>";

function registerGithubRoutes(app, discordClient) {
  app.get("/auth/github/start", async (req, res) => {
    try {
      const discordId = String(req.query.discord_id || "");
      if (!/^\d{17,20}$/.test(discordId)) {
        return res.status(400).send("Identificador Discord inválido.");
      }

      const state = crypto.randomBytes(32).toString("hex");
      await addOAuthState(state, discordId, new Date(Date.now() + 10 * 60_000));

      const params = new URLSearchParams({
        client_id: cfg.GITHUB_CLIENT_ID,
        redirect_uri: cfg.GITHUB_CALLBACK_URL,
        scope: "read:user repo",
        state
      });

      return res.redirect(`https://github.com/login/oauth/authorize?${params}`);
    } catch (error) {
      console.error("[DevForge] Início do OAuth GitHub:", error.message);
      return res.status(500).send("Não foi possível iniciar a vinculação. Tente novamente em instantes.");
    }
  });

  app.get("/auth/github/callback", async (req, res) => {
    try {
      if (typeof req.query.code !== "string" || typeof req.query.state !== "string") {
        return res.status(400).send("Parâmetros de retorno inválidos.");
      }

      const discordId = await consumeOAuthState(req.query.state);
      if (!discordId) {
        return res.status(400).send(
          "Sessão de autenticação inválida ou expirada. Utilize novamente o comando /login."
        );
      }

      const tokenRes = await fetch("https://github.com/login/oauth/access_token", {
        method: "POST",
        headers: {
          Accept: "application/json",
          "Content-Type": "application/json"
        },
        body: JSON.stringify({
          client_id: cfg.GITHUB_CLIENT_ID,
          client_secret: cfg.GITHUB_CLIENT_SECRET,
          code: req.query.code,
          redirect_uri: cfg.GITHUB_CALLBACK_URL
        })
      });

      const token = await tokenRes.json();
      if (!tokenRes.ok || !token.access_token) {
        throw new Error("Falha na obtenção do token de acesso.");
      }

      const profileRes = await fetch("https://api.github.com/user", {
        headers: {
          Authorization: `Bearer ${token.access_token}`,
          Accept: "application/vnd.github+json"
        }
      });

      const profile = await profileRes.json();
      if (!profileRes.ok || !profile.login) {
        throw new Error("Falha na validação do perfil GitHub.");
      }

      await saveGithub(discordId, profile.login, encrypt(token.access_token));

      const discordUser = await discordClient.users.fetch(discordId).catch(() => null);
      if (discordUser) {
        await discordUser.send(
          `**DevForge**\nConta GitHub vinculada com êxito: https://github.com/${profile.login}`
        ).catch(() => {});
      }

      return res.send(SUCCESS_PAGE);
    } catch (error) {
      console.error("[DevForge] GitHub OAuth:", error.message);
      return res.status(500).send(
        "Não foi possível concluir a vinculação. Retorne ao Discord e utilize o comando /login novamente."
      );
    }
  });
}

module.exports = { registerGithubRoutes };
