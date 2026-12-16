require("./config"); // garante o .env carregado independentemente da ordem dos requires
const crypto = require("node:crypto");

const key = Buffer.from(process.env.TOKEN_ENCRYPTION_KEY, "hex");

function encrypt(value) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv);
  const body = Buffer.concat([cipher.update(value, "utf8"), cipher.final()]);
  return [iv, cipher.getAuthTag(), body].map((part) => part.toString("base64")).join(".");
}

function decrypt(value) {
  const parts = String(value || "").split(".");
  if (parts.length !== 3) {
    throw new Error("Token GitHub armazenado em formato inválido. Utilize /login novamente.");
  }
  const [iv, tag, body] = parts;
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, Buffer.from(iv, "base64"));
  decipher.setAuthTag(Buffer.from(tag, "base64"));
  return Buffer.concat([decipher.update(Buffer.from(body, "base64")), decipher.final()]).toString("utf8");
}

module.exports = { encrypt, decrypt };
