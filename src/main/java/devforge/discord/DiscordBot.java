package devforge.discord;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import devforge.config.AppConfig;
import devforge.db.DbService;
import devforge.github.GitHubService;
import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Component
public class DiscordBot {

    private static final Logger log = LoggerFactory.getLogger(DiscordBot.class);

    private static final int MAX_CONTENT_CHARS = 15000;
    private static final int DEFAULT_COLOR = 0x2b6cb0;
    private static final int SUCCESS_COLOR = 0x2f855a;
    private static final int DANGER_COLOR = 0xc53030;
    private static final Set<String> WRITE_ACTIONS =
            Set.of("solicitar-arquivo", "solicitar-edicao", "solicitar-repositorio");

    private final AppConfig config;
    private final DbService db;
    private final GitHubService github;
    private final ObjectMapper mapper;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    private volatile JDA jda;

    public DiscordBot(AppConfig config, DbService db, GitHubService github, ObjectMapper mapper) {
        this.config = config;
        this.db = db;
        this.github = github;
        this.mapper = mapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        try {
            jda = JDABuilder.createLight(config.getDiscordBotToken())
                    .addEventListeners(new Listener())
                    .build();
        } catch (Throwable error) {
            log.error("[DevForge] Falha ao autenticar o bot no Discord: {}", error.getMessage());
        }
    }

    @PreDestroy
    public void shutdown() {
        workers.shutdownNow();
        JDA bot = jda;
        if (bot != null) {
            bot.shutdownNow();
        }
    }

    /** Envia mensagem direta; usado pelos fluxos de comando e pelo OAuth do GitHub. */
    public void notify(String userId, String message) {
        JDA bot = jda;
        if (bot == null) {
            return;
        }
        bot.openPrivateChannelById(userId)
                .flatMap((channel) -> channel.sendMessage(message))
                .queue(null, ignore());
    }

    private List<CommandData> commands() {
        return List.<CommandData>of(
                Commands.slash("ajuda", "Exibe os comandos disponíveis do DevForge"),
                Commands.slash("login", "Inicia a vinculação da conta GitHub"),
                Commands.slash("perfil", "Exibe o perfil e vínculos da conta"),
                Commands.slash("projetos", "Lista os repositórios da conta GitHub vinculada"),
                Commands.slash("ler-arquivo", "Consulta o conteúdo de um arquivo em repositório autorizado")
                        .addOption(OptionType.STRING, "repositorio", "Formato: dono/nome", true)
                        .addOption(OptionType.STRING, "caminho", "Caminho do arquivo no repositório", true),
                Commands.slash("solicitar-arquivo",
                                "Solicita a criação de um arquivo (requer aprovação administrativa)")
                        .addOption(OptionType.STRING, "repositorio", "Formato: dono/nome", true)
                        .addOption(OptionType.STRING, "caminho", "Caminho do arquivo no repositório", true)
                        .addOption(OptionType.STRING, "codigo", "Conteúdo a ser criado", true),
                Commands.slash("solicitar-edicao",
                                "Solicita a edição de um arquivo (requer aprovação administrativa)")
                        .addOption(OptionType.STRING, "repositorio", "Formato: dono/nome", true)
                        .addOption(OptionType.STRING, "caminho", "Caminho do arquivo no repositório", true)
                        .addOption(OptionType.STRING, "codigo", "Novo conteúdo completo do arquivo", true),
                Commands.slash("solicitar-repositorio",
                                "Solicita a criação de um repositório (requer aprovação administrativa)")
                        .addOption(OptionType.STRING, "nome", "Nome do repositório", true)
                        .addOption(OptionType.STRING, "descricao", "Descrição do repositório", false)
                        .addOption(OptionType.BOOLEAN, "privado", "Definir repositório como privado", true),
                Commands.slash("admin-pendentes", "Lista solicitações pendentes de análise"),
                Commands.slash("admin-aprovar", "Aprova e executa uma solicitação pelo identificador")
                        .addOption(OptionType.INTEGER, "id", "Identificador da solicitação", true),
                Commands.slash("admin-recusar", "Recusa uma solicitação pelo identificador")
                        .addOption(OptionType.INTEGER, "id", "Identificador da solicitação", true)
        );
    }

    private void registerCommands(JDA bot) {
        try {
            String guildId = config.getDiscordGuildId();
            Guild guild = guildId == null || guildId.isBlank() ? null : bot.getGuildById(guildId);
            (guild != null ? guild.updateCommands() : bot.updateCommands())
                    .addCommands(commands())
                    .queue(
                            (ok) -> log.info("[DevForge] Comandos de aplicação registrados."),
                            (error) -> log.error("[DevForge] Falha ao registrar os comandos: {}", error.getMessage()));
        } catch (Exception error) {
            log.error("[DevForge] Falha ao registrar os comandos: {}", error.getMessage());
        }
    }

    private final class Listener extends ListenerAdapter {

        @Override
        public void onReady(ReadyEvent event) {
            log.info("[DevForge] Serviço iniciado como {}", event.getJDA().getSelfUser().getName());
            registerCommands(event.getJDA());
        }

