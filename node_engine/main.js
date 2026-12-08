/**
 * WAudioSticker v17.0.1 — Stable standalone WhatsApp engine (Node.js Mobile + Baileys)
 * - Protegido con uncaughtException/unhandledRejection para no caerse nunca
 * - Log persistente en stiksound_engine.log + endpoint GET /logs
 * - Mutex de reconexión para evitar sockets duplicados
 * - Envío estable de stickers estáticos y stickers con sonido
 */
const nodeCrypto = require('crypto');
if (!globalThis.crypto) {
  globalThis.crypto = nodeCrypto.webcrypto;
}

const http = require('http');
const fs = require('fs');
const path = require('path');
const { pipeline: streamPipeline } = require('stream/promises');

const PORT = 8787;
const DATA_DIR = process.env.STIKSOUND_DATA_DIR || __dirname;
const os = require('os');
const AUTH_DIR = path.join(DATA_DIR, 'wa_auth');
const APP_TMP = path.join(DATA_DIR, 'tmp');
const LOG_FILE = path.join(DATA_DIR, 'stiksound_engine.log');
const SETTINGS_FILE = path.join(DATA_DIR, 'bot-settings.json');
fs.mkdirSync(AUTH_DIR, { recursive: true });
fs.mkdirSync(APP_TMP, { recursive: true });
process.env.TMPDIR = APP_TMP;
process.env.TMP = APP_TMP;
process.env.TEMP = APP_TMP;
os.tmpdir = () => APP_TMP;

const logLines = [];
function logEngine(msg) {
  const line = `[${new Date().toISOString().slice(11, 23)}] ${msg}`;
  logLines.push(line);
  while (logLines.length > 500) logLines.shift();
  try { fs.writeFileSync(LOG_FILE, logLines.join('\n') + '\n', 'utf8'); } catch (_) {}
}

process.on('uncaughtException', (err) => {
  logEngine('UNCAUGHT: ' + (err && err.stack ? err.stack : String(err)));
});
process.on('unhandledRejection', (reason) => {
  logEngine('UNHANDLED: ' + (reason && reason.stack ? reason.stack : String(reason)));
});

let sock = null;
let reconnecting = false;
let reconnectTimer = null;
let reconnectAttempt = 0;
let manualDisconnect = false;
const sentMessagesCache = new Map();

function hasRegisteredAuth() {
  try {
    const file = path.join(AUTH_DIR, 'creds.json');
    if (!fs.existsSync(file)) return false;
    const saved = JSON.parse(fs.readFileSync(file, 'utf8'));
    return Boolean(saved && saved.registered);
  } catch (_) {
    return false;
  }
}

function scheduleWhatsAppReconnect(reason, immediate = false) {
  if (manualDisconnect || reconnectTimer || !hasRegisteredAuth()) return;
  const exponent = Math.min(reconnectAttempt, 5);
  const delayMs = immediate ? 1000 : Math.min(60000, 2500 * (2 ** exponent));
  if (!immediate) reconnectAttempt = Math.min(reconnectAttempt + 1, 6);
  logEngine(`[WA][RECONNECT] Retrying in ${delayMs}ms (${reason || 'no detail'}). attempt=${reconnectAttempt}`);
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    if (manualDisconnect || !hasRegisteredAuth()) return;
    initWhatsApp(null).catch((e) => {
      logEngine('[WA][RECONNECT] Initialization failed: ' + (e && e.message ? e.message : String(e)));
      scheduleWhatsAppReconnect('initialization failed', false);
    });
  }, delayMs);
  if (reconnectTimer && typeof reconnectTimer.unref === 'function') reconnectTimer.unref();
}
const savedSettings = (() => {
  try { return JSON.parse(fs.readFileSync(SETTINGS_FILE, 'utf8')) || {}; } catch (_) { return {}; }
})();

let state = {
  connected: false,
  connecting: false,
  jid: null,
  pairingCode: null,
  lastError: null,
  // Persisted: if the user left the bot enabled, it stays enabled when the engine restarts.
  botModeEnabled: savedSettings.botModeEnabled === true,
  botHandledCount: 0,
  hdInProgress: false,
  linked: false,
  lastDisconnectCode: null,
  lastConnectedAt: null
};

function saveSettings() {
  try {
    fs.writeFileSync(SETTINGS_FILE, JSON.stringify({
      botModeEnabled: state.botModeEnabled
    }), 'utf8');
  } catch (e) {
    logEngine('Error saving bot settings: ' + e.message);
  }
}

let _baileysMod = null;
async function loadBaileys() {
  if (!_baileysMod) {
    const ns = await import('@whiskeysockets/baileys');
    // Baileys 6.x es CommonJS: con import() dinámico ns.default es TODO module.exports (un objeto)
    // y la función real queda en ns.makeWASocket / ns.default.default. Normalizamos.
    const cjs = (ns.default && typeof ns.default === 'object') ? ns.default : {};
    const factory = [ns.makeWASocket, cjs.makeWASocket, cjs.default, ns.default].find((f) => typeof f === 'function');
    if (!factory) throw new Error('makeWASocket not found in @whiskeysockets/baileys');
    _baileysMod = Object.assign({}, cjs, ns, { default: factory, makeWASocket: factory });
    // Fix vinculación por código: Baileys 6.7.8 envía companion_platform_id = "49" (código ASCII de "1").
    // WhatsApp ahora ignora ese companion_hello y el teléfono muestra "Couldn't link device".
    // Se envía el número real del tipo de plataforma (Chrome = "1"), como hace whatsmeow.
    try {
      const gen = require('@whiskeysockets/baileys/lib/Utils/generics');
      const { proto: waProto } = require('@whiskeysockets/baileys/WAProto');
      gen.getPlatformId = (browser) => {
        const t = waProto.DeviceProps.PlatformType[String(browser || '').toUpperCase()];
        return t ? String(t) : '1';
      };
      logEngine('getPlatformId patch applied (Chrome=' + gen.getPlatformId('Chrome') + ')');
    } catch (e) {
      logEngine('Warning: could not apply getPlatformId patch: ' + e.message);
    }
  }
  return _baileysMod;
}

// Versión de WhatsApp Web de respaldo (solo si no se puede leer la versión en vivo).
const WA_FALLBACK_VERSION = [2, 3000, 1057098192];

function fetchWaWebVersionLive(timeoutMs = 8000, depth = 0, url = 'https://web.whatsapp.com/sw.js') {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v) => { if (!done) { done = true; resolve(v); } };
    try {
      const req = require('https').get(url, {
        headers: {
          'sec-fetch-site': 'none',
          'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
        },
        timeout: timeoutMs
      }, (res) => {
        if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && depth < 3) {
          res.resume();
          fetchWaWebVersionLive(timeoutMs, depth + 1, new URL(res.headers.location, url).toString()).then(finish);
          return;
        }
        if (res.statusCode !== 200) { res.resume(); finish(null); return; }
        let data = '';
        res.setEncoding('utf8');
        res.on('data', (c) => { data += c; if (data.length > 4e6) { req.destroy(); finish(null); } });
        res.on('end', () => {
          const m = data.match(/\\?"client_revision\\?":\s*(\d+)/);
          finish(m ? [2, 3000, Number(m[1])] : null);
        });
        res.on('error', () => finish(null));
      });
      req.on('timeout', () => { req.destroy(); finish(null); });
      req.on('error', () => finish(null));
    } catch (_) { finish(null); }
  });
}

