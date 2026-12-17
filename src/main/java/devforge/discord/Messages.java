package devforge.discord;

public final class Messages {

    private Messages() {
    }

    public static final String HELP = String.join("\n",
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
            "Todas as respostas são privadas. Alterações em repositórios somente após aprovação administrativa.");

    public static final String ACCESS_DENIED = "Acesso restrito a administradores autorizados.";
    public static final String RATE_LOGIN =
            "Limite de tentativas de autenticação atingido (máximo de 5 por hora). Tente novamente mais tarde.";
    public static final String RATE_WRITE =
            "Limite de solicitações de alteração atingido (máximo de 10 por hora). Tente novamente mais tarde.";
    public static final String RATE_LIST =
            "Limite de consultas atingido (máximo de 30 por hora). Tente novamente mais tarde.";
    public static final String CONTENT_TOO_LARGE =
            "O conteúdo excede o limite permitido de 15.000 caracteres.";
    public static final String REQUEST_NOT_FOUND = "Solicitação não encontrada ou já processada.";
    public static final String GENERIC_ERROR =
            "Não foi possível concluir a operação. Verifique a conexão com o GitHub e tente novamente.";
    public static final String NO_REPOS = "Nenhum repositório encontrado na conta vinculada.";
    public static final String GITHUB_NOT_LINKED =
            "Conta GitHub não vinculada. Utilize `/login` para autenticar-se.";

    public static String requestSent(long id) {
        return "Solicitação **#" + id
                + "** registrada e encaminhada para análise administrativa. O resultado será enviado por mensagem direta.";
    }

    public static String requestRejected(long id) {
        return "Solicitação **#" + id + "** recusada.";
    }

    public static String requestApproved(String url) {
        return "Solicitação aprovada e executada.\nResultado: " + url;
    }
}