        @Override
        public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
            workers.submit(() -> handle(event));
        }
    }

    private void handle(SlashCommandInteractionEvent event) {
        String userId = event.getUser().getId();
        String name = event.getName();
        try {
            db.ensureUser(userId, event.getUser().getName());

            switch (name) {
                case "ajuda" -> replyEmbed(event, embed("Comandos disponíveis", Messages.HELP));
                case "login" -> login(event, userId);
                case "perfil" -> perfil(event, userId);
                case "projetos" -> projetos(event, userId);
                case "ler-arquivo" -> lerArquivo(event, userId);
                case "admin-pendentes" -> adminPendentes(event, userId);
                case "admin-aprovar", "admin-recusar" -> adminRevisar(event, userId, name);
                default -> {
                    if (WRITE_ACTIONS.contains(name)) {
                        solicitar(event, userId, name);
                    }
                }
            }
        } catch (Exception error) {
            log.error("[DevForge] Erro no comando:", error);
            replyQuietly(event, Messages.GENERIC_ERROR);
        }
    }

    private void login(SlashCommandInteractionEvent event, String userId) {
        if (!db.logRequest(userId, "github_login", 5, 60)) {
            replyText(event, Messages.RATE_LOGIN);
            return;
        }
        String link = config.getBaseUrl() + "/auth/github/start?discord_id=" + userId;
        notify(userId, "**DevForge — Vinculação GitHub**\nUtilize o link abaixo para autorizar a conexão."
                + " O link é pessoal e expira em breve.\n\n" + link);
        replyEmbed(event, embed("Vinculação GitHub",
                "Foi enviado um link de autenticação por mensagem direta.\n"
                        + "Caso as mensagens diretas estejam desabilitadas, utilize:\n" + link));
    }

    private void perfil(SlashCommandInteractionEvent event, String userId) {
        JsonNode user = db.getUser(userId);
        String login = user == null ? null : user.path("github_login").asText(null);
        String github = login == null || login.isBlank()
                ? "não vinculada"
                : "[" + login + "](https://github.com/" + login + ")";
        replyEmbed(event, embed("Perfil da conta",
                "**Discord:** " + event.getUser().getName() + "\n**GitHub:** " + github));
    }

    private void projetos(SlashCommandInteractionEvent event, String userId) {
        InteractionHook hook = event.deferReply(true).complete();
        if (!db.logRequest(userId, "list_repos", 30, 60)) {
            hook.editOriginal(Messages.RATE_LIST).queue(null, ignore());
            return;
        }
        JsonNode user = db.getUser(userId);
        String text = github.listRepos(user).stream()
                .limit(15)
                .map((repo) -> (repo.isPrivate() ? "Privado" : "Público")
                        + " — [" + repo.fullName() + "](" + repo.htmlUrl() + ")")
                .collect(Collectors.joining("\n"));
        if (text.isEmpty()) {
            text = Messages.NO_REPOS;
        }
        notify(userId, "**Repositórios GitHub**\n\n" + text);
        hook.editOriginalEmbeds(embed("Repositórios", text + "\n\n_Lista também enviada por mensagem direta._")
                .build()).queue(null, ignore());
    }

    private void lerArquivo(SlashCommandInteractionEvent event, String userId) {
        InteractionHook hook = event.deferReply(true).complete();
        JsonNode user = db.getUser(userId);
        String repo = option(event, "repositorio");
        String path = option(event, "caminho");
        String content = github.readFile(user, repo, path);

        ObjectNode details = mapper.createObjectNode();
        details.put("repo", repo);
        details.put("path", path);
        db.logActivity(userId, "read_file", details);

        String body = content.length() > 1800 ? content.substring(0, 1800) + "\n…" : content;
        hook.editOriginal("**Arquivo:** `" + repo + "/" + path + "`\n```\n" + body + "\n```")
                .queue(null, ignore());
    }

    private void solicitar(SlashCommandInteractionEvent event, String userId, String name) {
        if (!db.logRequest(userId, "write_request", 10, 60)) {
            replyText(event, Messages.RATE_WRITE);
            return;
        }

        String action;
        ObjectNode payload = mapper.createObjectNode();

        if ("solicitar-repositorio".equals(name)) {
            action = "create_repo";
            payload.put("name", option(event, "nome"));
            payload.put("description", optionOrDefault(event, "descricao", ""));
            payload.put("private", optionBoolean(event, "privado"));
        } else {
            action = "solicitar-arquivo".equals(name) ? "create_file" : "edit_file";
            String content = option(event, "codigo");
            payload.put("repo", option(event, "repositorio"));
            payload.put("path", option(event, "caminho"));
            payload.put("content", content);
            if (content.length() > MAX_CONTENT_CHARS) {
                replyText(event, Messages.CONTENT_TOO_LARGE);
                return;
            }
        }

        long requestId = db.createRequest(userId, action, payload);
        ObjectNode details = mapper.createObjectNode();
        details.put("request_id", requestId);
        db.logActivity(userId, action + "_requested", details);

        String adminNotice = "**Nova solicitação — DevForge**"
                + "\nIdentificador: **#" + requestId + "**"
                + "\nSolicitante: " + event.getUser().getName() + " (`" + userId + "`)"
                + "\nAção: `" + action + "`"
                + "\nUtilize `/admin-pendentes` para consultar os detalhes.";
        config.getAdminIds().forEach((adminId) -> notify(adminId, adminNotice));

        replyEmbed(event, embed("Solicitação registrada", Messages.requestSent(requestId), SUCCESS_COLOR));
    }

    private void adminPendentes(SlashCommandInteractionEvent event, String userId) {
        if (!isAdmin(userId)) {
            replyText(event, Messages.ACCESS_DENIED);
            return;
        }
        List<JsonNode> rows = db.pendingRequests();
        if (rows.isEmpty()) {
            replyEmbed(event, embed("Solicitações pendentes", "Não há solicitações aguardando análise."));
            return;
        }
        String list = rows.stream()
                .map((row) -> "**#" + row.path("id").asLong() + "** · `" + row.path("action").asText()
                        + "` · Discord `" + row.path("discord_id").asText() + "`")
                .collect(Collectors.joining("\n"));
        replyEmbed(event, embed("Solicitações pendentes", list));
    }

    private void adminRevisar(SlashCommandInteractionEvent event, String userId, String name) {
        if (!isAdmin(userId)) {
            replyText(event, Messages.ACCESS_DENIED);
            return;
        }
        InteractionHook hook = event.deferReply(true).complete();

        long requestId = event.getOption("id").getAsLong();
        JsonNode request = db.getRequest(requestId);
        if (request == null) {
            hook.editOriginal(Messages.REQUEST_NOT_FOUND).queue(null, ignore());
            return;
        }
        String requesterId = request.path("discord_id").asText();

        if ("admin-recusar".equals(name)) {
            db.finishRequest(requestId, "rejected", userId);
            notify(requesterId, "**DevForge**\nSua solicitação **#" + requestId
                    + "** foi recusada pela administração.");
            hook.editOriginalEmbeds(embed("Solicitação recusada",
                    Messages.requestRejected(requestId), DANGER_COLOR).build()).queue(null, ignore());
            return;
        }

        JsonNode owner = db.getUser(requesterId);
        String resultUrl = github.applyApprovedRequest(owner, request.path("action").asText(),
                request.path("payload"));
        db.finishRequest(requestId, "approved", userId);

        ObjectNode details = mapper.createObjectNode();
        details.put("request_id", requestId);
        db.logActivity(userId, "approved_request", details);

        notify(requesterId, "**DevForge**\nSua solicitação **#" + requestId
                + "** foi aprovada e executada.\nResultado: " + resultUrl);
        hook.editOriginalEmbeds(embed("Solicitação aprovada",
                Messages.requestApproved(resultUrl), SUCCESS_COLOR).build()).queue(null, ignore());
    }

    private boolean isAdmin(String userId) {
        return config.getAdminIds().contains(userId);
    }

    private EmbedBuilder embed(String title, String description) {
        return embed(title, description, DEFAULT_COLOR);
    }

    private EmbedBuilder embed(String title, String description, int color) {
        return new EmbedBuilder()
                .setColor(new Color(color))
                .setTitle(title)
                .setDescription(description)
                .setFooter("DevForge • Sistema de desenvolvimento")
                .setTimestamp(Instant.now());
    }

    private void replyText(SlashCommandInteractionEvent event, String text) {
        if (event.isAcknowledged()) {
            event.getHook().editOriginal(text).queue(null, ignore());
        } else {
            event.reply(text).setEphemeral(true).queue(null, ignore());
        }
    }

    private void replyQuietly(SlashCommandInteractionEvent event, String text) {
        try {
            replyText(event, text);
        } catch (Exception ignored) {
            // falha secundária: a interação já pode ter sido respondida
        }
    }

    private void replyEmbed(SlashCommandInteractionEvent event, EmbedBuilder embed) {
        MessageEmbed message = embed.build();
        if (event.isAcknowledged()) {
            event.getHook().editOriginalEmbeds(message).queue(null, ignore());
        } else {
            event.replyEmbeds(message).setEphemeral(true).queue(null, ignore());
        }
    }

    private static String option(SlashCommandInteractionEvent event, String name) {
        OptionMapping mapping = event.getOption(name);
        return mapping == null ? null : mapping.getAsString();
    }

    private static String optionOrDefault(SlashCommandInteractionEvent event, String name, String fallback) {
        String value = option(event, name);
        return value == null ? fallback : value;
    }

    private static boolean optionBoolean(SlashCommandInteractionEvent event, String name) {
        OptionMapping mapping = event.getOption(name);
        return mapping != null && mapping.getAsBoolean();
    }

    private static Consumer<Throwable> ignore() {
        return (error) -> {
            // respostas privadas podem falhar se o usuário bloquear DMs
        };
    }
}