async function initWhatsApp(phoneForPairing) {
  if (reconnectTimer) clearTimeout(reconnectTimer);
  reconnectTimer = null;
  if (phoneForPairing) {
    manualDisconnect = false;
    reconnectAttempt = 0;
  }
  if (manualDisconnect && !phoneForPairing) {
    logEngine('Reconnect skipped: the user unlinked the number.');
    return null;
  }
  if (reconnecting && !phoneForPairing) {
    logEngine('Reconnect already in progress, skipping duplicate.');
    return null;
  }
  reconnecting = true;
  try {
    const baileys = await loadBaileys();
    await loadCoelhoModule().catch((e) => logEngine('Coelho init warning: ' + e.message));
    const makeWASocket = baileys.default || baileys.makeWASocket;
    const {
      useMultiFileAuthState,
      makeCacheableSignalKeyStore,
      fetchLatestBaileysVersion,
      fetchLatestWaWebVersion,
      DisconnectReason,
      Browsers
    } = baileys;

    const pinoMod = await import('pino').catch(() => null);
    const pino = pinoMod ? (pinoMod.default || pinoMod) : (() => ({
      level: 'silent', trace() {}, debug() {}, info() {}, warn() {}, error() {}, fatal() {}, child() { return this; }
    }));

    if (sock) {
      try { sock.ev.removeAllListeners(); sock.end(undefined); } catch (_) {}
      sock = null;
    }

    if (phoneForPairing) {
      logEngine('Starting new pairing for ' + phoneForPairing);
      try { fs.rmSync(AUTH_DIR, { recursive: true, force: true }); } catch (_) {}
      fs.mkdirSync(AUTH_DIR, { recursive: true });
    }

    state.connecting = true;
    state.connected = false;
    state.lastError = null;

    const { state: authState, saveCreds } = await useMultiFileAuthState(AUTH_DIR);
    state.linked = Boolean(authState.creds && authState.creds.registered);

    // Fix vinculación: fetchLatestWaWebVersion() de Baileys 6.7.8 usa /check-update, que hoy devuelve
    // una versión antigua (2.2413.x) y WhatsApp rechaza vincular ("Couldn't link device").
    // Se lee client_revision en vivo desde web.whatsapp.com/sw.js; nunca se usa el resultado de Baileys.
    let version = WA_FALLBACK_VERSION;
    let versionSource = 'respaldo';
    try {
      const live = await fetchWaWebVersionLive();
      if (live) { version = live; versionSource = 'web.whatsapp.com/sw.js'; }
    } catch (e) {
      logEngine('WA Web version warning: ' + e.message);
    }
    logEngine('WA Web version used: ' + version.join('.') + ' (' + versionSource + ')');

    const canonicalBrowser = (Browsers && typeof Browsers.ubuntu === 'function')
      ? Browsers.ubuntu('Chrome')
      : ['Ubuntu', 'Chrome', '20.0.04'];

    const retryMap = new Map();
    const msgRetryCounterCache = {
      get: (k) => retryMap.get(k),
      set: (k, v) => retryMap.set(k, v),
      del: (k) => retryMap.delete(k),
      flushAll: () => retryMap.clear()
    };

    const silentLogger = pino({ level: 'silent' });
    const cachedAuth = (typeof makeCacheableSignalKeyStore === 'function')
      ? { creds: authState.creds, keys: makeCacheableSignalKeyStore(authState.keys, silentLogger) }
      : authState;

    sock = makeWASocket({
      version,
      auth: cachedAuth,
      logger: silentLogger,
      printQRInTerminal: false,
      browser: canonicalBrowser,
      keepAliveIntervalMs: 20000,
      connectTimeoutMs: 45000,
      defaultQueryTimeoutMs: 60000,
      syncFullHistory: false,
      markOnlineOnConnect: false,
      msgRetryCounterCache,
      getMessage: async (key) => {
        const id = key && key.id;
        const cached = id ? sentMessagesCache.get(id) : undefined;
        logEngine(`[RETRY] getMessage(${id || '?'}) -> ${cached ? 'HIT' : 'MISS'}`);
        return cached;
      }
    });

    function cacheSentMsg(id, msg) {
      if (!id || !msg) return;
      sentMessagesCache.set(id, msg);
      if (sentMessagesCache.size > 400) {
        const oldest = sentMessagesCache.keys().next().value;
        sentMessagesCache.delete(oldest);
      }
    }

    // Interceptar relayMessage y sendMessage para evitar "Esperando mensaje..." en reintentos Signal
    const origRelay = sock.relayMessage.bind(sock);
    sock.relayMessage = async (jid, message, opts = {}) => {
      const hasMedia = Boolean(message && (message.stickerMessage || message.imageMessage || message.videoMessage || message.audioMessage || message.documentMessage));
      if (hasMedia) await refreshSignalSessionBeforeSend(jid);
      if (opts && opts.messageId && message) cacheSentMsg(opts.messageId, message);
      const msgId = await origRelay(jid, message, opts);
      cacheSentMsg((opts && opts.messageId) || msgId, message);
      return msgId;
    };
    const origSendMessage = sock.sendMessage.bind(sock);
    sock.sendMessage = async (jid, content, opts) => {
      const hasMedia = Boolean(content && (content.sticker || content.image || content.video || content.audio || content.document));
      if (hasMedia) await refreshSignalSessionBeforeSend(jid);
      const sent = await origSendMessage(jid, content, opts);
      if (sent && sent.key && sent.key.id && sent.message) {
        cacheSentMsg(sent.key.id, sent.message);
      }
      return sent;
    };

    sock.ev.on('creds.update', async () => {
      state.linked = Boolean(authState.creds && authState.creds.registered);
      try { await saveCreds(); } catch (e) { logEngine('Error saveCreds: ' + e.message); }
    });

    // Helper HTTP hacia el worker multimedia nativo de Kotlin (127.0.0.1:8788)
    function callLocalMediaWorker(endpoint, payloadObj, timeoutMs = 90000) {
      return new Promise((resolve, reject) => {
        const data = JSON.stringify(payloadObj);
        const req = http.request({
          hostname: '127.0.0.1',
          port: 8788,
          path: endpoint,
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(data) },
          timeout: timeoutMs
        }, (res) => {
          let raw = '';
          res.on('data', (c) => (raw += c));
          res.on('end', () => {
            try {
              const parsed = JSON.parse(raw || '{}');
              if (res.statusCode >= 200 && res.statusCode < 300 && parsed.ok) resolve(parsed);
              else reject(new Error(parsed.error || ('Worker HTTP ' + res.statusCode)));
            } catch (e) { reject(e); }
          });
        });
        req.on('error', reject);
        req.on('timeout', () => { req.destroy(); reject(new Error('Timeout en worker multimedia')); });
        req.write(data);
        req.end();
      });
    }

    // Estado temporal para flujo !sa (imagen esperando audio por 90s)
    const pendingAudioForImage = new Map();
    const botSentIds = new Set();
    function trackBotSent(res) {
      try {
        const id = res && res.key && res.key.id;
        if (id) {
          botSentIds.add(id);
          if (botSentIds.size > 250) {
            const first = botSentIds.values().next().value;
            botSentIds.delete(first);
          }
        }
      } catch (_) {}
    }

    function unwrapMessage(raw) {
      let cur = raw;
      for (let i = 0; i < 8 && cur; i++) {
        if (cur.ephemeralMessage?.message) { cur = cur.ephemeralMessage.message; continue; }
        if (cur.viewOnceMessage?.message) { cur = cur.viewOnceMessage.message; continue; }
        if (cur.viewOnceMessageV2?.message) { cur = cur.viewOnceMessageV2.message; continue; }
        if (cur.viewOnceMessageV2Extension?.message) { cur = cur.viewOnceMessageV2Extension.message; continue; }
        if (cur.documentWithCaptionMessage?.message) { cur = cur.documentWithCaptionMessage.message; continue; }
        if (cur.editedMessage?.message) { cur = cur.editedMessage.message; continue; }
        break;
      }
      return cur;
    }

    // Clasifica tanto los mensajes multimedia normales como los archivos enviados
    // como documento. Se prioriza el MIME; si WhatsApp usa octet-stream, se usa
    // la extensión original del nombre de archivo.
    const BOT_IMAGE_EXTS = new Set(['.jpg', '.jpeg', '.png', '.webp', '.bmp', '.gif', '.heic', '.heif', '.tif', '.tiff']);
    const BOT_VIDEO_EXTS = new Set(['.mp4', '.m4v', '.mov', '.3gp', '.3g2', '.mkv', '.webm', '.avi', '.mpeg', '.mpg', '.ts', '.m2ts']);
    const BOT_AUDIO_EXTS = new Set(['.mp3', '.m4a', '.aac', '.ogg', '.oga', '.opus', '.wav', '.flac', '.amr', '.wma']);
    const BOT_MIME_EXTS = {
      'image/jpeg': '.jpg', 'image/png': '.png', 'image/webp': '.webp', 'image/gif': '.gif',
      'image/bmp': '.bmp', 'image/heic': '.heic', 'image/heif': '.heif',
      'video/mp4': '.mp4', 'video/quicktime': '.mov', 'video/3gpp': '.3gp',
      'video/webm': '.webm', 'video/x-matroska': '.mkv',
      'audio/mpeg': '.mp3', 'audio/mp3': '.mp3', 'audio/mp4': '.m4a',
      'audio/aac': '.aac', 'audio/ogg': '.ogg', 'audio/opus': '.opus',
      'audio/wav': '.wav', 'audio/x-wav': '.wav', 'audio/flac': '.flac',
      'audio/amr': '.amr', 'audio/x-aac': '.aac', 'audio/x-ms-wma': '.wma',
      'application/ogg': '.ogg', 'application/x-ogg': '.ogg'
    };

    function classifyBotMedia(content) {
      if (!content || typeof content !== 'object') return null;
      if (content.imageMessage) {
        const part = content.imageMessage;
        return { kind: 'image', mimeType: String(part.mimetype || 'image/jpeg').toLowerCase(), fileName: '', isGifFile: false, silent: false };
      }
      if (content.videoMessage) {
        const part = content.videoMessage;
        return { kind: 'video', mimeType: String(part.mimetype || 'video/mp4').toLowerCase(), fileName: '', isGifFile: false, silent: Boolean(part.gifPlayback) };
      }
      if (content.audioMessage) {
        const part = content.audioMessage;
        return { kind: 'audio', mimeType: String(part.mimetype || 'audio/ogg').toLowerCase(), fileName: String(part.fileName || ''), isGifFile: false, silent: false };
      }
      if (content.documentMessage) {
        const part = content.documentMessage;
        const mimeType = String(part.mimetype || '').split(';')[0].trim().toLowerCase();
        const fileName = String(part.fileName || part.title || '');
        const ext = path.extname(path.basename(fileName)).toLowerCase();
        let kind = null;
        if (mimeType === 'image/gif' || (ext === '.gif' && (!mimeType || mimeType === 'application/octet-stream' || mimeType === 'binary/octet-stream'))) {
          kind = 'gif';
        } else if (mimeType.startsWith('image/')) {
          kind = 'image';
        } else if (mimeType.startsWith('video/')) {
          kind = 'video';
        } else if (mimeType.startsWith('audio/') || mimeType === 'application/ogg' || mimeType === 'application/x-ogg') {
          kind = 'audio';
        } else if (BOT_IMAGE_EXTS.has(ext)) {
          kind = ext === '.gif' ? 'gif' : 'image';
        } else if (BOT_VIDEO_EXTS.has(ext)) {
          kind = 'video';
        } else if (BOT_AUDIO_EXTS.has(ext)) {
          kind = 'audio';
        }
        if (!kind) return null;
        return { kind, mimeType, fileName, isGifFile: kind === 'gif', silent: kind === 'gif' };
      }
      return null;
    }

    function botMediaExtension(media) {
      const ext = path.extname(path.basename(String(media?.fileName || ''))).toLowerCase();
      if (BOT_IMAGE_EXTS.has(ext) || BOT_VIDEO_EXTS.has(ext) || BOT_AUDIO_EXTS.has(ext)) return ext;
      const mime = String(media?.mimeType || '').split(';')[0].trim().toLowerCase();
      if (BOT_MIME_EXTS[mime]) return BOT_MIME_EXTS[mime];
      if (media?.kind === 'gif') return '.gif';
      if (media?.kind === 'video') return '.mp4';
      if (media?.kind === 'audio') return '.m4a';
      return '.jpg';
    }

    // Public bot: !s, !sp, !sa, !mute, !sc, !hd, !ping, !commands (works in self chats, groups, @lid and disappearing messages)
    sock.ev.on('messages.upsert', async ({ messages, type }) => {
      if (!state.botModeEnabled) return;
      if (type !== 'notify' && type !== 'append') return;
      if (!Array.isArray(messages)) return;

      for (const m of messages) {
        try {
          if (!m || !m.message || !m.key) continue;
          if (m.key.id && botSentIds.has(m.key.id)) continue;
          const remoteJid = m.key.remoteJid;
          if (!remoteJid || remoteJid === 'status@broadcast') continue;
          const senderKey = (m.key.participant || remoteJid) + '|' + remoteJid;

          const msgContent = unwrapMessage(m.message);
          if (!msgContent) continue;

          const currentMediaInfo = classifyBotMedia(msgContent);
          const caption = (
            msgContent.conversation ||
            msgContent.extendedTextMessage?.text ||
            msgContent.imageMessage?.caption ||
            msgContent.videoMessage?.caption ||
            msgContent.documentMessage?.caption ||
            msgContent.audioMessage?.caption ||
            ''
          ).trim().toLowerCase();

          // Paso 2 del comando !sa: audio o nota de voz tras enviar la imagen
          if (currentMediaInfo?.kind === 'audio' && pendingAudioForImage.has(senderKey)) {
            const pending = pendingAudioForImage.get(senderKey);
            pendingAudioForImage.delete(senderKey);
            clearTimeout(pending.timer);
            const baileys = await loadBaileys();
            const { downloadMediaMessage } = baileys;
            const tmpAud = path.join(APP_TMP, `bot_aud_${Date.now()}${botMediaExtension(currentMediaInfo)}`);
            let outWebpPath = null;
            let outAudioPath = null;
            try {
              const audBuf = await downloadMediaMessage({ key: m.key, message: msgContent }, 'buffer', {}, { reuploadRequest: sock.updateMediaMessage });
              fs.writeFileSync(tmpAud, audBuf);
              const converted = await callLocalMediaWorker('/convert-image-audio', {
                imagePath: pending.imagePath,
                audioPath: tmpAud
              });
              outWebpPath = converted.webpPath;
              outAudioPath = converted.audioPath;
              const webpBuf = fs.readFileSync(outWebpPath);
              const opusBuf = fs.readFileSync(outAudioPath);
              await sendSoundSticker(remoteJid, webpBuf, opusBuf, false, Number(converted.durationSec) || 10);
              state.botHandledCount++;
              logEngine(`[BOT] !sa (image + audio) sent to ${remoteJid}`);
            } finally {
              for (const f of [pending.imagePath, tmpAud, outWebpPath, outAudioPath]) {
                try { if (f && fs.existsSync(f)) fs.unlinkSync(f); } catch (_) {}
              }
            }
            continue;
          }

          if (caption === '!commands' || caption === '!help') {
            const helpText = '*WAudioSticker Bot — Commands*\n\n• *!s* / *!sticker* → Photo, video or GIF to sticker\n• *!sp* / *!parts* → Split a video into 10s sticker parts\n• *!sp mute* → Split a video into muted 10s parts\n• *!sa* → Image + audio sticker\n• *!mute* → Animated sticker without audio\n• *!sc* → Circle sticker\n• *!hd* / *!video* → Document video back as a normal video, original quality and FPS\n• *!hd1080* → Same, but 2K/4K shrunk to 1080p60 (faster upload, WhatsApp HD)\n• *!ping* → Bot status\n• *!commands* → Show this command list\n\n⚠️ *Tip:* Send videos as *documents* to avoid WhatsApp compression and keep the original quality.';
            const r = await sock.sendMessage(remoteJid, { text: helpText }, { quoted: m });
            trackBotSent(r);
            continue;
          }
          if (caption === '!ping') {
            const r = await sock.sendMessage(remoteJid, { text: `🟢 *Bot active* — ${state.botHandledCount} stickers created` }, { quoted: m });
            trackBotSent(r);
            continue;
          }

          const cmdList = ['!sp', '!parts', '!series', '!s', '/s', '!sticker', '!sa', '!sc', '!mute', '!hd1080', '!1080', '!hd', '!video'];
          const matchedCmd = cmdList.find((c) => caption === c || caption.startsWith(c + ' '));
          if (!matchedCmd) continue;

          logEngine(`[BOT] Command ${matchedCmd} received in ${remoteJid}`);

          const ctxInfo =
            msgContent.extendedTextMessage?.contextInfo ||
            msgContent.imageMessage?.contextInfo ||
            msgContent.videoMessage?.contextInfo ||
            msgContent.documentMessage?.contextInfo ||
            msgContent.audioMessage?.contextInfo;
          const quotedRaw = ctxInfo?.quotedMessage ? unwrapMessage(ctxInfo.quotedMessage) : null;
          const quotedKey = {
            remoteJid,
            fromMe: false,
            id: ctxInfo?.stanzaId || m.key.id,
            participant: ctxInfo?.participant || undefined
          };
          const quotedMediaInfo = classifyBotMedia(quotedRaw);
          const selectedMediaInfo = currentMediaInfo || quotedMediaInfo;
          const selectedMediaMessage = currentMediaInfo
            ? { key: m.key, message: msgContent }
            : (quotedMediaInfo ? { key: quotedKey, message: quotedRaw } : null);
          const isAnimatedMedia = selectedMediaInfo?.kind === 'video' || selectedMediaInfo?.kind === 'gif';
          const isVideoMedia = selectedMediaInfo?.kind === 'video';

          // Flujo !sa (Paso 1): guardar imagen temporal y pedir el audio
          if (matchedCmd === '!sa') {
            if (!selectedMediaMessage || selectedMediaInfo?.kind !== 'image') {
              const r = await sock.sendMessage(remoteJid, { text: 'Send or reply to an *image* (a JPG, PNG or WEBP document also works) with !sa to add audio to it.' }, { quoted: m });
              trackBotSent(r);
              continue;
            }
            const baileys = await loadBaileys();
            const { downloadMediaMessage } = baileys;
            const tmpImg = path.join(APP_TMP, `bot_sa_img_${Date.now()}${botMediaExtension(selectedMediaInfo)}`);
            const imgBuf = await downloadMediaMessage(selectedMediaMessage, 'buffer', {}, { reuploadRequest: sock.updateMediaMessage });
            fs.writeFileSync(tmpImg, imgBuf);
            if (pendingAudioForImage.has(senderKey)) {
              const old = pendingAudioForImage.get(senderKey);
              clearTimeout(old.timer);
              try { fs.unlinkSync(old.imagePath); } catch (_) {}
            }
            const timer = setTimeout(() => {
              pendingAudioForImage.delete(senderKey);
              try { if (fs.existsSync(tmpImg)) fs.unlinkSync(tmpImg); } catch (_) {}
            }, 90000);
            pendingAudioForImage.set(senderKey, { imagePath: tmpImg, timer });
            const r = await sock.sendMessage(remoteJid, {
              text: 'Image received ✅ Now send an *audio file, voice note, or audio document* (max. 10s) to combine it with the sticker.'
            }, { quoted: m });
            trackBotSent(r);
            continue;
          }

          // Flujo !hd / !video: devuelve el video ORIGINAL como mensaje de video, sin recodificar.
          if (matchedCmd === '!hd' || matchedCmd === '!video' || matchedCmd === '!hd1080' || matchedCmd === '!1080') {
            const downscale1080 = matchedCmd === '!hd1080' || matchedCmd === '!1080';
            if (!selectedMediaMessage || selectedMediaInfo?.kind !== 'video') {
              const r = await sock.sendMessage(remoteJid, {
                text: 'Send or reply to a *video* sent as a *document* with !hd to get it back as a normal video in original quality.'
              }, { quoted: m });
              trackBotSent(r);
              continue;
            }
            const HD_MAX_BYTES = 1024 * 1024 * 1024; // 1 GiB
            const docPart = selectedMediaMessage.message && selectedMediaMessage.message.documentMessage;
            const declaredLen = docPart && docPart.fileLength
              ? (typeof docPart.fileLength.toNumber === 'function' ? docPart.fileLength.toNumber() : Number(docPart.fileLength))
              : 0;
            if (declaredLen > HD_MAX_BYTES) {
              const r = await sock.sendMessage(remoteJid, { text: 'The file is over 1 GB; I cannot process it.' }, { quoted: m });
              trackBotSent(r);
              continue;
            }
            if (state.hdInProgress) {
              const r = await sock.sendMessage(remoteJid, {
                text: '⏳ An !hd video is still uploading. Large videos can take a long time on a slow connection — please wait for it to arrive before sending another.'
              }, { quoted: m });
              trackBotSent(r);
              continue;
            }
            const { downloadMediaMessage } = await loadBaileys();
            const tmpHdIn = path.join(APP_TMP, `bot_hd_in_${Date.now()}${botMediaExtension(selectedMediaInfo)}`);
            let hdOut = null;
            let hdThumb = null;
            state.hdInProgress = true;
            try {
              const ack = await sock.sendMessage(remoteJid, {
                text: docPart
                  ? (downscale1080 ? '⏳ Preparing your video at 1080p60...' : '⏳ Preparing your video in original quality...')
                  : '⏳ Preparing the video... ⚠️ You sent it as a regular video, so WhatsApp already compressed it. Send it as a *document* for original quality.'
              }, { quoted: m });
              trackBotSent(ack);

              // Descarga en streaming a disco (no carga videos grandes en RAM)
              const dlStream = await downloadMediaMessage(selectedMediaMessage, 'stream', {}, { reuploadRequest: sock.updateMediaMessage });
              await streamPipeline(dlStream, fs.createWriteStream(tmpHdIn));
              if (fs.statSync(tmpHdIn).size > HD_MAX_BYTES) throw new Error('file is over 1 GB');

              const prep = await callLocalMediaWorker('/prepare-hd-video', { inputPath: tmpHdIn, downscale1080 }, 30 * 60 * 1000);
              if (prep.plan === 'unsupported') {
                const isDv = prep.videoMime === 'video/dolby-vision';
                const r = await sock.sendMessage(remoteJid, {
                  text: isDv
                    ? "This Dolby Vision video has no HDR10/HLG-compatible base layer (or is dual-layer), so WhatsApp would show wrong colors if I sent it as a normal video. I didn't convert it, to avoid quality loss."
                    : `This video uses the ${prep.videoMime || 'unknown'} codec, which WhatsApp can't play as a normal video. It can't be sent without quality loss, so I didn't convert it.`
                }, { quoted: m });
                trackBotSent(r);
                continue;
              }
              hdOut = prep.outputPath;
              hdThumb = prep.thumbPath || null;
              logEngine(`[BOT] !hd plan=${prep.plan} ${prep.width}x${prep.height} ${Number(prep.durationSec || 0).toFixed(1)}s -> ${remoteJid}`);

              const content = { video: { url: hdOut }, mimetype: 'video/mp4' };
              if (Number(prep.width) > 0 && Number(prep.height) > 0) { content.width = Number(prep.width); content.height = Number(prep.height); }
              if (Number(prep.durationSec) > 0) content.seconds = Math.round(Number(prep.durationSec));
              if (hdThumb && fs.existsSync(hdThumb)) content.jpegThumbnail = fs.readFileSync(hdThumb);
              const hdSizeKiB = Math.round(fs.statSync(hdOut).size / 1024);
              const uploadStartedAt = Date.now();
              logEngine(`[BOT] !hd uploading ${hdSizeKiB} KiB to ${remoteJid} (large files can take many minutes on a slow connection)`);
              const uploadProgress = setInterval(() => {
                logEngine(`[BOT] !hd still uploading ${hdSizeKiB} KiB (${Math.round((Date.now() - uploadStartedAt) / 1000)}s elapsed)`);
              }, 30000);
              let sent;
              try {
                sent = await sock.sendMessage(remoteJid, content, { quoted: m });
              } finally {
                clearInterval(uploadProgress);
              }
              trackBotSent(sent);
              state.botHandledCount++;
              logEngine(`[BOT] !hd video sent to ${remoteJid} (${hdSizeKiB} KiB, upload took ${Math.round((Date.now() - uploadStartedAt) / 1000)}s)`);
            } catch (hdErr) {
              logEngine('[BOT] !hd error: ' + (hdErr && hdErr.message ? hdErr.message : String(hdErr)));
              try {
                const r = await sock.sendMessage(remoteJid, { text: 'I could not process the video: ' + (hdErr && hdErr.message ? hdErr.message : 'error') }, { quoted: m });
                trackBotSent(r);
              } catch (_) {}
            } finally {
              state.hdInProgress = false;
              for (const f of [tmpHdIn, hdOut, hdThumb]) {
                try { if (f && fs.existsSync(f)) fs.unlinkSync(f); } catch (_) {}
              }
            }
            continue;
          }

          if (!selectedMediaMessage || !['image', 'video', 'gif'].includes(selectedMediaInfo?.kind)) {
            const r = await sock.sendMessage(remoteJid, { text: 'Send or reply to a photo, video or GIF. You can also send it as a *document* to keep the original file without WhatsApp compression.' }, { quoted: m });
            trackBotSent(r);
            continue;
          }

          const baileys = await loadBaileys();
          const { downloadMediaMessage } = baileys;
          const tmpIn = path.join(APP_TMP, `bot_in_${Date.now()}${botMediaExtension(selectedMediaInfo)}`);
          let outWebpPath = null;
          let outAudioPath = null;
          try {
            const mediaBuf = await downloadMediaMessage(selectedMediaMessage, 'buffer', {}, { reuploadRequest: sock.updateMediaMessage });
            fs.writeFileSync(tmpIn, mediaBuf);
            const mode = matchedCmd === '!sc' ? 'circle' : 'normal';

            const isSeriesCmd = (matchedCmd === '!sp' || matchedCmd === '!parts' || matchedCmd === '!series');
            if (isSeriesCmd && !isVideoMedia) {
              const r = await sock.sendMessage(remoteJid, { text: 'Send or reply to a *video* (an MP4 document also works) with !sp to split it automatically into 10s stickers. For GIFs, use !s.' }, { quoted: m });
              trackBotSent(r);
            } else if (isVideoMedia && isSeriesCmd) {
              const isSeriesMuted = caption.includes('mute') || selectedMediaInfo.silent;
              const probed = await callLocalMediaWorker('/probe-video', { inputPath: tmpIn });
              const rawSec = Number(probed.durationSec || 10);
              const totalSec = Math.min(120, Math.max(1, rawSec));
              const chunkSec = 10;
              const totalParts = Math.max(1, Math.ceil(Math.max(0.5, totalSec - 0.35) / chunkSec));
              const infoMsg = await sock.sendMessage(remoteJid, {
                text: `Splitting video (${Math.round(totalSec)}s) into *${totalParts} ${totalParts === 1 ? 'sticker' : 'stickers'}* of 10s${isSeriesMuted ? ' (muted)' : ' with audio'}...`
              }, { quoted: m });
              trackBotSent(infoMsg);
              logEngine(`[BOT] !sp started: ${totalSec.toFixed(1)}s -> ${totalParts} parts for ${remoteJid}`);
              for (let p = 0; p < totalParts; p++) {
                const startSec = p * chunkSec;
                const endSec = Math.min(totalSec, startSec + chunkSec);
                if (endSec - startSec < 0.5) break;
                let partWebp = null;
                let partAudio = null;
                try {
                  const conv = await callLocalMediaWorker('/convert-video', {
                    inputPath: tmpIn,
                    withSound: !isSeriesMuted,
                    mode: 'normal',
                    isGif: Boolean(selectedMediaInfo.isGifFile),
                    startSec,
                    endSec
                  });
                  partWebp = conv.webpPath;
                  partAudio = conv.audioPath || null;
                  const webpBuf = fs.readFileSync(partWebp);
                  if (isSeriesMuted || !partAudio || !fs.existsSync(partAudio)) {
                    const r = await sock.sendMessage(remoteJid, { sticker: webpBuf });
                    trackBotSent(r);
                  } else {
                    const audioBuf = fs.readFileSync(partAudio);
                    await sendSoundSticker(remoteJid, webpBuf, audioBuf, true, endSec - startSec);
                  }
                  state.botHandledCount++;
                  logEngine(`[BOT] !sp parte ${p + 1}/${totalParts} sent to ${remoteJid}`);
                } finally {
                  for (const pf of [partWebp, partAudio]) {
                    try { if (pf && fs.existsSync(pf)) fs.unlinkSync(pf); } catch (_) {}
                  }
                }
                if (p < totalParts - 1) await new Promise((r) => setTimeout(r, 550));
              }
            } else if (isAnimatedMedia) {
              const isMutedCmd = matchedCmd === '!mute' || selectedMediaInfo.kind === 'gif' || selectedMediaInfo.silent;
              const converted = await callLocalMediaWorker('/convert-video', {
                inputPath: tmpIn,
                withSound: !isMutedCmd,
                isGif: Boolean(selectedMediaInfo.isGifFile),
                mode
              });
              outWebpPath = converted.webpPath;
              outAudioPath = converted.audioPath || null;
              const webpBuf = fs.readFileSync(outWebpPath);
              if (isMutedCmd || !outAudioPath || !fs.existsSync(outAudioPath)) {
                const r = await sock.sendMessage(remoteJid, { sticker: webpBuf }, { quoted: m });
                trackBotSent(r);
                logEngine(`[BOT] Animated media without audio (${selectedMediaInfo.kind}, ${mode}) sent to ${remoteJid}`);
              } else {
                const audioBuf = fs.readFileSync(outAudioPath);
                await sendSoundSticker(remoteJid, webpBuf, audioBuf, true, Number(converted.durationSec) || 10);
                logEngine(`[BOT] Video with sound (${mode}) sent to ${remoteJid}`);
              }
              state.botHandledCount++;
            } else {
              const converted = await callLocalMediaWorker('/convert-image', { inputPath: tmpIn, mode });
              outWebpPath = converted.webpPath;
              const webpBuf = fs.readFileSync(outWebpPath);
              const r = await sock.sendMessage(remoteJid, { sticker: webpBuf }, { quoted: m });
              trackBotSent(r);
              state.botHandledCount++;
              logEngine(`[BOT] WebP image 512x512 (${mode}) sent to ${remoteJid}`);
            }
          } finally {
            for (const f of [tmpIn, outWebpPath, outAudioPath]) {
              try { if (f && fs.existsSync(f)) fs.unlinkSync(f); } catch (_) {}
            }
          }
        } catch (botErr) {
          logEngine('[BOT] Error: ' + (botErr && botErr.message ? botErr.message : String(botErr)));
        }
      }
    });

    return await new Promise((resolve, reject) => {
      let settled = false;
      let pairingRequested = false;

      const finish = (val) => { if (!settled) { settled = true; reconnecting = false; resolve(val); } };
      const fail = (err) => { if (!settled) { settled = true; reconnecting = false; reject(err); } };

      const timeoutId = phoneForPairing ? setTimeout(() => {
        fail(new Error('Tiempo de espera agotado conectando con WhatsApp.'));
      }, 22000) : null;

      // Watchdog: si el socket queda colgado en "connecting" (sin open ni close),
      // se descarta y se reintenta en vez de dejar el bot muerto hasta desvincular.
      const currentSock = sock;
      const connectWatchdog = phoneForPairing ? null : setTimeout(() => {
        if (sock === currentSock && !state.connected && hasRegisteredAuth()) {
          logEngine('[WA][WATCHDOG] No connection after 45s; restarting socket.');
          state.connecting = false;
          reconnecting = false;
          scheduleWhatsAppReconnect('watchdog: hung connection', true);
        }
      }, 45000);
      if (connectWatchdog && typeof connectWatchdog.unref === 'function') connectWatchdog.unref();

      sock.ev.on('connection.update', async (update) => {
        const { connection, lastDisconnect, qr } = update;
        logEngine(`connection.update -> conn=${connection || '-'} qr=${Boolean(qr)}`);

        if (phoneForPairing && !pairingRequested && qr && !authState.creds.registered) {
          pairingRequested = true;
          try {
            const cleanPhone = String(phoneForPairing).replace(/\D/g, '');
            const rawCode = await sock.requestPairingCode(cleanPhone);
            const formatted = rawCode && rawCode.length === 8
              ? rawCode.slice(0, 4) + '-' + rawCode.slice(4)
              : rawCode;
            state.pairingCode = formatted;
            logEngine('Code generated: ' + formatted);
            if (timeoutId) clearTimeout(timeoutId);
            finish(formatted);
          } catch (e) {
            logEngine('Error requestPairingCode: ' + e.message);
            if (timeoutId) clearTimeout(timeoutId);
            state.lastError = e.message;
            fail(e);
          }
        }

        if (connection === 'open') {
          if (connectWatchdog) clearTimeout(connectWatchdog);
          state.lastDisconnectCode = null;
          state.lastConnectedAt = Date.now();
          state.connected = true;
          state.connecting = false;
          state.linked = true;
          reconnectAttempt = 0;
          if (reconnectTimer) clearTimeout(reconnectTimer);
          reconnectTimer = null;
          state.jid = sock.user ? sock.user.id : null;
          state.pairingCode = null;
          state.lastError = null;
          reconnecting = false;
          logEngine('WhatsApp connected as ' + state.jid);
          if (timeoutId) clearTimeout(timeoutId);
          finish(null);
        } else if (connection === 'close') {
          if (connectWatchdog) clearTimeout(connectWatchdog);
          state.connected = false;
          state.connecting = false;
          reconnecting = false;
          const statusCode = lastDisconnect?.error?.output?.statusCode;
          state.lastDisconnectCode = statusCode || null;
          logEngine('Connection closed. statusCode=' + statusCode);
          if (statusCode === DisconnectReason.loggedOut) {
            state.linked = false;
            try { fs.rmSync(AUTH_DIR, { recursive: true, force: true }); } catch (_) {}
            logEngine('WhatsApp closed the session on the server; pairing again is required.');
          } else if (statusCode === DisconnectReason.restartRequired || statusCode === 515) {
            await saveCreds().catch((e) => logEngine('Could not save credentials before restarting: ' + e.message));
            scheduleWhatsAppReconnect('restart required by WhatsApp', true);
          } else {
            scheduleWhatsAppReconnect('connection closed, statusCode=' + statusCode, false);
          }
        }
      });

      if (!phoneForPairing) {
        finish(null);
      }
    });
  } catch (err) {
    reconnecting = false;
    throw err;
  }
}

