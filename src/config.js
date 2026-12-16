require("dotenv").config();

const REQUIRED = [
  "DISCORD_BOT_TOKEN",
  "DISCORD_CLIENT_ID",
  "DISCORD_CLIENT_SECRET",
  "SUPABASE_URL",
  "SUPABASE_SERVICE_ROLE_KEY",
  "GITHUB_CLIENT_ID",
  "GITHUB_CLIENT_SECRET",
  "GITHUB_CALLBACK_URL",
  "TOKEN_ENCRYPTION_KEY",
  "BASE_URL",
  "SESSION_SECRET"
];

const missing = REQUIRED.filter((key) => !process.env[key]);
if (missing.length) {
  throw new Error(`Variáveis ausentes no .env: ${missing.join(", ")}`);
}

if (!/^[a-fA-F0-9]{64}$/.test(process.env.TOKEN_ENCRYPTION_KEY)) {
  throw new Error("TOKEN_ENCRYPTION_KEY precisa ter 64 caracteres hexadecimais.");
}

const adminIds = (process.env.ADMIN_DISCORD_IDS || "")
  .split(",")
  .map((id) => id.trim())
  .filter(Boolean);

module.exports = {
  ...process.env,
  BASE_URL: process.env.BASE_URL.replace(/\/+$/, ""),
  PORT: Number(process.env.PORT) || 3000,
  ADMIN_IDS: new Set(adminIds)
};
