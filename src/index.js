const express = require("express");
const session = require("express-session");
const helmet = require("helmet");
const {
  Client,
  GatewayIntentBits,
  REST,
  Routes,
  SlashCommandBuilder,
  EmbedBuilder,
  MessageFlags
} = require("discord.js");
const cfg = require("./config");
const db = require("./db");
const gh = require("./github");
const { registerGithubRoutes } = require("./oauth");
const { registerPanel } = require("./panel");

const client = new Client({ intents: [GatewayIntentBits.Guilds] });

const MSG = {
  help: [
    "**DevForge** — Assistente de desenvolvimento",
    "",
    "**Conta e consulta**",
    "`/login` — Vincular conta GitHub",
    "`/perfil` — Exibir vínculos da conta",
    "`/projetos` — Listar repositórios autorizados",
    "`/ler-arquivo` — Consultar conteúdo de arquivo",
    "",
    "**Solicitações (sujeitas a aprovação)**",
    "`/solicitar-arquivo` — Solicitar criação de arquivo",
    "`/solicitar-edicao` — Solicitar alteração de arquivo",
    "`/solicitar-repositorio` — Solicitar criação de repositório",
    "",
    "**Administração**",
    "`/admin-pendentes` — Listar solicitações em análise",
    "`/admin-aprovar` — Aprovar solicitação",
    "`/admin-recusar` — Recusar solicitação",
    "",
    "Todas as respostas são privadas. Alterações em repositórios somente após aprovação administrativa."
  ].join("\n"),
  accessDenied: "Acesso restrito a administradores autorizados.",
  rateLogin: "Limite de tentativas de autenticação atingido (máximo de 5 por hora). Tente novamente mais tarde.",
  rateWrite: "Limite de solicitações de alteração atingido (máximo de 10 por hora). Tente novamente mais tarde.",
  rateList: "Limite de consultas atingido (máximo de 30 por hora). Tente novamente mais tarde.",
  contentTooLarge: "O conteúdo excede o limite permitido de 15.000 caracteres.",
  requestSent: (id) => `Solicitação **#${id}** registrada e encaminhada para análise administrativa. O resultado será enviado por mensagem direta.`,
  requestNotFound: "Solicitação não encontrada ou já processada.",
  requestRejected: (id) => `Solicitação **#${id}** recusada.`,
  requestApproved: (url) => `Solicitação aprovada e executada.\nResultado: ${url}`,
  genericError: "Não foi possível concluir a operação. Verifique a conexão com o GitHub e tente novamente.",
  noRepos: "Nenhum repositório encontrado na conta vinculada.",
  githubNotLinked: "Conta GitHub não vinculada. Utilize `/login` para autenticar-se."
};

const MAX_CONTENT_CHARS = 15000;
const WRITE_ACTIONS = ["solicitar-arquivo", "solicitar-edicao", "solicitar-repositorio"];

const repoOption = (o) =>
  o.setName("repositorio").setDescription("Formato: dono/nome").setRequired(true);
const pathOption = (o) =>
  o.setName("caminho").setDescription("Caminho do arquivo no repositório").setRequired(true);
const contentOption = (description) =>
  (o) => o.setName("codigo").setDescription(description).setRequired(true);

function buildCommands() {
  return [
    new SlashCommandBuilder()
      .setName("ajuda")
      .setDescription("Exibe os comandos disponíveis do DevForge"),
    new SlashCommandBuilder()
      .setName("login")
      .setDescription("Inicia a vinculação da conta GitHub"),
    new SlashCommandBuilder()
      .setName("perfil")
      .setDescription("Exibe o perfil e vínculos da conta"),
    new SlashCommandBuilder()
      .setName("projetos")
      .setDescription("Lista os repositórios da conta GitHub vinculada"),
    new SlashCommandBuilder()
      .setName("ler-arquivo")
      .setDescription("Consulta o conteúdo de um arquivo em repositório autorizado")
      .addStringOption(repoOption)
      .addStringOption(pathOption),
    new SlashCommandBuilder()
      .setName("solicitar-arquivo")
      .setDescription("Solicita a criação de um arquivo (requer aprovação administrativa)")
      .addStringOption(repoOption)
      .addStringOption(pathOption)
      .addStringOption(contentOption("Conteúdo a ser criado")),
    new SlashCommandBuilder()
      .setName("solicitar-edicao")
      .setDescription("Solicita a edição de um arquivo (requer aprovação administrativa)")
      .addStringOption(repoOption)
      .addStringOption(pathOption)
      .addStringOption(contentOption("Novo conteúdo completo do arquivo")),
    new SlashCommandBuilder()
      .setName("solicitar-repositorio")
      .setDescription("Solicita a criação de um repositório (requer aprovação administrativa)")
      .addStringOption((o) => o.setName("nome").setDescription("Nome do repositório").setRequired(true))
      .addStringOption((o) => o.setName("descricao").setDescription("Descrição do repositório").setRequired(false))
      .addBooleanOption((o) => o.setName("privado").setDescription("Definir repositório como privado").setRequired(true)),
    new SlashCommandBuilder()
      .setName("admin-pendentes")
      .setDescription("Lista solicitações pendentes de análise"),
    new SlashCommandBuilder()
      .setName("admin-aprovar")
      .setDescription("Aprova e executa uma solicitação pelo identificador")
      .addIntegerOption((o) => o.setName("id").setDescription("Identificador da solicitação").setRequired(true)),
    new SlashCommandBuilder()
      .setName("admin-recusar")
      .setDescription("Recusa uma solicitação pelo identificador")
      .addIntegerOption((o) => o.setName("id").setDescription("Identificador da solicitação").setRequired(true))
  ].map((command) => command.toJSON());
}