function detectAudioMime(buf) {
  if (!buf || buf.length < 4) return 'audio/ogg; codecs=opus';
  const head = buf.slice(0, 4).toString('ascii');
  if (head === 'OggS') return 'audio/ogg; codecs=opus';
  if (head === 'ID3' || (buf[0] === 0xFF && (buf[1] & 0xE0) === 0xE0)) return 'audio/mpeg';
  return 'audio/mp4';
}

// =========================================================================
// Protocolo Wire Real de Stickers con Sonido de WhatsApp (v3.0)
// Basado en coelhobugado/whatsapp-figurinhas-com-som (MIT):
//   Message -> 134 (FutureProofMessage) -> 1 (Message) -> 26 (StickerMessage) -> 26 (AudioMessage + streamingSidecar)
// =========================================================================
let _protoEncodePatched = false;

function encodeVarint(value) {
  const bytes = [];
  let v = value >>> 0;
  while (v > 0x7f) {
    bytes.push((v & 0x7f) | 0x80);
    v >>>= 7;
  }
  bytes.push(v);
  return Buffer.from(bytes);
}

function encodeLengthDelimitedField(fieldNumber, payloadBuf) {
  const tag = (fieldNumber << 3) | 2;
  return Buffer.concat([encodeVarint(tag), encodeVarint(payloadBuf.length), payloadBuf]);
}

