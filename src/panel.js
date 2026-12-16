const crypto = require("node:crypto");
const cfg = require("./config");
const { db } = require("./db");

function page(title, body) {
  return (
    `<!DOCTYPE html><html lang="pt-BR"><head><meta charset="utf-8"><title>${title}</title></head>` +
    `<body style="font-family:system-ui;max-width:640px;margin:3rem auto;padding:1rem">${body}</body></html>`
  );
}

function registerPanel(app) {
  app.get("/painel", (req, res) => {
    if (!req.session.adminId || !cfg.ADMIN_IDS.has(req.session.adminId)) {
      return res.status(401).send(page(
        "DevForge",
        "<h1>Painel administrativo — DevForge</h1>" +
        "<p>Acesso restrito a administradores autorizados.</p>" +
        "<p><a href=\"/painel/login\">Autenticar com Discord</a></p>"
      ));
    }

    return res.send(page(
      "DevForge Admin",
      "<h1>DevForge — Administração</h1>" +
      `<p>Sessão autenticada: <code>${req.session.adminId}</code></p>` +
      "<ul>" +
      "<li><a href=\"/painel/api/summary\">Resumo de atividade (JSON)</a></li>" +
      "<li><a href=\"/painel/logout\">Encerrar sessão</a></li>" +
      "</ul>"
    ));
  });

  app.get("/painel/login", (req, res) => {
    const state = crypto.randomBytes(24).toString("hex");
    req.session.discordState = state;
    const params = new URLSearchParams({
      client_id: cfg.DISCORD_CLIENT_ID,
      redirect_uri: `${cfg.BASE_URL}/painel/callback`,
      response_type: "code",
      scope: "identify",
      state
    });
    res.redirect(`https://discord.com/oauth2/authorize?${params}`);
  });

  app.get("/painel/callback", async (req, res) => {
    try {
      if (!req.query.code || !req.session.discordState || req.query.state !== req.session.discordState) {
        return res.status(400).send("Autenticação inválida.");
      }

      const tokenRes = await fetch("https://discord.com/api/oauth2/token", {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          client_id: cfg.DISCORD_CLIENT_ID,
          client_secret: cfg.DISCORD_CLIENT_SECRET,
          grant_type: "authorization_code",
          code: req.query.code,
          redirect_uri: `${cfg.BASE_URL}/painel/callback`
        })
      });

      const token = await tokenRes.json();
      if (!token.access_token) {
        return res.status(401).send("Não foi possível autenticar a conta Discord.");
      }

      const meRes = await fetch("https://discord.com/api/users/@me", {
        headers: { Authorization: `Bearer ${token.access_token}` }
      });
      const me = await meRes.json();

      if (!cfg.ADMIN_IDS.has(me.id)) {
        return res.status(403).send("Esta conta não possui privilégios administrativos.");
      }

      req.session.adminId = me.id;
      delete req.session.discordState;
      return res.redirect("/painel");
    } catch (error) {
      console.error("[DevForge] Painel:", error.message);
      return res.status(500).send("Erro ao processar a autenticação do painel.");
    }
  });

  app.get("/painel/logout", (req, res) => {
    req.session.destroy(() => res.redirect("/painel"));
  });

  app.get("/painel/api/summary", async (req, res) => {
    if (!req.session.adminId || !cfg.ADMIN_IDS.has(req.session.adminId)) {
      return res.sendStatus(401);
    }

    try {
      const [users, requests, activities] = await Promise.all([
        db.from("users")
          .select("discord_id,discord_username,github_login,created_at,last_seen_at")
          .limit(100),
        db.from("project_requests")
          .select("id,status,action,discord_id,created_at")
          .order("created_at", { ascending: false })
          .limit(100),
        db.from("activity_logs")
          .select("id,discord_id,action,created_at")
          .order("created_at", { ascending: false })
          .limit(100)
      ]);

      return res.json({
        users: users.data || [],
        requests: requests.data || [],
        activities: activities.data || []
      });
    } catch (error) {
      console.error("[DevForge] Resumo do painel:", error.message);
      return res.status(500).json({ error: "Não foi possível carregar o resumo." });
    }
  });
}

module.exports = { registerPanel };