const commands = buildCommands();
const isAdmin = (id) => cfg.ADMIN_IDS.has(id);

function formalEmbed(title, description, color = 0x2b6cb0) {
  return new EmbedBuilder()
    .setColor(color)
    .setTitle(title)
    .setDescription(description)
    .setFooter({ text: "DevForge • Sistema de desenvolvimento" })
    .setTimestamp();
}

function replyPrivate(interaction, content) {
  const payload = typeof content === "string"
    ? { content, flags: MessageFlags.Ephemeral }
    : { ...content, flags: MessageFlags.Ephemeral };
  if (interaction.deferred || interaction.replied) {
    return interaction.editReply(payload);
  }
  return interaction.reply(payload);
}

function targetOf(interaction) {
  return {
    repo: interaction.options.getString("repositorio", true),
    path: interaction.options.getString("caminho", true)
  };
}

async function notify(userId, message) {
  const user = await client.users.fetch(userId).catch(() => null);
  if (user) await user.send(message).catch(() => {});
}

client.once("ready", async () => {
  console.log(`[DevForge] Serviço iniciado como ${client.user.tag}`);
  try {
    const rest = new REST({ version: "10" }).setToken(cfg.DISCORD_BOT_TOKEN);
    const route = cfg.DISCORD_GUILD_ID
      ? Routes.applicationGuildCommands(cfg.DISCORD_CLIENT_ID, cfg.DISCORD_GUILD_ID)
      : Routes.applicationCommands(cfg.DISCORD_CLIENT_ID);
    await rest.put(route, { body: commands });
    console.log("[DevForge] Comandos de aplicação registrados.");
  } catch (error) {
    console.error("[DevForge] Falha ao registrar os comandos:", error.message);
  }
});

client.on("error", (error) => {
  console.error("[DevForge] Erro no cliente Discord:", error.message);
});