function hkdfExpand(mediaKey, infoStr, length) {
  const prk = nodeCrypto.createHmac('sha256', Buffer.alloc(32)).update(mediaKey).digest();
  const info = Buffer.from(infoStr, 'utf8');
  let prev = Buffer.alloc(0);
  const out = [];
  let counter = 1;
  while (Buffer.concat(out).length < length) {
    prev = nodeCrypto.createHmac('sha256', prk)
      .update(Buffer.concat([prev, info, Buffer.from([counter++])]))
      .digest();
    out.push(prev);
  }
  return Buffer.concat(out).subarray(0, length);
}

function computeAudioStreamingSidecar(plainAudioBuf, mediaKeyBuf) {
  const expanded = hkdfExpand(Buffer.from(mediaKeyBuf), 'WhatsApp Audio Keys', 112);
  const iv = expanded.subarray(0, 16);
  const cipherKey = expanded.subarray(16, 48);
  const macKey = expanded.subarray(48, 80);

  const cipher = nodeCrypto.createCipheriv('aes-256-cbc', cipherKey, iv);
  const enc = Buffer.concat([cipher.update(plainAudioBuf), cipher.final()]);
  const encWithIv = Buffer.concat([iv, enc]);

  const chunkSize = 65536;
  const sidecarParts = [];
  for (let offset = 0; offset < enc.length; offset += chunkSize) {
    // Cada bloque de 64 KiB precedido por los 16 bytes de IV del bloque anterior
    const slice = encWithIv.subarray(offset, Math.min(offset + chunkSize + 16, encWithIv.length));
    const hmac = nodeCrypto.createHmac('sha256', macKey).update(slice).digest().subarray(0, 10);
    sidecarParts.push(hmac);
  }
  return Buffer.concat(sidecarParts);
}

