# DevForge Discord Bot v2 (Java)

Bot Discord para projetos de programação: GitHub OAuth, listar repositórios, ler arquivos, solicitar criação/edição de arquivos e repositórios, aprovação por administradores, DM e painel web administrativo.

Implementado em Java 21 com Spring Boot (HTTP/painel) e JDA (gateway do Discord).

## O que está incluído
- `/login`, `/perfil`, `/projetos`, `/ler-arquivo`, `/ajuda`
- `/solicitar-arquivo`, `/solicitar-edicao`, `/solicitar-repositorio`
- `/admin-pendentes`, `/admin-aprovar`, `/admin-recusar`
- Links pessoais de login e avisos por DM.
- Limites por usuário e por ação: 5 logins/hora, 30 listagens/hora, 10 pedidos de alteração/hora.
- Token GitHub cifrado com AES-256-GCM (mesmo formato da versão anterior) no Supabase.
- Aprovação administrativa antes de qualquer gravação no GitHub.
- Painel `/painel`, autenticado pelo Discord OAuth e limitado aos IDs de `ADMIN_DISCORD_IDS`.
- Só permite alterar repositórios pertencentes à conta GitHub conectada.
- Endpoint `GET /health` para monitoramento.

## Requisitos
- Java 21 (JDK) e Maven 3.9+. O jar compilado roda em Java 21 ou superior.

## Hospedagem em painel (bot-hosting e similares)
Painéis como `devbot.apps.bot-hosting.cloud` iniciam o processo com
`java -jar /home/container/${STARTUP_FILE}` e normalmente usam `STARTUP_FILE=app.jar`.
Como o build já produz `target/app.jar`:
1. Gere o jar com `mvn package`, ou baixe o arquivo `app.jar` pronto em **Actions → Build app.jar →
   artifact `app.jar`** (também é anexado nas releases com tag `v*`). O workflow
   `.github/workflows/build-app-jar.yml` roda isso automaticamente.
   O jar compilado também fica versionado na **raiz deste repositório** (`app.jar`), para download
   direto — regenere com `mvn package` sempre que o código mudar.
2. Envie o arquivo para a **raiz** do servidor do painel (o mesmo lugar do `server.properties`/`.env`),
   com o nome exatamente `app.jar`. Não deixe dentro de `target/`.
3. Inicie/reinicie o servidor.

### Erro `Cannot find module '/home/container/index.js'`
Esse painel está com o **egg Node.js**, cuja inicialização é `node index.js` (e a imagem não tem Java).
O projeto é Java, então a raiz do repositório traz um `index.js` inicializador que:
1. usa o Java do sistema ou baixa um JRE 21 para a pasta `.jre/` do servidor na primeira execução
   (só uma vez, precisa de internet);
2. procura o `app.jar` na raiz do servidor (ou em `target/app.jar`);
3. executa `java -jar app.jar` e repassa os logs e o encerramento do processo.

Com esse arquivo no servidor, basta enviar o `app.jar` para a raiz e reiniciar. Se o painel permitir
trocar o egg, o caminho mais leve é o **egg Java 21** com a inicialização `java -jar ${STARTUP_FILE}`
e `STARTUP_FILE=app.jar`.

### Erro `Unable to access jarfile /home/container/app.jar`
Esse erro vem do painel, não do bot: o arquivo que o comando de inicialização aponta não existe no
servidor. Confira, nesta ordem:
1. **O arquivo foi enviado?** O File Manager do painel precisa mostrar `app.jar` na raiz.
2. **Nome diferente?** Se o arquivo enviado tem outro nome, ajuste a variável `STARTUP_FILE` na aba
   **Startup** do painel para esse nome, ou renomeie o arquivo para `app.jar`.
3. **Está em subpasta?** `target/app.jar` não serve; mova para a raiz.
4. **Windows esconde extensões?** `app.jar.jar` acontece quando a extensão é adicionada duas vezes —
   ative a exibição de extensões e confirme o nome real.

Depois de o jar subir, preencha os segredos nas variáveis de ambiente do painel ou envie um `.env` para
a raiz do servidor — o app lê o `.env` do diretório de trabalho, e variáveis do painel têm prioridade.

## Configuração necessária
O `.env.example` já contém os valores não secretos informados:
- Discord Client ID: `1578991652738179153`
- Discord Public Key: `537de65b…94f8fe` (reservada para validação de interações HTTP; este projeto usa gateway do Discord).
- Supabase URL: `https://rwwbyewudrivesmpcqbf.supabase.co`

