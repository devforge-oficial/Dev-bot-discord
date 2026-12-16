const { Octokit } = require("@octokit/rest");
const { decrypt } = require("./crypto");

const MAX_FILE_CHARS = 12000;

function clientFor(user) {
  if (!user?.github_token_enc) {
    throw new Error("Conta GitHub não vinculada. Utilize o comando /login.");
  }
  return new Octokit({ auth: decrypt(user.github_token_enc) });
}

function parseRepo(repo) {
  const [owner, name] = String(repo || "").split("/");
  if (!owner || !name) {
    throw new Error("Informe o repositório no formato dono/nome.");
  }
  return { owner, repo: name };
}

async function listRepos(user) {
  const gh = clientFor(user);
  const { data } = await gh.repos.listForAuthenticatedUser({
    per_page: 20,
    sort: "updated",
    direction: "desc"
  });
  return data.map((r) => ({
    full_name: r.full_name,
    html_url: r.html_url,
    private: r.private
  }));
}

async function readFile(user, repo, path) {
  const gh = clientFor(user);
  const { data } = await gh.repos.getContent({ ...parseRepo(repo), path });
  if (Array.isArray(data) || !data.content) {
    throw new Error("O caminho informado não corresponde a um arquivo.");
  }
  return Buffer.from(data.content, data.encoding).toString("utf8").slice(0, MAX_FILE_CHARS);
}

async function applyApprovedRequest(user, action, payload) {
  const gh = clientFor(user);

  if (action === "create_repo") {
    const { data } = await gh.repos.createForAuthenticatedUser({
      name: payload.name,
      description: payload.description || "",
      private: !!payload.private,
      auto_init: true
    });
    return data.html_url;
  }

  if (action !== "create_file" && action !== "edit_file") {
    throw new Error("Ação não reconhecida pelo sistema.");
  }

  const target = parseRepo(payload.repo);
  const { data: repoInfo } = await gh.repos.get(target);
  if (repoInfo.owner.login.toLowerCase() !== String(user.github_login || "").toLowerCase()) {
    throw new Error(
      "Por política de segurança, o sistema altera apenas repositórios pertencentes à conta GitHub vinculada."
    );
  }

  const existing = await gh.repos.getContent({ ...target, path: payload.path })
    .catch((error) => {
      if (error.status === 404) return null;
      throw error;
    });

  if (Array.isArray(existing?.data)) {
    throw new Error("O caminho informado corresponde a um diretório.");
  }
  if (action === "create_file" && existing) {
    throw new Error("O arquivo já existe. Utilize a solicitação de edição.");
  }
  if (action === "edit_file" && !existing) {
    throw new Error("Arquivo não encontrado. Utilize a solicitação de criação.");
  }

  const { data } = await gh.repos.createOrUpdateFileContents({
    ...target,
    path: payload.path,
    message: `${action === "create_file" ? "Criar" : "Atualizar"} ${payload.path} via DevForge`,
    content: Buffer.from(payload.content, "utf8").toString("base64"),
    ...(existing ? { sha: existing.data.sha } : {})
  });

  return (
    data.content?.html_url ||
    `https://github.com/${payload.repo}/blob/${data.commit.sha}/${payload.path}`
  );
}

module.exports = { listRepos, readFile, applyApprovedRequest };