const pendingWireByDirectPath = new Map();

function writeRawBytesToProtobufWriter(val, buf, pos) {
  buf.set(val, pos);
}

function ensureProtoEncodePatched(baileys) {
  if (_protoEncodePatched) return;
  const proto = baileys.proto || (baileys.WAProto && baileys.WAProto.proto);
  if (!proto || !proto.Message || typeof proto.Message.encode !== 'function') {
    throw new Error('proto.Message.encode not found in Baileys');
  }
  const origEncode = proto.Message.encode.bind(proto.Message);
  proto.Message.encode = function(message, writer) {
    const dp = message && message.stickerMessage && message.stickerMessage.directPath;
    const raw = (dp && pendingWireByDirectPath.get(dp)) || (message && message.__rawSoundStickerWireBytes);
    if (raw) {
      let combined = raw;
      // Preservar messageContextInfo (deviceListMetadata + messageSecret) para que WhatsApp NO descarte el mensaje!
      if (message && message.messageContextInfo) {
        try {
          const ctxBytes = Buffer.from(origEncode({ messageContextInfo: message.messageContextInfo }).finish());
          combined = Buffer.concat([raw, ctxBytes]);
        } catch (ce) {
          logEngine('ctxBytes warning: ' + ce.message);
        }
      }
      logEngine(`[WIRE] Intercepted Message.134! writer=${Boolean(writer)} raw=${raw.length}B total=${combined.length}B hasCtx=${Boolean(message && message.messageContextInfo)}`);
      if (writer && typeof writer._push === 'function') {
        writer._push(writeRawBytesToProtobufWriter, combined.length, combined);
        return writer;
      }
      return { finish: () => combined };
    }
    return origEncode(message, writer);
  };
  _protoEncodePatched = true;
  logEngine('proto.Message.encode v3.1 patched (Map directPath + raw writer._push)');
}