O aplicativo lê variáveis de ambiente do processo e, quando o arquivo `.env` existir no diretório de execução, também os valores dele (o ambiente do processo sempre tem prioridade).

### Token do bot
O token **não fica neste repositório**. Ele é lido de `DISCORD_BOT_TOKEN` no ambiente onde o bot roda (`.env` local, painel do host ou secret do GitHub Actions).

Isso é intencional: o repositório é público e o Discord revoga automaticamente qualquer token encontrado em repositório público. Qualquer token que já tenha sido commitado, enviado por chat ou colado em um ZIP deve ser considerado comprometido — gere outro em **Developer Portal → Bot → Reset Token** e use o novo apenas no ambiente de execução.

### 1. Supabase
No SQL Editor, execute `supabase/schema.sql`. Em Project Settings > API, copie a `service_role` key para `SUPABASE_SERVICE_ROLE_KEY`. Ela só pode ficar no servidor.

### 2. Discord
No Developer Portal:
1. Gere (ou confirme) o token do bot e preencha `DISCORD_BOT_TOKEN` apenas no ambiente de execução.
2. Confirme que o Client ID é o da aplicação indicada.
3. Convide o bot com `bot` e `applications.commands`.
4. Para o painel, crie OAuth2 redirect: `https://SEU_DOMINIO/painel/callback`; preencha `DISCORD_CLIENT_SECRET`.

### 3. GitHub OAuth
Crie uma OAuth App no GitHub. Callback: `https://SEU_DOMINIO/auth/github/callback`. Preencha `GITHUB_CLIENT_ID` e `GITHUB_CLIENT_SECRET`. O escopo `repo` permite acesso aos repositórios privados autorizados pelo usuário; explique isso aos usuários antes do login.

### 4. Chaves e servidor
```bash
cp .env.example .env
openssl rand -hex 32   # TOKEN_ENCRYPTION_KEY
```
Gere também um `SESSION_SECRET` longo e aleatório. Preencha `BASE_URL` com domínio HTTPS público, `GITHUB_CALLBACK_URL` e demais segredos. Defina `ADMIN_DISCORD_IDS` com IDs Discord dos administradores (não há administrador presumido).
```bash
mvn package
java -jar target/app.jar
```
O `mvn package` gera `target/app.jar` (nome fixo, definido em `pom.xml`).
O serviço precisa ficar online e acessível pela internet para OAuth. O `.env` da raiz do repositório
traz apenas os valores públicos; os segredos vão na aba **Ambiente** do painel ou no `.env` do servidor —
nunca commite os segredos.

Se o token estiver inválido, o processo continua de pé e o erro aparece no log — o painel HTTP segue acessível para diagnóstico.

## Fluxo de alteração
1. Usuário conecta o próprio GitHub com `/login`.
2. Usuário solicita a ação pelo comando `/solicitar-*`.
3. Administrador autorizado consulta `/admin-pendentes`.
4. Admin aprova com `/admin-aprovar id` ou recusa com `/admin-recusar id`.
5. O bot executa a ação e envia o link por DM ao solicitante.

O bot nunca executa uma alteração apenas porque alguém digitou o comando de solicitação.

## Painel
Abra `https://SEU_DOMINIO/painel` e entre com uma conta Discord que esteja em `ADMIN_DISCORD_IDS`. O painel expõe um resumo JSON de usuários, pedidos e atividades.

## Estrutura do projeto
- `src/main/java/devforge/discord` — comandos e mensagens do Discord (JDA).
- `src/main/java/devforge/github` — GitHub REST (listar repositórios, ler e gravar arquivos).
- `src/main/java/devforge/db` — cliente PostgREST do Supabase e operações de dados.
- `src/main/java/devforge/web` — `/health`, OAuth GitHub e painel administrativo.
- `src/main/java/devforge/crypto` — cifragem AES-256-GCM dos tokens GitHub.
- `supabase/schema.sql` — tabelas do banco.

## Limitações e recomendações antes de produção
- O painel é um painel administrativo inicial, não um editor visual completo.
- O conteúdo de arquivo é enviado como opção de comando; para arquivos grandes, implemente upload de anexo.
- O OAuth GitHub usa o escopo `repo`, que é amplo. Para produção com menor privilégio, migre para GitHub App com permissões por repositório.
- Adicione política de privacidade, fluxo de desconexão/exclusão de dados e mais testes automatizados antes de abrir a usuários externos.
- Configure backup e retenção para logs; nunca registre tokens.
- A `service_role` ignora RLS e deve existir somente no backend.
