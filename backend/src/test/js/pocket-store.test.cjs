"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const {webcrypto} = require("node:crypto");

const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/clara-pocket-store.js"), "utf8");
const storageKey = "clara-pocket-v1";
const owner = "00000000-0000-4000-8000-000000000001";
const other = "00000000-0000-4000-8000-000000000002";
const password = "synthetic-password-0";

function origin() {
  const storage = new Map();
  let tail = Promise.resolve();
  const failures = {read: false, write: false, remove: false};
  const localStorage = {
    getItem(key) { if (failures.read) throw new Error("private-read"); return storage.get(key) ?? null; },
    setItem(key, raw) { if (failures.write) throw new Error("private-write"); storage.set(key, raw); },
    removeItem(key) { if (failures.remove) throw new Error("private-remove"); storage.delete(key); }
  };
  const locks = {
    request(name, options, work) {
      assert.equal(name, storageKey);
      assert.equal(options.mode, "exclusive");
      const done = tail.then(() => work({name}));
      tail = done.catch(() => {});
      return done;
    }
  };
  return {storage, failures, localStorage, locks};
}

function client(host, locks = host.locks, crypto = webcrypto) {
  const context = vm.createContext({crypto, TextEncoder, TextDecoder,
    localStorage: host.localStorage, navigator: {locks}});
  return vm.runInContext(source + "\n;ClaraPocket;", context);
}

function row(number = 1, overrides = {}) {
  return {id: "pocket_00000000-0000-4000-8000-" + String(number).padStart(12, "0"),
    date: "2026-12-01", description: "Movimento sintético", amountMinor: 1234, kind: "EXPENSE", ...overrides};
}

function rows(session) { return JSON.parse(JSON.stringify(session.entries())); }

test("round trip keeps the account and financial rows encrypted in a single entry", async () => {
  const host = origin();
  const pocket = client(host);
  assert.equal(pocket.exists(), false);
  const session = await pocket.create(owner, password);
  assert.equal(pocket.exists(), true);
  assert.deepEqual([...host.storage.keys()], [storageKey]);
  assert.equal(session.belongsTo(owner), true);
  assert.equal(session.belongsTo(other), false);
  assert.equal(session.belongsTo(null), false);
  assert.deepEqual(rows(session), []);
  assert.deepEqual(Object.keys(session).sort(), ["backup", "belongsTo", "close", "destroy", "entries", "save", "saveChecked"]);
  const initial = JSON.parse(host.storage.get(storageKey));
  assert.equal(initial.version, 1);
  assert.equal(initial.salt.length, 32);
  assert.equal(initial.iv.length, 24);

  const input = [row()];
  await session.save(input);
  input[0].description = "alteração externa";
  const copied = session.entries();
  copied[0].amountMinor = 5;
  copied.push(row(2));
  assert.deepEqual(rows(session), [row()]);
  const raw = host.storage.get(storageKey);
  const saved = JSON.parse(raw);
  assert.equal(saved.salt, initial.salt);
  assert.notEqual(saved.iv, initial.iv);
  assert.notEqual(saved.ciphertext, initial.ciphertext);
  for (const value of [owner, password, row().description, row().id]) assert.equal(raw.includes(value), false);
  await assert.rejects(pocket.unlock("wrong-synthetic-password"), /incorreta|inválido/);
  const restored = await client(host).unlock(password);
  assert.equal(restored.belongsTo(owner), true);
  assert.deepEqual(rows(restored), [row()]);
  await assert.rejects(restored.destroy(), /Esvazie/);
  session.close();
  assert.deepEqual(rows(session), []);
  assert.equal(session.belongsTo(owner), false);
  await assert.rejects(session.save([]), /bloqueado/);
  await assert.rejects(session.destroy(), /bloqueado/);
  await restored.save([]);
  await restored.destroy();
  assert.equal(pocket.exists(), false);
  assert.equal(restored.belongsTo(owner), false);
  await assert.rejects(restored.save([]), /bloqueado/);
});

test("cópia cifrada e restauração preservam linhas e IDs com salt e IV novos", async () => {
  const source = origin(), target = origin();
  const pocket = client(source), destination = client(target);
  const session = await pocket.create(owner, password);
  await session.save([row(), row(2)]);
  const backup = session.backup();
  assert.equal(backup, source.storage.get(storageKey));
  assert.ok(backup.length <= pocket.backupLimit);
  assert.equal(typeof pocket.backupLimit, "number");
  assert.ok(!backup.includes(row().description) && !backup.includes(owner));
  const restored = await destination.restore(owner, password, backup, () => true);
  assert.deepEqual(rows(restored), [row(), row(2)]);
  const before = JSON.parse(backup), after = JSON.parse(restored.backup());
  assert.notEqual(after.salt, before.salt);
  assert.notEqual(after.iv, before.iv);
  const raw = target.storage.get(storageKey);
  await assert.rejects(destination.restore(owner, password, backup, () => true));
  assert.equal(target.storage.get(storageKey), raw);
  session.close(); restored.close();
  assert.throws(() => session.backup(), /bloqueado/);
});