let _coelhoMod = null;
async function loadCoelhoModule() {
  if (_coelhoMod !== null) return _coelhoMod;
  const coelhoPath = path.join(__dirname, 'coelho_sound_sticker.mjs');
  if (!fs.existsSync(coelhoPath)) {
    logEngine('coelho_sound_sticker.mjs does not exist, using fallback.');
    _coelhoMod = false;
    return false;
  }
  try {
    _coelhoMod = await import('file://' + coelhoPath);
    const keys = Object.keys(_coelhoMod || {});
    logEngine('coelho_sound_sticker.mjs loaded OK! Exports: ' + keys.join(', '));
    for (const k of keys) {
      if (typeof _coelhoMod[k] === 'function' && /install|patch|init|setup/i.test(k)) {
        await _coelhoMod[k]();
        logEngine('coelho.mjs patch executed: ' + k);
      }
    }
    return _coelhoMod;
  } catch (e) {
    logEngine('Error loading coelho_sound_sticker.mjs: ' + (e && e.message ? e.message : String(e)));
    _coelhoMod = false;
    return false;
  }
}

let _sendSerialQueue = Promise.resolve();
function sendSoundSticker(targetJid, webpBuf, audioBuf, isAnimated, durationSec = 10) {
  const safeDuration = Math.max(0.5, Math.min(10, Number(durationSec) || 10));
  const queuedAt = Date.now();
  const run = async () => {
    const startedAt = Date.now();
    logEngine(`[SEND][QUEUE] ready after ${startedAt - queuedAt}ms; bytes=${webpBuf.length + (audioBuf ? audioBuf.length : 0)}`);
    try {
      const result = await _sendSoundStickerNow(targetJid, webpBuf, audioBuf, isAnimated, safeDuration);
      logEngine(`[SEND][TOTAL] OK in ${Date.now() - startedAt}ms; mode=${result && result.mode ? result.mode : 'unknown'}`);
      return result;
    } catch (error) {
      logEngine(`[SEND][TOTAL][ERROR] ${Date.now() - startedAt}ms; ${error && error.stack ? error.stack.slice(0, 1400) : String(error)}`);
      throw error;
    }
  };
  const next = _sendSerialQueue.then(run, run);
  _sendSerialQueue = next.then(
    () => new Promise((r) => setTimeout(r, 260)),
    () => new Promise((r) => setTimeout(r, 260))
  );
  return next;
}


const signalRefreshCache = new Map();
const SIGNAL_REFRESH_TTL_MS = 10 * 60 * 1000;

async function refreshSignalSessionBeforeSend(targetJid) {
  if (!sock || !state.connected || typeof sock.assertSessions !== 'function' || !targetJid) return;
  const now = Date.now();
  const cached = signalRefreshCache.get(targetJid);
  if (cached && cached.promise) {
    await cached.promise;
    return;
  }
  if (cached && cached.lastSuccessAt && now - cached.lastSuccessAt < SIGNAL_REFRESH_TTL_MS) return;
  if (cached && cached.retryAfterAt && now < cached.retryAfterAt) return;

  const task = (async () => {
    const startedAt = Date.now();
    try {
      let jidsToAssert = [];
      if (targetJid.endsWith('@g.us')) {
        if (typeof sock.groupMetadata === 'function') {
          let timer;
          const meta = await Promise.race([
            sock.groupMetadata(targetJid),
            new Promise((_, reject) => { timer = setTimeout(() => reject(new Error('groupMetadata timeout')), 2500); })
          ]).catch(() => null).finally(() => { if (timer) clearTimeout(timer); });
          if (meta && Array.isArray(meta.participants)) {
            jidsToAssert = meta.participants.map((p) => p && p.id).filter(Boolean).slice(0, 32);
          }
        }
      } else {
        jidsToAssert = [targetJid];
      }
      if (jidsToAssert.length === 0) return false;
      let timer;
      await Promise.race([
        sock.assertSessions(jidsToAssert, true),
        new Promise((_, reject) => { timer = setTimeout(() => reject(new Error('assertSessions timeout')), 4000); })
      ]).finally(() => { if (timer) clearTimeout(timer); });
      logEngine(`[SEND][SIGNAL] Sessions checked/refreshed (${jidsToAssert.length} JID) in ${Date.now() - startedAt}ms`);
      return true;
    } catch (e) {
      logEngine(`[SEND][SIGNAL][WARN] ${e && e.message ? e.message : String(e)} (${Date.now() - startedAt}ms)`);
      return false;
    }
  })();

  signalRefreshCache.set(targetJid, { promise: task, lastSuccessAt: cached && cached.lastSuccessAt ? cached.lastSuccessAt : 0 });
  const ok = await task;
  if (ok) {
    signalRefreshCache.set(targetJid, { lastSuccessAt: Date.now() });
  } else {
    signalRefreshCache.set(targetJid, { retryAfterAt: Date.now() + 15000 });
  }
  if (signalRefreshCache.size > 400) {
    const oldest = signalRefreshCache.keys().next().value;
    if (oldest !== targetJid) signalRefreshCache.delete(oldest);
  }
}