client.on("interactionCreate", async (interaction) => {
  if (!interaction.isChatInputCommand()) return;

  const userId = interaction.user.id;
  const name = interaction.commandName;

  try {
    await db.ensureUser(userId, interaction.user.username);

    if (name === "ajuda") {
      return replyPrivate(interaction, {
        embeds: [formalEmbed("Comandos disponíveis", MSG.help)]
      });
    }

    if (name === "login") {
      if (!(await db.logRequest(userId, "github_login", 5))) {
        return replyPrivate(interaction, MSG.rateLogin);
      }
      const link = `${cfg.BASE_URL}/auth/github/start?discord_id=${userId}`;
      await interaction.user.send(
        `**DevForge — Vinculação GitHub**\nUtilize o link abaixo para autorizar a conexão. O link é pessoal e expira em breve.\n\n${link}`
      ).catch(() => {});
      return replyPrivate(interaction, {
        embeds: [formalEmbed(
          "Vinculação GitHub",
          `Foi enviado um link de autenticação por mensagem direta.\nCaso as mensagens diretas estejam desabilitadas, utilize:\n${link}`
        )]
      });
    }

    if (name === "perfil") {
      const user = await db.getUser(userId);
      const github = user?.github_login
        ? `[${user.github_login}](https://github.com/${user.github_login})`
        : "não vinculada";
      return replyPrivate(interaction, {
        embeds: [formalEmbed(
          "Perfil da conta",
          `**Discord:** ${interaction.user.username}\n**GitHub:** ${github}`
        )]
      });
    }

    if (name === "projetos") {
      await interaction.deferReply({ flags: MessageFlags.Ephemeral });
      if (!(await db.logRequest(userId, "list_repos", 30))) {
        return interaction.editReply(MSG.rateList);
      }
      const user = await db.getUser(userId);
      const repos = await gh.listRepos(user);
      const text = repos.slice(0, 15)
        .map((r) => `${r.private ? "Privado" : "Público"} — [${r.full_name}](${r.html_url})`)
        .join("\n") || MSG.noRepos;
      await interaction.user.send(`**Repositórios GitHub**\n\n${text}`).catch(() => {});
      return interaction.editReply({
        embeds: [formalEmbed("Repositórios", `${text}\n\n_Lista também enviada por mensagem direta._`)]
      });
    }

    if (name === "ler-arquivo") {
      await interaction.deferReply({ flags: MessageFlags.Ephemeral });
      const user = await db.getUser(userId);
      const { repo, path } = targetOf(interaction);
      const content = await gh.readFile(user, repo, path);
      await db.logActivity(userId, "read_file", { repo, path });
      const body = content.length > 1800 ? `${content.slice(0, 1800)}\n…` : content;
      return interaction.editReply(`**Arquivo:** \`${repo}/${path}\`\n\`\`\`\n${body}\n\`\`\``);
    }

    if (WRITE_ACTIONS.includes(name)) {
      if (!(await db.logRequest(userId, "write_request", 10))) {
        return replyPrivate(interaction, MSG.rateWrite);
      }

      let action;
      let payload;

      if (name === "solicitar-repositorio") {
        action = "create_repo";
        payload = {
          name: interaction.options.getString("nome", true),
          description: interaction.options.getString("descricao") || "",
          private: interaction.options.getBoolean("privado", true)
        };
      } else {
        action = name === "solicitar-arquivo" ? "create_file" : "edit_file";
        payload = {
          ...targetOf(interaction),
          content: interaction.options.getString("codigo", true)
        };
        if (payload.content.length > MAX_CONTENT_CHARS) {
          return replyPrivate(interaction, MSG.contentTooLarge);
        }
      }

      const requestId = await db.createRequest(userId, action, payload);
      await db.logActivity(userId, `${action}_requested`, { request_id: requestId });

      const adminNotice = [
        "**Nova solicitação — DevForge**",
        `Identificador: **#${requestId}**`,
        `Solicitante: ${interaction.user.tag} (\`${userId}\`)`,
        `Ação: \`${action}\``,
        "Utilize `/admin-pendentes` para consultar os detalhes."
      ].join("\n");

      await Promise.all([...cfg.ADMIN_IDS].map((adminId) => notify(adminId, adminNotice)));

      return replyPrivate(interaction, {
        embeds: [formalEmbed("Solicitação registrada", MSG.requestSent(requestId), 0x2f855a)]
      });
    }

    if (name === "admin-pendentes") {
      if (!isAdmin(userId)) return replyPrivate(interaction, MSG.accessDenied);
      const rows = await db.pendingRequests();
      if (!rows.length) {
        return replyPrivate(interaction, {
          embeds: [formalEmbed("Solicitações pendentes", "Não há solicitações aguardando análise.")]
        });
      }
      const list = rows
        .map((r) => `**#${r.id}** · \`${r.action}\` · Discord \`${r.discord_id}\``)
        .join("\n");
      return replyPrivate(interaction, {
        embeds: [formalEmbed("Solicitações pendentes", list)]
      });
    }

    if (name === "admin-aprovar" || name === "admin-recusar") {
      if (!isAdmin(userId)) return replyPrivate(interaction, MSG.accessDenied);
      await interaction.deferReply({ flags: MessageFlags.Ephemeral });

      const requestId = interaction.options.getInteger("id", true);
      const request = await db.getRequest(requestId);
      if (!request) return interaction.editReply(MSG.requestNotFound);

      if (name === "admin-recusar") {
        await db.finishRequest(requestId, "rejected", userId);
        await notify(
          request.discord_id,
          `**DevForge**\nSua solicitação **#${requestId}** foi recusada pela administração.`
        );
        return interaction.editReply({
          embeds: [formalEmbed("Solicitação recusada", MSG.requestRejected(requestId), 0xc53030)]
        });
      }

      const owner = await db.getUser(request.discord_id);
      const resultUrl = await gh.applyApprovedRequest(owner, request.action, request.payload);
      await db.finishRequest(requestId, "approved", userId);
      await db.logActivity(userId, "approved_request", { request_id: requestId });

      await notify(
        request.discord_id,
        `**DevForge**\nSua solicitação **#${requestId}** foi aprovada e executada.\nResultado: ${resultUrl}`
      );

      return interaction.editReply({
        embeds: [formalEmbed("Solicitação aprovada", MSG.requestApproved(resultUrl), 0x2f855a)]
      });
    }
  } catch (error) {
    console.error("[DevForge] Erro no comando:", error);
    try {
      await replyPrivate(interaction, MSG.genericError);
    } catch {
      /* falha secundária: a interação já pode ter sido respondida */
    }
  }
});

const app = express();
app.use(helmet({ contentSecurityPolicy: false }));
app.use(session({
  name: "devforge.sid",
  secret: cfg.SESSION_SECRET,
  resave: false,
  saveUninitialized: false,
  cookie: {
    httpOnly: true,
    secure: cfg.BASE_URL.startsWith("https://"),
    sameSite: "lax",
    maxAge: 8 * 60 * 60 * 1000
  }
}));

app.get("/health", (_req, res) => res.json({ status: "ok", service: "devforge" }));
registerGithubRoutes(app, client);
registerPanel(app);

app.listen(cfg.PORT, () => {
  console.log(`[DevForge] Interface HTTP disponível na porta ${cfg.PORT}`);
});

client.login(cfg.DISCORD_BOT_TOKEN).catch((error) => {
  console.error("[DevForge] Falha ao autenticar o bot no Discord:", error.message);
});