test("cópia desatualizada, senha errada, titular diferente e formatos não canônicos são recusados", async () => {
  const source = origin(), target = origin();
  const pocket = client(source), destination = client(target);
  const session = await pocket.create(owner, password);
  const backup = session.backup();
  const stale = await pocket.unlock(password);
  await session.save([row()]);
  assert.throws(() => stale.backup(), /mudou/);
  const parsed = JSON.parse(backup);
  const invalid = [backup + "\n", " " + backup, backup + "texto", backup.replace('"version":1', '"version":1,"version":1'),
    JSON.stringify({...parsed, extra:true}), JSON.stringify({...parsed, version:2}),
    JSON.stringify({...parsed, ciphertext:parsed.ciphertext.slice(0, -2) + (parsed.ciphertext.endsWith("00") ? "01" : "00")}),
    "x".repeat(destination.backupLimit + 1)];
  for (const raw of invalid) {
    await assert.rejects(destination.restore(owner, password, raw, () => true));
    assert.equal(target.storage.size, 0);
  }
  await assert.rejects(destination.restore(owner, "wrong-synthetic-password", backup, () => true));
  await assert.rejects(destination.restore(other, password, backup, () => true), /outro diário/);
  await assert.rejects(destination.restore(owner, password, backup, () => false));
  assert.equal(target.storage.size, 0);
  session.close(); stale.close();
});

test("restaurações concorrentes e sessão cancelada nunca sobrescrevem", async () => {
  const source = origin(), target = origin();
  const session = await client(source).create(owner, password);
  await session.save([row()]);
  const backup = session.backup(), a = client(target), b = client(target);
  const results = await Promise.allSettled([
    a.restore(owner, password, backup, () => true), b.restore(owner, password, backup, () => true)
  ]);
  assert.equal(results.filter(result => result.status === "fulfilled").length, 1);
  results.find(result => result.status === "fulfilled").value.close();
  const raw = target.storage.get(storageKey);
  await assert.rejects(a.restore(owner, password, backup, () => true));
  assert.equal(target.storage.get(storageKey), raw);
  const empty = origin();
  let checks = 0;
  await assert.rejects(client(empty).restore(owner, password, backup, () => ++checks < 2));
  assert.equal(empty.storage.size, 0);
  session.close();
});

test("conteúdo autenticado com chaves JSON duplicadas também é recusado", async () => {
  const source = origin(), target = origin();
  const session = await client(source).create(owner, password);
  const envelope = JSON.parse(session.backup());
  const material = await webcrypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveKey"]);
  const key = await webcrypto.subtle.deriveKey({name:"PBKDF2", hash:"SHA-256", iterations:600000,
    salt:Buffer.from(envelope.salt, "hex")}, material, {name:"AES-GCM", length:256}, false, ["encrypt"]);
  const iv = webcrypto.getRandomValues(new Uint8Array(12));
  const plaintext = '{"owner":"' + owner + '","owner":"' + owner + '","rows":[]}';
  const ciphertext = await webcrypto.subtle.encrypt({name:"AES-GCM", iv, tagLength:128,
    additionalData:new TextEncoder().encode(storageKey)}, key, new TextEncoder().encode(plaintext));
  const raw = JSON.stringify({...envelope, iv:Buffer.from(iv).toString("hex"), ciphertext:Buffer.from(ciphertext).toString("hex")});
  await assert.rejects(client(target).restore(owner, password, raw, () => true));
  assert.equal(target.storage.size, 0);
  session.close();
});

test("concurrent creation and stale sessions cannot replace a newer vault", async () => {
  const host = origin();
  const a = client(host), b = client(host);
  const created = await Promise.allSettled([a.create(owner, password), b.create(other, password)]);
  assert.deepEqual(created.map(result => result.status), ["fulfilled", "rejected"]);
  const first = created[0].value;
  const stale = await b.unlock(password);
  await first.save([row()]);
  const raw = host.storage.get(storageKey);
  await assert.rejects(stale.save([row(2)]), /mudou/);
  await assert.rejects(stale.destroy(), /mudou/);
  await assert.rejects(b.create(other, password), /mudou/);
  assert.equal(host.storage.get(storageKey), raw);
  const restored = await b.unlock(password);
  assert.equal(restored.belongsTo(other), false);
  assert.deepEqual(rows(restored), [row()]);
  assert.equal(client(origin()).exists(), false);
});