async function _sendSoundStickerNow(targetJid, webpBuf, audioBuf, isAnimated, durationSec = 10) {
  const durSec = Math.max(0.5, Math.min(10, Number(durationSec) || 10));
  if (!sock || !state.connected) {
    throw new Error('WhatsApp is not connected. Wait until it shows Online · Connected.');
  }
  await refreshSignalSessionBeforeSend(targetJid);
  logEngine(`Sending sticker to ${targetJid} (webp=${webpBuf.length}B, audio=${audioBuf ? audioBuf.length : 0}B, anim=${Boolean(isAnimated)})`);

  // Caso 1: Sticker sin audio (estático o WebP animado)
  if (!audioBuf || audioBuf.length === 0) {
    const sent = await sock.sendMessage(targetJid, { sticker: webpBuf });
    logEngine('Sticker sent OK id=' + (sent?.key?.id || '-'));
    return { messageId: sent?.key?.id || 'ok', mode: isAnimated ? 'animated' : 'standard' };
  }

  // Caso 2A: Usar módulo ESM real compilado de coelhobugado/whatsapp-figurinhas-com-som (.mjs)
  const coelhoMod = await loadCoelhoModule();
  if (coelhoMod) {
    try {
      const sendFn = coelhoMod.sendSoundSticker
        || coelhoMod.enviarFigurinhaComSom
        || Object.values(coelhoMod).find((v) => typeof v === 'function' && /send|enviar/i.test(v.name || ''))
        || coelhoMod.default;
      if (typeof sendFn === 'function') {
        const coelhoStartedAt = Date.now();
        logEngine(`[SEND][COELHO] Start: destination=${targetJid}; WebP=${webpBuf.length}B; Opus=${audioBuf.length}B; duration=${durSec}s`);
        const inputObj = {
          webp: webpBuf,
          sticker: webpBuf,
          stickerBuffer: webpBuf,
          webpBuffer: webpBuf,
          webpData: webpBuf,
          stickerData: webpBuf,
          visual: webpBuf,
          audio: audioBuf,
          ogg: audioBuf,
          audioOgg: audioBuf,
          audioOpus: audioBuf,
          audioBuffer: audioBuf,
          oggBuffer: audioBuf,
          audioData: audioBuf,
          sound: audioBuf,
          soundBuffer: audioBuf,
          isAnimated: Boolean(isAnimated),
          animated: Boolean(isAnimated),
          width: 512,
          height: 512,
          seconds: durSec,
          audioSeconds: durSec,
          duration: durSec,
          durationSec: durSec,
          durationSeconds: durSec,
          durationMs: durSec * 1000
        };
        const cRes = await sendFn(sock, targetJid, inputObj);
        logEngine(`[SEND][COELHO] OK in ${Date.now() - coelhoStartedAt}ms; res=${JSON.stringify(cRes || 'ok').slice(0, 120)}`);
        return { messageId: cRes?.key?.id || 'coelho_ok', mode: 'coelho_mjs_real' };
      }
    } catch (ce) {
      logEngine('[SEND][COELHO][ERROR] ' + (ce && ce.stack ? ce.stack.slice(0, 1400) : String(ce)));
    }
  }

  // Caso 2B: Wire Protobuf Exacto (Message.134 -> FutureProofMessage.1 -> Message.26 -> StickerMessage.26 + messageContextInfo)
  const baileys = await loadBaileys();
  ensureProtoEncodePatched(baileys);
  const proto = baileys.proto || baileys.WAProto.proto;
  const { prepareWAMessageMedia, generateMessageIDV2 } = baileys;

  // Subir sticker y audio en paralelo para máxima velocidad
  const uploadStartedAt = Date.now();
  const [stickerMedia, audioMedia] = await Promise.all([
    prepareWAMessageMedia({ sticker: webpBuf }, { upload: sock.waUploadToServer }),
    prepareWAMessageMedia({ audio: audioBuf, mimetype: 'audio/ogg; codecs=opus', ptt: true }, { upload: sock.waUploadToServer })
  ]);
  logEngine(`[SEND][UPLOAD] sticker+audio prepared in ${Date.now() - uploadStartedAt}ms`);

  const stickerObj = {
    ...stickerMedia.stickerMessage,
    isAnimated: Boolean(isAnimated),
    width: 512,
    height: 512
  };
  const audioObj = {
    ...audioMedia.audioMessage,
    mimetype: 'audio/ogg; codecs=opus',
    ptt: true,
    seconds: Math.max(1, Math.round(durSec))
  };
  if (!audioObj.streamingSidecar && audioObj.mediaKey) {
    audioObj.streamingSidecar = computeAudioStreamingSidecar(audioBuf, audioObj.mediaKey);
    logEngine('streamingSidecar calculated: ' + audioObj.streamingSidecar.length + 'B');
  }

  const stickerBytes = Buffer.from(proto.Message.StickerMessage.encode(stickerObj).finish());
  const audioBytes = Buffer.from(proto.Message.AudioMessage.encode(audioObj).finish());

  // StickerMessage + field 26 (AudioMessage)
  const stickerWithAudioBytes = Buffer.concat([stickerBytes, encodeLengthDelimitedField(26, audioBytes)]);
  // Inner Message: field 26 = StickerMessage
  const innerMessageBytes = encodeLengthDelimitedField(26, stickerWithAudioBytes);
  // FutureProofMessage: field 1 = inner Message
  const futureProofBytes = encodeLengthDelimitedField(1, innerMessageBytes);
  // Outer Message: field 134 = FutureProofMessage
  const finalWireBytes = encodeLengthDelimitedField(134, futureProofBytes);

  const msgId = typeof generateMessageIDV2 === 'function'
    ? generateMessageIDV2(sock.user?.id)
    : ('3EB0' + nodeCrypto.randomBytes(9).toString('hex').toUpperCase());

  const directPathKey = stickerObj.directPath;
  if (directPathKey) {
    pendingWireByDirectPath.set(directPathKey, finalWireBytes);
  }
  const markedMessage = {
    __rawSoundStickerWireBytes: finalWireBytes,
    stickerMessage: stickerObj
  };

  try {
    logEngine(`Relay wire v3.1: id=${msgId}, wire=${finalWireBytes.length}B, dp=${Boolean(directPathKey)}`);
    await sock.relayMessage(targetJid, markedMessage, {
      messageId: msgId,
      additionalAttributes: { mediatype: 'sticker' }
    });
    logEngine('Sound sticker sent OK (Message.134 wire v3.1)! id=' + msgId);
    return { messageId: msgId, mode: 'wire_v3_1_sound', wireBytes: finalWireBytes.length };
  } finally {
    if (directPathKey) {
      setTimeout(() => pendingWireByDirectPath.delete(directPathKey), 5000);
    }
  }
}

