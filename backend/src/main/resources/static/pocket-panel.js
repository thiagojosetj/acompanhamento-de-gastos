/* Optional bridge. Only the authenticated page can load this script. */
(function (root) {
  "use strict";
  const field = name => document.getElementById("pocket-" + name);
  const files = ["/bolso.html", "/bolso.css", "/bolso.js", "/clara-pocket-store.js"];
  const script = "/clara-worker.js";
  const cacheName = "clara-bolso-v3";
  const withSetupLock = task => navigator.locks.request("clara-offline-setup", {mode: "exclusive"}, task);

  function ourWorker(registration) {
    if (!registration) return;
    const absolute = new URL(script, location.origin).href;
    if (registration.scope !== location.origin + "/" ||
        [registration.installing, registration.waiting, registration.active]
          .some(worker => worker && worker.scriptURL !== absolute)) throw new Error();
  }

  async function cacheComplete() {
    if (!await caches.has(cacheName)) return false;
    const cache = await caches.open(cacheName);
    const mime = ["text/html", "text/css", "text/javascript|application/javascript", "text/javascript|application/javascript"];
    if ((await cache.keys()).length !== files.length) return false;
    for (const [index, path] of files.entries()) {
      const response = await cache.match(path);
      const type = response?.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase();
      if (response?.status !== 200 || response.redirected || response.url !== location.origin + path
          || !mime[index].split("|").includes(type) || !(await response.arrayBuffer()).byteLength) return false;
    }
    return true;
  }

  function requestWorker(worker, type, expected, timeout) {
    if (worker.scriptURL !== new URL(script, location.origin).href) throw new Error();
    return new Promise((resolve, reject) => {
      const channel = new MessageChannel();
      const finish = ok => {
        clearTimeout(timer);
        channel.port1.close();
        if (ok) resolve(); else reject(new Error());
      };
      const timer = setTimeout(() => finish(false), timeout);
      channel.port1.onmessage = event => finish(event.data?.type === expected && event.data.ok === true);
      try { worker.postMessage({type}, [channel.port2]); }
      catch { finish(false); }
    });
  }

  async function install(current) {
    if (!root.isSecureContext || !navigator.locks || !root.crypto?.subtle) throw new Error();
    const existing = await navigator.serviceWorker.getRegistration("/");
    ourWorker(existing);
    if (!current()) return;
    const registration = existing?.active?.state === "activated" ? existing
      : await navigator.serviceWorker.register(script, {scope: "/", updateViaCache: "none"});
    ourWorker(registration);
    for (let attempt = 0; attempt < 100 && current(); attempt++) {
      if (registration.active?.state === "activated") break;
      if (!registration.installing && !registration.waiting && !registration.active) throw new Error();
      await new Promise(resolve => setTimeout(resolve, 100));
    }
    if (!current()) return;
    ourWorker(registration);
    const active = registration.active;
    const ready = () => active?.state === "activated" && registration.active === active
      && !registration.installing && !registration.waiting
      && (!navigator.serviceWorker.controller || navigator.serviceWorker.controller === active);
    if (!ready()) throw new Error();
    await requestWorker(active, "CLARA_CHECK_VERSION", cacheName, 4000);
    if (!current() || !ready()) throw new Error();
    if (!await cacheComplete()) {
      if (!current()) return;
      const latest = await navigator.serviceWorker.getRegistration("/");
      ourWorker(latest);
      if (!current()) return;
      if (latest?.active !== active || !ready()) throw new Error();
      await requestWorker(active, "CLARA_REPAIR_V1", "CLARA_REPAIRED_V1", 20000);
    }
    if (!current() || !await cacheComplete() || !ready()) throw new Error();
  }

  async function disable(current) {
    const registration = await navigator.serviceWorker.getRegistration("/");
    ourWorker(registration);
    if (!current()) return;
    if (registration && !await registration.unregister()) throw new Error();
    for (const name of await caches.keys()) {
      if (/^clara-bolso-v[0-9]+$/.test(name)) await caches.delete(name);
    }
  }

  function csv(entries) {
    const body = ["id,date,description,amount_minor,kind", ...entries.map(row =>
      [row.id, row.date, row.description, row.amountMinor, row.kind].join(","))].join("\n");
    if (new TextEncoder().encode(body).length > 65536) throw new Error();
    return body;
  }

  async function verify(ctx) {
    if (!ctx.current()) return false;
    const response = await ctx.fetchLedger("/api/csrf", {cache: "no-store"});
    if (!response.ok || response.redirected) throw new Error();
    return ctx.current();
  }

  async function matchingCopies(ctx, body, csrf) {
    const headers = {...csrf, "Content-Type": "text/csv", "X-Clara-Pocket": "3"};
    if (!ctx.current() || ctx.busy()) throw new Error();
    // The last preview runs under the vault lock. Never wait indefinitely for the network there.
    const response = await ctx.fetchLedger("/api/manual-csv/preview",
      {method: "POST", headers, body, cache: "no-store", signal: AbortSignal.timeout(15000)});
    if (!response.ok || response.redirected || !ctx.current()) throw new Error();
    const rows = await response.json();
    if (!ctx.current() || ctx.busy() || !ctx.matchesCsvPreview(rows, body)) throw new Error();
    return rows.map(row => row.state === "REPEATED" && row.matchesCurrent === true);
  }

  async function clean(ctx, session, entries, body) {
    const matches = await matchingCopies(ctx, body, await ctx.csrf());
    const remaining = entries.filter((_, i) => !matches[i]);
    const count = entries.length - remaining.length;
    if (!count) return "Nenhum item idêntico no diário atual. O cofre foi preservado.";
    if (!ctx.current() || ctx.busy() || !root.confirm("Remover do cofre " + count +
        " item(ns) com data, descrição, valor e tipo iguais aos do diário? " +
        remaining.length + " ficarão no aparelho.")) return "O cofre foi preservado.";
    if (!await verify(ctx) || ctx.busy()) throw new Error();
    const headers = await ctx.csrf();
    const saved = await session.saveChecked(remaining, () => ctx.current() && !ctx.busy(), async () => {
      const rechecked = await matchingCopies(ctx, body, headers);
      return matches.every((match, i) => match === rechecked[i]);
    });
    if (!saved) return "Os lançamentos mudaram durante a confirmação. O cofre foi preservado. Confira novamente.";
    return "Itens já importados removidos do aparelho. Restam " + remaining.length + " no cofre.";
  }

  async function start(ctx) {
    if (!await verify(ctx)) return;
    await withSetupLock(() => ctx.current() && install(ctx.current));
    if (!ctx.current()) return;
    await (ctx.loadStore ? ctx.loadStore() : import("/clara-pocket-store.js"));
    if (!ctx.current()) return;
    if (typeof root.ClaraPocket.restore !== "function" || !Number.isSafeInteger(root.ClaraPocket.backupLimit)) throw new Error();
    const message = field("feedback");
    let running = false;
    function refresh() {
      const saved = root.ClaraPocket.exists();
      field("setup").hidden = true;
      field("tools").hidden = field("disable").hidden = false;
      field("new").hidden = saved;
      field("saved").hidden = field("open").hidden = !saved;
      field("key").autocomplete = saved ? "current-password" : "new-password";
      field("instructions").textContent = saved
        ? "Use a senha a cada operação. Preparar copia o lote para revisão. Conferir e limpar envia os itens para comparação com o diário e pede sua confirmação antes de remover cópias."
        : "Crie uma senha diferente da senha do diário, com 12 a 128 caracteres e sem espaços nas pontas. Não há recuperação.";
    }
    refresh();
    message.textContent = "Tela offline disponível neste navegador.";
    const buttons = ["create", "restore", "import", "clean", "remove", "disable"].map(field);
    const lock = active => { running = active; for (const button of buttons) button.disabled = active; };
    lock(false);
    async function operate(action) {
      if (!ctx.current() || running) return;
      const password = field(action === "restore" ? "restore-key" : "key").value, repeat = field("repeat").value;
      const file = action === "restore" ? field("file").files?.[0] : null;
      field("key").value = field("repeat").value = field("restore-key").value = "";
      let session;
      lock(true);
      message.textContent = "Conferindo…";
      try {
        if (action === "disable") {
          if (!root.confirm("Desativar o acesso offline neste navegador? O cofre permanece salvo. Para voltar a usá-lo, prepare novamente quando estiver online.")) {
            message.textContent = "Acesso mantido.";
            return;
          }
          await withSetupLock(() => ctx.current() && disable(ctx.current));
          if (ctx.current()) {
            ctx.reset();
            message.textContent = "Acesso offline desativado. Feche as abas da Clara. O conteúdo do cofre foi preservado.";
          }
          return;
        }
        if (password.trim() !== password || [...password].length < 12 || [...password].length > 128 ||
            (action === "create" && password !== repeat)) {
          message.textContent = "Confira a senha de 12 a 128 caracteres e a repetição ao criar.";
          return;
        }
        if (!await verify(ctx)) return;
        if (action === "restore") {
          if (field("file").files?.[0] !== file) throw new Error();
          if (!file || !file.size || file.size > root.ClaraPocket.backupLimit) {
            message.textContent = "Selecione uma cópia .claracofre válida.";
            return;
          }
          const raw = new TextDecoder("utf-8", {fatal: true, ignoreBOM: true}).decode(await file.arrayBuffer());
          if (!ctx.current() || field("file").files?.[0] !== file) throw new Error();
          session = await root.ClaraPocket.restore(ctx.owner, password, raw,
            () => ctx.current() && field("file").files?.[0] === file);
          if (!ctx.current()) return;
          field("file").value = "";
          field("recovery").open = false;
          refresh();
          message.textContent = "Cópia recuperada neste aparelho. Confira as pendências antes de importar.";
          return;
        }
        if (action === "create") {
          session = await root.ClaraPocket.create(ctx.owner, password);
          if (!ctx.current()) return;
          field("file").value = "";
          field("recovery").open = false;
          refresh();
          message.textContent = "Cofre criado. Abra a captura offline e teste com o aparelho desconectado.";
          return;
        }
        session = await root.ClaraPocket.unlock(password);
        if (!ctx.current()) return;
        if (!session.belongsTo(ctx.owner)) {
          message.textContent = "O cofre pertence a outro diário. Volte à conta que o criou.";
          return;
        }
        const entries = session.entries();
        if (action === "remove") {
          if (entries.length) { message.textContent = "Ainda há itens no cofre. Confira-os antes de remover."; return; }
          if (!root.confirm("Remover o cofre vazio deste aparelho?")) { message.textContent = "Cofre mantido."; return; }
          if (!await verify(ctx)) return;
          await session.destroy();
          if (ctx.current()) { refresh(); message.textContent = "Cofre vazio removido."; }
          return;
        }
        if (!entries.length) { message.textContent = "O cofre está vazio."; return; }
        const body = csv(entries);
        if (ctx.busy()) { message.textContent = "Finalize a operação do diário antes de continuar."; return; }
        if (action === "clean") {
          const result = await clean(ctx, session, entries, body);
          if (ctx.current()) message.textContent = result;
          return;
        }
        if (!await verify(ctx) || ctx.busy()) throw new Error();
        if (ctx.staged() && ctx.staged() !== body && !root.confirm("Substituir o conteúdo CSV atual pelo lote do aparelho?")) {
          message.textContent = "O lote atual foi mantido.";
          return;
        }
        if (!ctx.current() || ctx.busy()) return;
        ctx.stage(body);
        message.textContent = "Lote preparado. Após confirmar a importação, volte para conferir e limpar os itens já importados.";
      } catch {
        if (ctx.current()) message.textContent = "Operação não concluída. Confira a senha, a conexão e o cofre. Se outra aba mudou os dados, atualize a página.";
      } finally {
        session?.close();
        if (ctx.current()) lock(false);
      }
    }
    for (const button of buttons) button.onclick = () => operate(button.id.slice(7));
  }
  root.ClaraPocketPanel = {start};
})(globalThis);
