# DEVFORGE BOT — CONFIGURAÇÃO INICIAL

Este projeto contém o código do bot Discord em Java (Spring Boot + JDA), integração GitHub OAuth,
integração Supabase, pedidos de alteração com aprovação administrativa e painel web inicial.

## Já preenchido
- Discord Client ID: `1578991652738179153`
- Discord Public Key: configurada no exemplo (não é token de login)
- Supabase URL: `https://rwwbyewudrivesmpcqbf.supabase.co`

As cinco tabelas do bot já foram criadas e verificadas no projeto Supabase `Dev bot`.
O arquivo `supabase/schema.sql` acompanha o projeto como referência.

## O que ainda precisa ser configurado
Por segurança, os segredos ficam vazios:
- `DISCORD_BOT_TOKEN`: token do bot, preenchido **somente** no ambiente de execução.
- `SUPABASE_SERVICE_ROLE_KEY`: chave secreta do Supabase, somente no servidor.
- `GITHUB_CLIENT_ID` e `GITHUB_CLIENT_SECRET`: credenciais de uma GitHub OAuth App.
- `DISCORD_CLIENT_SECRET`: segredo OAuth da aplicação Discord para o painel.
- `TOKEN_ENCRYPTION_KEY` e `SESSION_SECRET`: chaves aleatórias locais.
- `BASE_URL` e callbacks: endereço HTTPS do servidor onde o bot/painel ficará hospedado.
- `ADMIN_DISCORD_IDS`: IDs dos administradores, se houver.

**Atenção:** qualquer token Discord compartilhado anteriormente deve ser considerado comprometido e revogado.
Ele não está no repositório e não deve ser commitado. Não cole tokens em chat, prints ou arquivos públicos.

## Configurar no Android ou computador
1. Clone o repositório.
2. Faça uma cópia de `.env.example` com o nome `.env`.
3. Abra `.env` em um editor de texto e preencha os campos secretos diretamente no seu dispositivo/servidor.
4. Não compartilhe o `.env`, não envie para GitHub e não publique capturas com os valores.
5. Instale o JDK 21 e o Maven 3.9+, compile com `mvn package` e execute
   `java -jar target/devforge-discord-bot-2.0.0.jar` em um ambiente que suporte Java 21.

## GitHub OAuth
Crie uma OAuth App no GitHub e use como callback:
`https://SEU-DOMINIO/auth/github/callback`

O endereço real só pode ser definido depois que você escolher onde hospedar o serviço.
A integração usa permissões amplas de repositório (`repo`); autorize somente se compreender esse acesso.

## Discord
No Developer Portal, confira o Client ID, gere um token se decidir executar o bot,
e convide a aplicação com as permissões `bot` e `applications.commands`.
O token deve existir apenas no `.env` do ambiente que executa o bot.

## Supabase
O projeto `Dev bot` já recebeu as tabelas:
`users`, `request_logs`, `oauth_states`, `project_requests`, `activity_logs`.
As tabelas estão com RLS habilitado. A chave `service_role` deve ficar exclusivamente no backend.

## Limites desta versão
- O painel é um painel administrativo inicial com resumo JSON, não um editor visual completo.
- O projeto precisa ser hospedado em um ambiente com Java 21 para ficar online continuamente.
- Não inclua segredos em prints, mensagens, repositórios ou arquivos públicos.