test("same-session races and close while waiting cannot commit stale edits", async () => {
  const host = origin();
  const session = await client(host).create(owner, password);
  const results = await Promise.allSettled([session.save([row()]), session.save([row(2)])]);
  assert.deepEqual(results.map(result => result.status), ["fulfilled", "rejected"]);
  assert.deepEqual(rows(session), [row()]);
  const raw = host.storage.get(storageKey);
  const pending = session.save([]);
  session.close();
  await assert.rejects(pending, /bloqueado/);
  assert.equal(host.storage.get(storageKey), raw);
  assert.deepEqual(rows(session), []);
});

test("a finished edit while waiting for another tab is checked under the vault lock", async () => {
  const host = origin(), pocket = client(host);
  const session = await pocket.create(owner, password);
  await session.save([row(), row(2)]);
  const original = host.storage.get(storageKey);
  let release, edited = false, previews = 0;
  const held = new Promise(resolve => { release = resolve; });
  const other = host.locks.request(storageKey, {mode:"exclusive"}, () => held);
  const pending = session.saveChecked([row(2)], () => true, async () => {
    previews++;
    return !edited;
  });
  await Promise.resolve();
  assert.equal(previews, 0);
  edited = true;
  release();
  await other;
  assert.equal(await pending, false);
  assert.equal(previews, 1);
  assert.equal(host.storage.get(storageKey), original);
  assert.deepEqual(rows(await pocket.unlock(password)), [row(), row(2)]);
  assert.equal(await session.saveChecked([row(2)], () => true, async () => true), true);
  assert.deepEqual(rows(await pocket.unlock(password)), [row(2)]);
});

test("a failed final preview, a non-boolean answer or a session change never replaces the vault", async () => {
  const host = origin(), pocket = client(host);
  const session = await pocket.create(owner, password);
  await session.save([row()]);
  const original = host.storage.get(storageKey);
  let current = true;
  await assert.rejects(session.saveChecked([], () => current, async () => { throw new Error("offline"); }), /offline/);
  assert.equal(await session.saveChecked([], () => current, async () => "true"), false);
  await assert.rejects(session.saveChecked([], () => current, null));
  await assert.rejects(session.saveChecked([], () => current, async () => {
    current = false;
    return true;
  }), /sessão mudou/);
  assert.equal(host.storage.get(storageKey), original);
  assert.deepEqual(rows(await pocket.unlock(password)), [row()]);
});

test("canceling a cleanup while a different tab owns the lock preserves the original vault", async () => {
  const host = origin();
  const pocket = client(host);
  const session = await pocket.create(owner, password);
  await session.save([row(), row(2)]);
  const original = host.storage.get(storageKey);
  let release, current = true;
  const held = new Promise(resolve => { release = resolve; });
  const other = host.locks.request(storageKey, {mode:"exclusive"}, () => held);
  const pending = session.saveChecked([row(2)], () => current, async () => true);
  current = false;
  release();
  await other;
  await assert.rejects(pending, /sessão mudou/);
  assert.equal(host.storage.get(storageKey), original);
  assert.deepEqual(rows(session), [row(), row(2)]);
  // A fully current request may still complete after the canceled one.
  await session.saveChecked([row(2)], () => true, async () => true);
  assert.deepEqual(rows(await pocket.unlock(password)), [row(2)]);
});

test("the final cleanup check runs after encryption and rejects an invalid confirmation", async () => {
  const host = origin();
  let current = true, cancel = false;
  const crypto = {
    getRandomValues: bytes => webcrypto.getRandomValues(bytes),
    subtle: {
      importKey: (...args) => webcrypto.subtle.importKey(...args),
      deriveKey: (...args) => webcrypto.subtle.deriveKey(...args),
      async encrypt(...args) {
        const bytes = await webcrypto.subtle.encrypt(...args);
        if (cancel) current = false;
        return bytes;
      }
    }
  };
  const session = await client(host, host.locks, crypto).create(owner, password);
  await session.save([row()]);
  const original = host.storage.get(storageKey);
  cancel = true;
  await assert.rejects(session.saveChecked([], () => current, async () => true), /sessão mudou/);
  assert.equal(current, false);
  for (const invalid of [null, true, () => 1, () => Promise.resolve(true)]) {
    await assert.rejects(session.saveChecked([], invalid, async () => true));
  }
  assert.equal(host.storage.get(storageKey), original);
  assert.deepEqual(rows(await client(host).unlock(password)), [row()]);
});