function readMultipartBody(req, maxBytes = 8 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const contentType = String(req.headers['content-type'] || '');
    const match = /boundary=(?:"([^"]+)"|([^;]+))/i.exec(contentType);
    const boundaryText = match && (match[1] || match[2]);
    if (!boundaryText) return reject(new Error('Falta el boundary multipart.'));
    const boundary = Buffer.from('--' + boundaryText.trim(), 'utf8');
    const chunks = [];
    let received = 0;
    let settled = false;
    const fail = (error) => { if (!settled) { settled = true; reject(error); } };
    req.on('data', (chunk) => {
      received += chunk.length;
      if (received > maxBytes) {
        fail(new Error('The multipart transfer exceeds the local 8 MB limit.'));
        req.destroy();
        return;
      }
      chunks.push(Buffer.from(chunk));
    });
    req.on('error', fail);
    req.on('end', () => {
      if (settled) return;
      try {
        const body = Buffer.concat(chunks, received);
        const fields = Object.create(null);
        const headerSeparator = Buffer.from('\r\n\r\n');
        let cursor = body.indexOf(boundary);
        while (cursor >= 0) {
          cursor += boundary.length;
          if (body[cursor] === 45 && body[cursor + 1] === 45) break;
          if (body[cursor] === 13 && body[cursor + 1] === 10) cursor += 2;
          const headerEnd = body.indexOf(headerSeparator, cursor);
          if (headerEnd < 0) break;
          const headers = body.subarray(cursor, headerEnd).toString('utf8');
          const nameMatch = /content-disposition:\s*form-data;[^\r\n]*?name="([^"]+)"/i.exec(headers);
          const dataStart = headerEnd + headerSeparator.length;
          const nextBoundary = body.indexOf(boundary, dataStart);
          if (nextBoundary < 0) break;
          let dataEnd = nextBoundary;
          if (dataEnd >= 2 && body[dataEnd - 2] === 13 && body[dataEnd - 1] === 10) dataEnd -= 2;
          if (nameMatch) fields[nameMatch[1]] = body.subarray(dataStart, dataEnd);
          cursor = nextBoundary;
        }
        if (!fields.meta || !fields.webp) throw new Error('Missing meta or webp fields in the multipart body.');
        settled = true;
        resolve(fields);
      } catch (error) { fail(error); }
    });
  });
}
function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let raw = '';
    req.on('data', (c) => (raw += c));
    req.on('end', () => {
      try { resolve(JSON.parse(raw || '{}')); } catch (e) { reject(e); }
    });
    req.on('error', reject);
  });
}

const server = http.createServer(async (req, res) => {
  res.setHeader('Content-Type', 'application/json');
  try {
    if (req.method === 'GET' && req.url === '/status') {
      res.end(JSON.stringify({ ok: true, ...state, linked: Boolean(state.linked || state.connected) }));
      return;
    }
    if (req.method === 'GET' && req.url === '/logs') {
      res.end(JSON.stringify({ ok: true, logs: logLines.join('\n') }));
      return;
    }
    if (req.method === 'POST' && req.url === '/pair') {
      const { phoneNumber } = await readJsonBody(req);
      if (!phoneNumber) throw new Error('Enter your number with country code (without +).');
      const code = await initWhatsApp(phoneNumber);
      res.end(JSON.stringify({ ok: true, pairingCode: code || state.pairingCode || 'Conectando...' }));
      return;
    }
    if (req.method === 'POST' && req.url === '/send-sound-sticker-binary') {
      const binaryStartedAt = Date.now();
      const parts = await readMultipartBody(req);
      const metadata = JSON.parse(parts.meta.toString('utf8'));
      logEngine(`[HTTP_SEND] multipart received: WebP=${parts.webp.length}B; Opus=${parts.audio ? parts.audio.length : 0}B; duration=${metadata.durationSec || 10}s`);
      if (!sock || !state.connected || !sock.user || !sock.user.id) {
        throw new Error('WhatsApp is not connected.');
      }
      const selfJid = sock.user.id.split(':')[0].split('@')[0] + '@s.whatsapp.net';
      const jid = metadata.jid;
      const resolvedJid = (!jid || jid === 'SELF') ? selfJid : jid;
      const webpBuf = parts.webp;
      const audioBuf = parts.audio && parts.audio.length ? parts.audio : null;
      const result = await sendSoundSticker(resolvedJid, webpBuf, audioBuf, metadata.isAnimated, metadata.durationSec);
      logEngine(`[HTTP_SEND] completed in ${Date.now() - binaryStartedAt}ms; id=${result && result.messageId ? result.messageId : '-'}`);
      res.end(JSON.stringify({ ok: true, result }));
      return;
    }
    if (req.method === 'POST' && req.url === '/unlink') {
      manualDisconnect = true;
      if (reconnectTimer) clearTimeout(reconnectTimer);
      reconnectTimer = null;
      reconnectAttempt = 0;
      const oldSock = sock;
      sock = null;
      let logoutSent = false;
      if (oldSock) {
        let logoutTimer;
        try {
          await Promise.race([
            Promise.resolve().then(() => oldSock.logout()).then(() => { logoutSent = true; }),
            new Promise((resolve) => { logoutTimer = setTimeout(resolve, 6000); })
          ]);
        } catch (e) {
          logEngine('[WA][UNLINK] Remote logout not confirmed: ' + (e && e.message ? e.message : String(e)));
        } finally {
          if (logoutTimer) clearTimeout(logoutTimer);
        }
        try { oldSock.ev.removeAllListeners(); } catch (_) {}
        try { oldSock.end(new Error('Number unlinked from WAudioSticker')); } catch (_) {}
      }
      try { fs.rmSync(AUTH_DIR, { recursive: true, force: true }); } catch (_) {}
      fs.mkdirSync(AUTH_DIR, { recursive: true });
      state.connected = false;
      state.connecting = false;
      state.linked = false;
      state.jid = null;
      state.pairingCode = null;
      state.lastError = null;
      state.botModeEnabled = false;
      saveSettings();
      if (typeof signalRefreshCache !== 'undefined') signalRefreshCache.clear();
      logEngine('[WA][UNLINK] Number unlinked locally. remote logout=' + logoutSent);
      res.end(JSON.stringify({ ok: true, linked: false, logoutSent }));
      return;
    }
    if (req.method === 'POST' && req.url === '/send-sound-sticker') {
      const { jid, webpBase64, audioBase64, isAnimated, durationSec } = await readJsonBody(req);
      if (!webpBase64) throw new Error('Missing WebP image.');
      if (!sock || !state.connected || !sock.user || !sock.user.id) {
        throw new Error('WhatsApp is not connected.');
      }
      const selfJid = sock.user.id.split(':')[0].split('@')[0] + '@s.whatsapp.net';
      const resolvedJid = (!jid || jid === 'SELF') ? selfJid : jid;
      const webpBuf = Buffer.from(webpBase64, 'base64');
      const audioBuf = audioBase64 ? Buffer.from(audioBase64, 'base64') : null;
      const result = await sendSoundSticker(resolvedJid, webpBuf, audioBuf, isAnimated, durationSec);
      res.end(JSON.stringify({ ok: true, result }));
      return;
    }
    if (req.method === 'POST' && req.url === '/bot-mode') {
      const { enabled } = await readJsonBody(req);
      state.botModeEnabled = Boolean(enabled);
      saveSettings();
      logEngine('[BOT] Public bot mode: ' + (state.botModeEnabled ? 'ENABLED' : 'DISABLED'));
      if (state.botModeEnabled && hasRegisteredAuth() && !state.connected) {
        initWhatsApp(null).catch((e) => logEngine('Error reconnecting when enabling bot: ' + e.message));
      }
      res.end(JSON.stringify({ ok: true, botModeEnabled: state.botModeEnabled }));
      return;
    }
    if (req.method === 'POST' && req.url === '/reset-signal-sessions') {
      let removed = 0;
      if (typeof signalRefreshCache !== 'undefined') signalRefreshCache.clear();
      if (!fs.existsSync(AUTH_DIR)) fs.mkdirSync(AUTH_DIR, { recursive: true });
      for (const f of fs.readdirSync(AUTH_DIR)) {
        if (f.startsWith('session-') || f.startsWith('sender-key-')) {
          try { fs.unlinkSync(path.join(AUTH_DIR, f)); removed++; } catch (_) {}
        }
      }
      logEngine('Signal sessions reset (' + removed + ' files). Reconnecting without losing the link...');
      initWhatsApp(null).catch((e) => logEngine('Error reconnecting after Signal reset: ' + e.message));
      res.end(JSON.stringify({ ok: true, removed }));
      return;
    }
    if (req.method === 'POST' && req.url === '/shutdown') {
      logEngine('Clean shutdown requested by user...');
      try { if (sock && sock.ws) sock.ws.close(); } catch (_) {}
      res.end(JSON.stringify({ ok: true }));
      setTimeout(() => process.exit(0), 450);
      return;
    }
    res.statusCode = 404;
    res.end(JSON.stringify({ ok: false, error: 'Ruta no encontrada' }));
  } catch (err) {
    const msg = err && err.message ? err.message : String(err);
    state.lastError = msg;
    logEngine('HTTP ERROR ' + req.url + ': ' + msg);
    if (!res.headersSent) {
      res.statusCode = 500;
      res.end(JSON.stringify({ ok: false, error: msg }));
    }
  }
});

server.listen(PORT, '127.0.0.1', () => {
  logEngine('WAudioSticker Node.js engine v17.0.1 listening on 127.0.0.1:' + PORT);
  if (hasRegisteredAuth()) {
    logEngine('Linked credentials detected, reconnecting automatically...');
    initWhatsApp(null).catch((e) => {
      state.lastError = e.message;
      logEngine('Initial reconnect error: ' + e.message);
    });
  }
});
