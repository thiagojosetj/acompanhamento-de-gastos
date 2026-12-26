/* Encrypted, origin-local staging storage. No network or ledger dependencies. */
(function (root) {
  "use strict";

  const storageKey = "clara-pocket-v1";
  const version = 1;
  const maximumCipherBytes = 131072;
  const backupLimit = maximumCipherBytes * 2 + 256;
  const iterations = 600000;
  const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
  const kinds = new Set(["EXPENSE", "INCOME", "CARD_PURCHASE", "INVOICE_PAYMENT", "OWN_TRANSFER", "INVESTMENT_MOVEMENT"]);
  const rowKeys = ["id", "date", "description", "amountMinor", "kind"];

  function requireCondition(condition, message = "Dados do cofre inválidos.") {
    if (!condition) throw new Error(message);
  }

  function encoder() { return new TextEncoder(); }
  function decoder() { return new TextDecoder("utf-8", {fatal: true}); }

  function canonicalOwner(value) {
    return typeof value === "string" && value.length === 36 && uuid.test(value.toLowerCase()) ? value.toLowerCase() : null;
  }

  function validPassword(password) {
    if (typeof password !== "string" || password.length > 256 || password.trim() !== password) return false;
    const length = [...password].length;
    return length >= 12 && length <= 128 && decoder().decode(encoder().encode(password)) === password;
  }

  function exactKeys(value, keys) {
    return value !== null && typeof value === "object" && !Array.isArray(value) &&
      Object.keys(value).length === keys.length && keys.every(key => Object.hasOwn(value, key));
  }

  function validDate(value) {
    if (typeof value !== "string" || value.length !== 10 || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
    const [year, month, day] = value.split("-").map(Number);
    if (year < 1 || year > 9998 || month < 1 || month > 12 || day < 1) return false;
    const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
    const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
    return day <= days[month - 1];
  }

  function validDescription(value) {
    return typeof value === "string" && value.length > 0 && value.length <= 120 &&
      value.trim() === value && !/[\x00-\x1f\x7f-\x9f\u2028\u2029",]/.test(value) &&
      decoder().decode(encoder().encode(value)) === value;
  }

  function validatedRows(rows) {
    requireCondition(Array.isArray(rows) && rows.length <= 100);
    const seen = new Set();
    const copies = [];
    for (const row of rows) {
      requireCondition(exactKeys(row, rowKeys) && typeof row.id === "string" &&
        row.id.length === 43 && row.id.startsWith("pocket_") && uuid.test(row.id.slice(7)) && !seen.has(row.id) &&
        validDate(row.date) && validDescription(row.description) &&
        Number.isSafeInteger(row.amountMinor) && row.amountMinor > 0 && row.amountMinor <= 99999999999 &&
        kinds.has(row.kind));
      seen.add(row.id);
      copies.push({id: row.id, date: row.date, description: row.description, amountMinor: row.amountMinor, kind: row.kind});
    }
    return copies;
  }

  function unchangedRows(previousRows, nextRows) {
    const previous = new Map(previousRows.map(row => [row.id, row]));
    for (const row of nextRows) {
      const prior = previous.get(row.id);
      requireCondition(!prior || rowKeys.every(key => prior[key] === row[key]), "Uma linha existente não pode ser alterada.");
    }
  }

  function readStored() {
    try { return root.localStorage.getItem(storageKey); }
    catch (_) { throw new Error("O armazenamento do cofre está indisponível."); }
  }

  function requireUnchanged(expected) {
    requireCondition(readStored() === expected, "O cofre mudou em outra sessão. Desbloqueie novamente.");
  }

  function replaceStored(expected, replacement) {
    requireUnchanged(expected);
    try {
      if (replacement === null) root.localStorage.removeItem(storageKey);
      else root.localStorage.setItem(storageKey, replacement);
    } catch (_) { throw new Error("Não foi possível gravar no armazenamento do cofre."); }
  }

  async function locked(action) {
    const locks = root.navigator?.locks;
    requireCondition(typeof locks?.request === "function", "Este navegador não oferece gravação segura entre abas.");
    return locks.request(storageKey, {mode: "exclusive"}, action);
  }

  function hex(bytes) {
    return Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join("");
  }

  function fromHex(value, maximum, exact) {
    requireCondition(typeof value === "string" && value.length % 2 === 0 &&
      value.length > 0 && value.length <= maximum * 2 && (!exact || value.length === maximum * 2) && !/[^0-9a-f]/.test(value));
    const bytes = new Uint8Array(value.length / 2);
    for (let i = 0; i < bytes.length; i++) bytes[i] = parseInt(value.slice(i * 2, i * 2 + 2), 16);
    return bytes;
  }

  function randomBytes(size) { return root.crypto.getRandomValues(new Uint8Array(size)); }

  async function derive(password, salt) {
    const bytes = encoder().encode(password);
    try {
      const material = await root.crypto.subtle.importKey("raw", bytes, "PBKDF2", false, ["deriveKey"]);
      return await root.crypto.subtle.deriveKey({name: "PBKDF2", hash: "SHA-256", salt, iterations},
        material, {name: "AES-GCM", length: 256}, false, ["encrypt", "decrypt"]);
    } finally { bytes.fill(0); }
  }

  function cipherParameters(iv) {
    return {name: "AES-GCM", iv, additionalData: encoder().encode(storageKey), tagLength: 128};
  }

  function parseEnvelope(raw) {
    requireCondition(typeof raw === "string" && raw.length <= maximumCipherBytes * 2 + 256);
    const envelope = JSON.parse(raw);
    requireCondition(exactKeys(envelope, ["version", "salt", "iv", "ciphertext"]) && envelope.version === version);
    return {
      salt: fromHex(envelope.salt, 16, true),
      iv: fromHex(envelope.iv, 12, true),
      ciphertext: fromHex(envelope.ciphertext, maximumCipherBytes, false)
    };
  }

  function canonicalEnvelope(raw) {
    requireCondition(typeof raw === "string" && raw.length <= backupLimit && !/[^\x20-\x7e]/.test(raw));
    const envelope = parseEnvelope(raw);
    const canonical = JSON.stringify({version, salt: hex(envelope.salt), iv: hex(envelope.iv), ciphertext: hex(envelope.ciphertext)});
    requireCondition(raw === canonical);
    return envelope;
  }

  async function encrypt(owner, rows, key, salt) {
    const iv = randomBytes(12);
    const bytes = encoder().encode(JSON.stringify({owner, rows}));
    try {
      const ciphertext = new Uint8Array(await root.crypto.subtle.encrypt(cipherParameters(iv), key, bytes));
      requireCondition(ciphertext.length <= maximumCipherBytes);
      return JSON.stringify({version, salt: hex(salt), iv: hex(iv), ciphertext: hex(ciphertext)});
    } finally { bytes.fill(0); }
  }

  async function decrypt(envelope, key, strict = false) {
    const bytes = new Uint8Array(await root.crypto.subtle.decrypt(cipherParameters(envelope.iv), key, envelope.ciphertext));
    try {
      const text = decoder().decode(bytes);
      const content = JSON.parse(text);
      requireCondition(exactKeys(content, ["owner", "rows"]) && content.owner !== null && canonicalOwner(content.owner) === content.owner);
      const rows = validatedRows(content.rows);
      if (strict) requireCondition(text === JSON.stringify({owner: content.owner, rows}));
      return {owner: content.owner, rows};
    } finally { bytes.fill(0); }
  }

  function makeSession(state) {
    function requireOpen() { requireCondition(state !== null, "O cofre está bloqueado."); }

    function requireCurrent(snapshot) {
      requireOpen();
      requireCondition(state === snapshot, "O cofre mudou nesta sessão. Confira os registros.");
      requireUnchanged(snapshot.raw);
    }

    async function saveChecked(rows, current, recheck) {
      requireOpen();
      requireCondition(typeof recheck === "function");
      const snapshot = state;
      const copies = validatedRows(rows);
      unchangedRows(snapshot.rows, copies);
      function checkSave() {
        requireCondition(typeof current === "function" && current() === true, "A sessão mudou. Gravação cancelada.");
        requireCurrent(snapshot);
      }
      return locked(async () => {
        checkSave();
        const raw = await encrypt(snapshot.owner, copies, snapshot.key, snapshot.salt);
        checkSave();
        const confirmed = await recheck();
        checkSave();
        if (confirmed !== true) return false;
        replaceStored(snapshot.raw, raw);
        state = {...snapshot, raw, rows: copies};
        return true;
      });
    }

    async function destroy() {
      requireOpen();
      const snapshot = state;
      requireCondition(snapshot.rows.length === 0, "Esvazie o cofre antes de apagá-lo.");
      await locked(() => {
        requireCurrent(snapshot);
        replaceStored(snapshot.raw, null);
        state = null;
      });
    }

    return Object.freeze({
      belongsTo(owner) { return state !== null && canonicalOwner(owner) === state.owner; },
      entries() { return state === null ? [] : state.rows.map(row => ({...row})); },
      backup() {
        requireOpen();
        requireCurrent(state);
        canonicalEnvelope(state.raw);
        return state.raw;
      },
      save(rows) { return saveChecked(rows, () => true, () => true); },
      saveChecked,
      close() { state = null; },
      destroy
    });
  }

  async function create(ownerUuid, password) {
    const owner = canonicalOwner(ownerUuid);
    requireCondition(owner !== null && validPassword(password), "Informe um titular e uma senha válidos.");
    return locked(async () => {
      requireUnchanged(null);
      const salt = randomBytes(16);
      const key = await derive(password, salt);
      const rows = [];
      const raw = await encrypt(owner, rows, key, salt);
      replaceStored(null, raw);
      return makeSession({owner, rows, key, salt, raw});
    });
  }

  async function unlock(password) {
    requireCondition(validPassword(password), "Informe uma senha válida.");
    const raw = readStored();
    let key, envelope, content;
    try {
      envelope = parseEnvelope(raw);
      key = await derive(password, envelope.salt);
      content = await decrypt(envelope, key);
    } catch (_) { throw new Error("Senha incorreta ou cofre inválido."); }
    requireUnchanged(raw);
    return makeSession({...content, key, salt: envelope.salt, raw});
  }

  async function restore(ownerUuid, password, raw, current) {
    const owner = canonicalOwner(ownerUuid);
    requireCondition(owner !== null && validPassword(password) && typeof current === "function" && current() === true,
      "Informe o titular e a senha válidos em uma sessão atual.");
    let content;
    try {
      const envelope = canonicalEnvelope(raw);
      const key = await derive(password, envelope.salt);
      content = await decrypt(envelope, key, true);
    } catch (_) { throw new Error("Senha incorreta ou cópia inválida."); }
    requireCondition(content.owner === owner, "A cópia pertence a outro diário.");
    return locked(async () => {
      requireCondition(current() === true, "A sessão mudou. Restauração cancelada.");
      requireUnchanged(null);
      const salt = randomBytes(16);
      const key = await derive(password, salt);
      const replacement = await encrypt(owner, content.rows, key, salt);
      requireCondition(current() === true, "A sessão mudou. Restauração cancelada.");
      replaceStored(null, replacement);
      return makeSession({owner, rows: content.rows, key, salt, raw: replacement});
    });
  }

  const api = Object.freeze({exists: () => readStored() !== null, create, unlock, restore, backupLimit});
  root.ClaraPocket = api;
  if (typeof module === "object" && module.exports) module.exports = api;
})(globalThis);