test("storage exceptions and missing locks do not alter stored data", async () => {
  const host = origin();
  const pocket = client(host);
  const withoutLocks = client(host, null);
  await assert.rejects(withoutLocks.create(owner, password), /gravação segura/);
  host.failures.read = true;
  assert.throws(() => pocket.exists(), /indisponível/);
  await assert.rejects(pocket.create(owner, password), /indisponível/);
  host.failures.read = false;
  host.failures.write = true;
  await assert.rejects(pocket.create(owner, password), /gravar/);
  assert.equal(pocket.exists(), false);
  host.failures.write = false;
  const session = await pocket.create(owner, password);
  const unlockedWithoutLocks = await withoutLocks.unlock(password);
  const raw = host.storage.get(storageKey);
  await assert.rejects(unlockedWithoutLocks.save([row()]), /gravação segura/);
  await assert.rejects(unlockedWithoutLocks.destroy(), /gravação segura/);
  host.failures.write = true;
  await assert.rejects(session.save([row()]), /gravar/);
  assert.deepEqual(rows(session), []);
  assert.equal(host.storage.get(storageKey), raw);
  host.failures.write = false;
  host.failures.remove = true;
  await assert.rejects(session.destroy(), /gravar/);
  assert.equal(host.storage.get(storageKey), raw);
  assert.equal(session.belongsTo(owner), true);
  host.failures.remove = false;
  await session.destroy();
  assert.equal(pocket.exists(), false);
});

test("invalid or altered persisted data requires an error without changing storage", async () => {
  const host = origin(), pocket = client(host);
  await pocket.create(owner, password);
  const envelope = JSON.parse(host.storage.get(storageKey));
  const modified = {...envelope, ciphertext: (envelope.ciphertext[0] === "0" ? "1" : "0") + envelope.ciphertext.slice(1)};
  for (const raw of [JSON.stringify({...envelope, version: 2}), JSON.stringify(modified), "{", "null"]) {
    host.storage.set(storageKey, raw);
    await assert.rejects(pocket.unlock(password), /cofre inválido/);
    assert.equal(host.storage.get(storageKey), raw);
    assert.equal(pocket.exists(), true);
  }
});

test("validates passwords, UUIDs, all CSV fields, limits and immutable existing IDs", async () => {
  const host = origin(), pocket = client(host);
  for (const invalid of ["short", "x".repeat(129), " " + password, password + " "]) {
    await assert.rejects(pocket.create(owner, invalid), /válidos/);
    await assert.rejects(pocket.unlock(invalid), /válida/);
  }
  await assert.rejects(pocket.create(owner + "\n", password), /válidos/);
  const session = await pocket.create(owner, password);
  const raw = host.storage.get(storageKey);
  for (const invalid of [
    {id: "pocket_" + owner.toUpperCase().replace("000001", "00000A")},
    {id: row().id + "\n"}, {id: "bad"}, {date: "0000-01-01"}, {date: "9999-01-01"},
    {date: "2026-02-29"}, {date: "1900-02-29"}, {date: "2026-06-31"}, {date: "2026-13-01"}, {date: "2026-01-01\n"},
    {description: ""}, {description: "x".repeat(121)}, {description: " leading"}, {description: "trailing "},
    {description: "quoted\"text"}, {description: "two,fields"}, {description: "line\nbreak"}, {description: "control\x7f"},
    {description: "control\x85"}, {description: "\ud800"}, {amountMinor: "123"}, {amountMinor: 1.5},
    {amountMinor: 0}, {amountMinor: -1}, {amountMinor: 100000000000}, {kind: "OTHER"}, {extra: "unwanted"}
  ]) {
    await assert.rejects(session.save([row(1, invalid)]), /inválidos/);
  }
  await assert.rejects(session.save([row(), row()]), /inválidos/);
  await assert.rejects(session.save(Array.from({length: 101}, (_, index) => row(index))), /inválidos/);
  assert.equal(host.storage.get(storageKey), raw);
  const kinds = ["EXPENSE", "INCOME", "CARD_PURCHASE", "INVOICE_PAYMENT", "OWN_TRANSFER", "INVESTMENT_MOVEMENT"];
  const valid = kinds.map((kind, index) => row(index, {kind, date: "2000-02-29", amountMinor: 99999999999}));
  valid.push(row(7, {date: "0001-01-01"}), row(8, {date: "9998-12-31"}));
  await session.save(valid);
  for (const change of [{date: "2026-01-01"}, {description: "Outro"}, {kind: "INCOME"}, {amountMinor: 1}]) {
    const altered = valid.map((item, index) => index === 0 ? {...item, ...change} : item);
    await assert.rejects(session.save(altered), /não pode ser alterada/);
  }
  const remaining = valid.slice(1);
  await session.save(remaining);
  assert.deepEqual(rows(session), remaining);
});
