#!/usr/bin/env node
'use strict';

/*
 * Inicializador para painéis de hospedagem que sobem o servidor com `node index.js`
 * (egg Node.js do Pterodactyl/parkervcp). O bot é Java/Spring Boot, então este arquivo:
 *   1. garante um Java 21+ (usa o do sistema ou baixa um JRE Temurin para .jre/, uma única vez);
 *   2. localiza o app.jar (raiz do servidor ou target/app.jar);
 *   3. inicia `java -jar app.jar`, repassando sinais e código de saída.
 * Se o painel permitir, prefira o egg Java 21 com `java -jar ${STARTUP_FILE}` (veja README.md).
 */

const { spawn, spawnSync } = require('node:child_process');
const { Readable } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = __dirname;
const RUNTIME_DIR = path.join(ROOT, '.jre');
const JAR_CANDIDATES = [path.join(ROOT, 'app.jar'), path.join(ROOT, 'target', 'app.jar')];
const MIN_JAVA = 21;

function log(message) {
  console.log('[DevForge] ' + message);
}

function fail(message) {
  console.error('\n[DevForge] ' + message + '\n');
  process.exit(1);
}

function javaVersion(javaBin) {
  const result = spawnSync(javaBin, ['-version'], { encoding: 'utf8' });
  if (result.error || result.status !== 0) {
    return 0;
  }
  const match = ((result.stderr || '') + (result.stdout || '')).match(/version "(\d+)/);
  return match ? Number(match[1]) : 0;
}

function findLocalJava() {
  if (!fs.existsSync(RUNTIME_DIR)) {
    return null;
  }
  for (const entry of fs.readdirSync(RUNTIME_DIR)) {
    const candidate = path.join(RUNTIME_DIR, entry, 'bin', 'java');
    if (fs.existsSync(candidate)) {
      return candidate;
    }
  }
  return null;
}

async function installJava() {
  const arch = { x64: 'x64', arm64: 'aarch64' }[process.arch];
  if (!arch) {
    fail(`Arquitetura não suportada: ${process.arch}. Use o egg Java 21 no painel.`);
  }

  const url = `https://api.adoptium.net/v3/binary/latest/${MIN_JAVA}/ga/linux/${arch}/jre/hotspot/normal/eclipse`;
  const archive = path.join(RUNTIME_DIR, 'jre.tar.gz');

  fs.mkdirSync(RUNTIME_DIR, { recursive: true });
  log(`Java não encontrado. Baixando JRE ${MIN_JAVA} (uma única vez, pode levar alguns minutos)...`);

  const response = await fetch(url);
  if (!response.ok) {
    fail(`Falha ao baixar o Java (HTTP ${response.status}). Use o egg Java 21 no painel.`);
  }
  await pipeline(Readable.fromWeb(response.body), fs.createWriteStream(archive));

  const extract = spawnSync('tar', ['-xzf', archive, '-C', RUNTIME_DIR], { encoding: 'utf8' });
  fs.rmSync(archive, { force: true });
  if (extract.error || extract.status !== 0) {
    fail('Falha ao extrair o Java baixado. Use o egg Java 21 no painel.');
  }

  const javaBin = findLocalJava();
  if (!javaBin) {
    fail('Java baixado, mas o executável não foi encontrado. Use o egg Java 21 no painel.');
  }
  return javaBin;
}

async function resolveJava() {
  const local = findLocalJava();
  if (local && javaVersion(local) >= MIN_JAVA) {
    return local;
  }
  if (javaVersion('java') >= MIN_JAVA) {
    return 'java';
  }
  return installJava();
}

function resolveJar() {
  for (const candidate of JAR_CANDIDATES) {
    if (fs.existsSync(candidate)) {
      return candidate;
    }
  }
  fail(
    'app.jar não encontrado. Envie o arquivo para a raiz do servidor com o nome app.jar ' +
      '(baixe em Actions > Build app.jar, ou rode "mvn package" e envie target/app.jar). ' +
      'Veja o README.md, seção "Hospedagem em painel".'
  );
}

async function main() {
  const jar = resolveJar();
  const javaBin = await resolveJava();
  log(`Iniciando ${path.basename(jar)} com ${javaBin}...`);

  const child = spawn(javaBin, ['-XX:MaxRAMPercentage=70.0', '-jar', jar, ...process.argv.slice(2)], {
    stdio: 'inherit',
    env: process.env,
  });

  let stopping = false;
  for (const signal of ['SIGINT', 'SIGTERM']) {
    process.on(signal, () => {
      stopping = true;
      child.kill(signal);
    });
  }

  // Parada pedida pelo painel encerra com 0; falha real do bot repassa o código para o painel reiniciar.
  child.on('exit', (code, signal) => process.exit(stopping ? 0 : signal ? 1 : code ?? 0));
  child.on('error', (error) => fail(`Não foi possível iniciar o Java: ${error.message}`));
}

main().catch((error) => fail(error.message));
