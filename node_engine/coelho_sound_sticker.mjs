// ../../../../../tmp/tmp.R0ZLBfjm9y/coelho_som/src/sound-sticker.ts
import { createCipheriv, createHash, createHmac, timingSafeEqual } from "node:crypto";
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import Baileys from "@whiskeysockets/baileys";
const {
  BufferJSON,
  generateWAMessageFromContent,
  getMediaKeys,
  prepareWAMessageMedia,
  proto
} = Baileys;
var FIELD_STICKER = 26;
var FIELD_STICKER_AUDIO = 26;
var FIELD_SOUND_WRAPPER = 134;
var FIELD_FUTURE_PROOF_MESSAGE = 1;
var SIDECAR_CHUNK = 64 * 1024;
var SOUND_STICKER_BYTES = /* @__PURE__ */ Symbol.for("bot-figurinha-som.wrapper");
function varint(value) {
  const bytes = [];
  do {
    let byte = value % 128;
    value = Math.floor(value / 128);
    if (value) byte |= 128;
    bytes.push(byte);
  } while (value);
  return Buffer.from(bytes);
}
function lengthField(field, payload) {
  return Buffer.concat([varint(field * 8 + 2), varint(payload.length), payload]);
}
function buildSoundStickerWrapper(sticker, audio) {
  const stickerBytes = Buffer.concat([
    proto.Message.StickerMessage.encode(sticker).finish(),
    lengthField(FIELD_STICKER_AUDIO, proto.Message.AudioMessage.encode(audio).finish())
  ]);
  const innerMessage = lengthField(FIELD_STICKER, stickerBytes);
  return lengthField(FIELD_FUTURE_PROOF_MESSAGE, innerMessage);
}
var encoderInstalled = false;
function installSoundStickerEncoder() {
  if (encoderInstalled) return;
  const original = proto.Message.encode;
  const patched = function encode(message, writer) {
    const wrapper = message?.[SOUND_STICKER_BYTES];
    if (!wrapper) return original.call(proto.Message, message, writer);
    const { stickerMessage: _visibleOnlyToBaileys, ...rest } = message;
    const out = original.call(proto.Message, rest, writer);
    out.uint32(FIELD_SOUND_WRAPPER * 8 + 2).bytes(wrapper);
    return out;
  };
  proto.Message.encode = patched;
  encoderInstalled = true;
}
var STICKER_AUDIO = "soundStickerAudio";
function stickerAudio(sticker) {
  return sticker?.[STICKER_AUDIO];
}
function lengthFields(data) {
  const fields = [];
  let pos = 0;
  const varintAt = () => {
    let result = 0, shift = 0, byte;
    do {
      if (pos >= data.length) throw new Error("truncated protobuf");
      byte = data[pos++];
      result += (byte & 127) * 2 ** shift;
      shift += 7;
    } while (byte & 128);
    return result;
  };
  while (pos < data.length) {
    const tag = varintAt(), field = Math.floor(tag / 8), wire = tag % 8;
    if (wire === 0) varintAt();
    else if (wire === 1) pos += 8;
    else if (wire === 5) pos += 4;
    else if (wire === 2) {
      const size = varintAt();
      fields.push([field, data.subarray(pos, pos + size)]);
      pos += size;
    } else throw new Error(`unsupported field type ${wire}`);
    if (pos > data.length) throw new Error("truncated protobuf");
  }
  return fields;
}
var fieldBytes = (data, field) => lengthFields(data).find(([number]) => number === field)?.[1];
function readSoundSticker(message) {
  try {
    const wrapper = fieldBytes(message, FIELD_SOUND_WRAPPER);
    const inner = wrapper && fieldBytes(wrapper, FIELD_FUTURE_PROOF_MESSAGE);
    const stickerBytes = inner && fieldBytes(inner, FIELD_STICKER);
    if (!stickerBytes) return void 0;
    const audioBytes = fieldBytes(stickerBytes, FIELD_STICKER_AUDIO);
    return {
      sticker: proto.Message.StickerMessage.decode(stickerBytes),
      audio: audioBytes ? proto.Message.AudioMessage.decode(audioBytes) : void 0
    };
  } catch {
    return void 0;
  }
}
var SOUND_TAG = Buffer.from([178, 8]);
var decoderInstalled = false;
function installSoundStickerDecoder() {
  if (decoderInstalled) return;
  const original = proto.Message.decode;
  const patched = function decode(...args) {
    const [source, length] = args;
    let bytes;
    if (source instanceof Uint8Array) bytes = source;
    else if (source && typeof length === "number") bytes = source.buf.subarray(source.pos, source.pos + length);
    const message = original.apply(proto.Message, args);
    if (bytes && !message.stickerMessage && Buffer.from(bytes.buffer, bytes.byteOffset, bytes.byteLength).indexOf(SOUND_TAG) >= 0) {
      const sound = readSoundSticker(bytes);
      if (sound) {
        if (sound.audio) sound.sticker[STICKER_AUDIO] = sound.audio;
        message.stickerMessage = sound.sticker;
      }
    }
    return message;
  };
  proto.Message.decode = patched;
  decoderInstalled = true;
}
async function createStreamingSidecar(audio, mediaKey, fileEncSha256) {
  const { iv, cipherKey, macKey } = await getMediaKeys(Buffer.from(mediaKey), "audio");
  if (!iv || !cipherKey || !macKey) throw new Error("Could not derive the audio keys.");
  const cipher = createCipheriv("aes-256-cbc", cipherKey, iv);
  const encrypted = Buffer.concat([cipher.update(audio), cipher.final()]);
  const mac = createHmac("sha256", macKey).update(iv).update(encrypted).digest().subarray(0, 10);
  const hash = createHash("sha256").update(encrypted).update(mac).digest();
  if (hash.length !== fileEncSha256.length || !timingSafeEqual(hash, Buffer.from(fileEncSha256)))
    throw new Error("The encrypted audio does not match what was sent to the server.");
  const parts = [];
  for (let start = 0; start < encrypted.length; start += SIDECAR_CHUNK) {
    const previous = start === 0 ? iv : encrypted.subarray(start - 16, start);
    const chunk = encrypted.subarray(start, start + SIDECAR_CHUNK);
    parts.push(createHmac("sha256", macKey).update(previous).update(chunk).digest().subarray(0, 10));
  }
  return Buffer.concat(parts);
}
var uploadOptions = (socket) => ({ upload: socket.waUploadToServer, mediaUploadTimeoutMs: 6e4 });
async function uploadStickerAudio(socket, audio) {
  const sound = await prepareWAMessageMedia({ audio, mimetype: "audio/ogg; codecs=opus", seconds: 1 }, uploadOptions(socket));
  const audioMessage = sound.audioMessage;
  if (!audioMessage?.mediaKey || !audioMessage.fileEncSha256) throw new Error("Failed to prepare the sticker audio.");
  audioMessage.streamingSidecar = await createStreamingSidecar(audio, audioMessage.mediaKey, audioMessage.fileEncSha256);
  return audioMessage;
}
async function sendSoundSticker(socket, jid, input) {
  if (!socket.user?.id) throw new Error("Socket is not authenticated yet.");
  const [visual, audioMessage] = await Promise.all([
    prepareWAMessageMedia({ sticker: input.sticker, isAnimated: true, width: 512, height: 512 }, uploadOptions(socket)),
    (input.uploadedAudio ?? Promise.reject(new Error("no previous upload"))).catch(() => uploadStickerAudio(socket, input.audio))
  ]);
  if (!visual.stickerMessage) throw new Error("Failed to prepare the sticker media.");
  audioMessage.seconds = Math.max(1, Math.ceil(input.durationMs / 1e3));
  const message = generateWAMessageFromContent(jid, visual, { userJid: socket.user.id, quoted: input.quoted });
  const content = message.message;
  if (!content?.stickerMessage || !message.key.id) throw new Error("Failed to build the message.");
  content.stickerMessage.isAnimated = true;
  content[SOUND_STICKER_BYTES] = buildSoundStickerWrapper(content.stickerMessage, audioMessage);
  installSoundStickerEncoder();
  await socket.relayMessage(jid, content, { messageId: message.key.id });
  return { id: message.key.id, audio: audioMessage };
}
var SoundMemory = class {
  constructor(dir, limit = 1e3) {
    this.limit = limit;
    this.file = join(dir, "figurinhas-com-som.json");
    try {
      const saved = JSON.parse(readFileSync(this.file, "utf8"), BufferJSON.reviver);
      for (const [id, audio] of saved) if (id && audio) this.items.set(id, audio);
    } catch {
    }
  }
  limit;
  items = /* @__PURE__ */ new Map();
  file;
  saveTimer;
  get size() {
    return this.items.size;
  }
  get(id) {
    return id ? this.items.get(id) : void 0;
  }
  remember(id, audio) {
    if (!id || !audio?.mediaKey || !audio.directPath) return;
    this.items.delete(id);
    this.items.set(id, audio);
    while (this.items.size > this.limit) this.items.delete(this.items.keys().next().value);
    clearTimeout(this.saveTimer);
    this.saveTimer = setTimeout(() => this.flush(), 2e3);
    this.saveTimer.unref?.();
  }
  flush() {
    clearTimeout(this.saveTimer);
    try {
      mkdirSync(dirname(this.file), { recursive: true });
      const temp = `${this.file}.tmp`;
      writeFileSync(temp, JSON.stringify([...this.items], BufferJSON.replacer));
      renameSync(temp, this.file);
    } catch {
    }
  }
};
export {
  SOUND_STICKER_BYTES,
  STICKER_AUDIO,
  SoundMemory,
  buildSoundStickerWrapper,
  createStreamingSidecar,
  installSoundStickerDecoder,
  installSoundStickerEncoder,
  readSoundSticker,
  sendSoundSticker,
  stickerAudio,
  uploadStickerAudio
};
