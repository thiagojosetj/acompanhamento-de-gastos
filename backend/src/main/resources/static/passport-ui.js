(function (root) {
  "use strict";
  const validTime = v => typeof v === "string" && Number.isFinite(Date.parse(v));
  const civilDate = value => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) &&
    validTime(value) && new Date(value).toISOString().slice(0, 10) === value;
  const day = 86400000;
  const dateLabel = value => value.split("-").reverse().join("/");
  const instant = value => typeof value === "string" &&
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?Z$/.test(value) &&
    civilDate(value.slice(0, 10)) && validTime(value);
  function sourceDates(source, checkedAt) {
    if (source.state !== "OK" || !civilDate(source.from) || !civilDate(source.to) ||
        Date.parse(source.to) - Date.parse(source.from) !== 29 * day ||
        !instant(source.updatedAt) || !instant(checkedAt)) return null;
    const age = Date.parse(checkedAt) - Date.parse(source.updatedAt);
    if (age < 0) return null;
    return {
      period: dateLabel(source.from) + " a " + dateLabel(source.to),
      updated: new Date(source.updatedAt).toLocaleString("pt-BR", {dateStyle:"short", timeStyle:"short"}),
      delayed: age >= day
    };
  }
  function guidance(nextStep) {
    switch (nextStep) {
      case "CONSENT":
        return "Confira no Passport se o compartilhamento está ativo para a conta ou o cartão e seus movimentos. Se necessário, renove a autorização no banco.";
      case "CONNECTION":
        return "Confira a conexão no Passport e se o item escolhido no computador corresponde a esta instituição. Para mudar a seleção, reabra o iniciador no PC.";
      case "TRY_LATER":
        return "Aguarde alguns minutos e use Atualizar leitura. As outras instituições podem ser revisadas enquanto isso.";
      default:
        return "Confira o compartilhamento no Passport e tente novamente.";
    }
  }
  function accountLabels(accounts) {
    const labels = accounts.map(a => {
      const label = a.card ? "Cartão" : "Conta";
      return accounts.filter(other => other.card === a.card).length > 1
        ? label + " · ref. " + a.key.slice(-6).toUpperCase() : label;
    });
    return new Set(labels).size === labels.length && new Set(accounts.map(a => a.key)).size === accounts.length
      ? labels : null;
  }
  const validId = (id, card) => typeof id === "string" &&
    (card ? /^ofx_card_[a-f0-9]{32}$/ : /^ofx_[a-f0-9]{32}$/).test(id);
  function validMovement(row, card) {
    if (!row || !validId(row.id, card) || typeof row.date !== "string" ||
        !/^\d{4}-\d{2}-\d{2}$/.test(row.date) || !validTime(row.date) ||
        new Date(row.date).toISOString().slice(0,10) !== row.date ||
        typeof row.description !== "string" || !row.description || row.description.length > 120 ||
        row.description.trim() !== row.description || /[\x00-\x1f\x7f",]/.test(row.description) ||
        typeof row.amountMinor !== "string" || !/^-?[1-9][0-9]{0,10}$/.test(row.amountMinor)) return false;
    return row.type === "DEBIT" ? row.amountMinor.startsWith("-") :
      row.type === "CREDIT" && !row.amountMinor.startsWith("-");
  }
  function reviewRows(account, period) {
    if (!account || typeof account.card !== "boolean" || !Array.isArray(account.movements) ||
        account.movements.length > 200 || !account.movements.length) return null;
    const ids = new Set();
    for (const row of account.movements) {
      if (!validMovement(row, account.card) || ids.has(row.id) ||
          period && (row.date < period.from || row.date > period.to)) return null;
      ids.add(row.id);
    }
    return account.movements.map(({id,date,description,amountMinor,type}) => ({id,date,description,amountMinor,type}));
  }
  function reviewOptions(account, period) {
    const rows = reviewRows(account, period);
    if (!rows) return null;
    let imported = 0, uncertain = 0;
    const all = rows.map((row, i) => {
      const value = account.movements[i].history;
      const history = ["NEW","IMPORTED","CHECK"].includes(value) ? value : "UNKNOWN";
      if (history === "IMPORTED") imported++;
      if (history === "UNKNOWN" || history === "CHECK") uncertain++;
      return {...row, history};
    });
    return {all, remaining:all.filter(row => row.history !== "IMPORTED"), imported, uncertain};
  }
  function selection(banks) {
    if (!Array.isArray(banks) || !banks.length || banks.length > 3 ||
        new Set(banks).size !== banks.length || !banks.every(bank => ["btg","rico","xp"].includes(bank))) return null;
    return [...banks].sort().join(",");
  }
  function create(deps) {
    const {byId, fetchLedger, send, identity, clearOfx, ofxVersion, hasReview, render, unauthorized} = deps;
    const loadReview = deps.loadReview ?? (async () => { await import("/ofx-review.js"); });
    const minute = 60 * 1000, interval = 60 * minute;
    let generation = 0, running = false, timer = null, expiry = null, deadline = 0, next = null;
    let initialRetry = false, busyRetry = false, channel = null;
    let mobile = false, masked = false, visibilityVersion = 0, resumeQueued = false;
    let reviewVersion = null, reviewReady = false, reviewEdits = 0, started = false, stopped = false;
    let sessionMatches = null, lastAttempt = null, lastCheck = null, nextKind = null, statusConfirmed = false;
    let readSummary = "", authorizedBanks = null;
    const panel = byId("passport-panel"), results = byId("passport-results");
    const message = byId("passport-message");
    const status = byId("passport-status"), read = byId("passport-read"), revoke = byId("passport-revoke");
    const agenda = byId("passport-agenda"), attempt = byId("passport-last-attempt"), check = byId("passport-last-check");
    const upcoming = byId("passport-next-attempt"), limit = byId("passport-grant-deadline");
    const say = value => { message.textContent = value; };
    const clearTimers = () => { clearTimeout(timer); clearTimeout(expiry); timer = expiry = null; };
    const timeLabel = value => new Date(value).toLocaleString("pt-BR", {dateStyle:"short", timeStyle:"short"});
    function defer(delay, kind = "hour") {
      next = Date.now() + delay;
      nextKind = kind;
    }
    function paintAgenda() {
      agenda.hidden = stopped || panel.hidden || document.hidden || !sessionMatches?.() || Date.now() >= deadline;
      if (agenda.hidden) {
        attempt.textContent = check.textContent = upcoming.textContent = limit.textContent = "";
        return;
      }
      // The phone conceals previously confirmed details until access is verified again.
      const hideDetails = masked || (mobile && !statusConfirmed);
      attempt.textContent = hideDetails ? "Aguardando verificação" : lastAttempt === null ? "Nenhuma ainda" : timeLabel(lastAttempt);
      check.textContent = hideDetails ? "Aguardando verificação" : lastCheck === null ? "Nenhuma ainda" : timeLabel(lastCheck);
      limit.textContent = hideDetails ? "Aguardando verificação" : timeLabel(deadline) + (statusConfirmed ? "" : " (último prazo confirmado)");
      if (running) upcoming.textContent = running === "status" ? "Verificando conexão…" : "Tentativa de leitura em andamento…";
      else if (next === null || next >= deadline) upcoming.textContent = "Sem tentativa prevista antes do fim da autorização";
      else if (next <= Date.now()) upcoming.textContent = "Tentativa pendente nesta aba";
      else if (!statusConfirmed || masked) upcoming.textContent = "Nova tentativa de acesso prevista para " + timeLabel(next);
      else {
        const label = nextKind === "busy" ? "Repetição por consulta ocupada prevista para " :
          nextKind === "unavailable" ? "Nova tentativa após indisponibilidade prevista para " : "Leitura automática prevista para ";
        upcoming.textContent = label + timeLabel(next);
      }
    }
    function mobileReview() {
      return mobile && reviewVersion !== null && reviewVersion === ofxVersion();
    }
    function syncPrepare(ready = reviewReady) {
      if (!mobileReview()) return;
      reviewReady = ready;
      byId("ofx-prepare").disabled = !ready || !!running || masked;
    }
    function cover(lock) {
      if (!mobile) return;
      masked = results.hidden = lock;
      if (lock && !stopped) say("Aguardando verificação da conexão.");
      if (mobileReview()) {
        byId("ofx-actions").toggleAttribute("data-passport-locked", lock);
        syncPrepare();
      }
    }
    function clearResults() {
      readSummary = "";
      results.replaceChildren();
    }
    function reset() {
      generation++; running = false; started = stopped = false; deadline = 0; next = null; clearTimers();
      authorizedBanks = null;
      sessionMatches = lastAttempt = lastCheck = nextKind = null;
      statusConfirmed = false;
      initialRetry = busyRetry = false;
      mobile = masked = resumeQueued = results.hidden = false;
      if (channel) { channel.close(); channel = null; }
      panel.hidden = true; clearResults(); say("");
      paintAgenda();
      status.disabled = read.disabled = revoke.disabled = false;
      if (reviewVersion !== null && reviewVersion === ofxVersion()) clearOfx();
      reviewVersion = null;
    }
    function context() {
      const g = generation;
      return () => generation === g && sessionMatches?.();
    }
    function expire(show = true) {
      reset(); started = stopped = true;
      if (!show) return;
      panel.hidden = false;
      say("Conexão local encerrada. Abra o iniciador de bancos para uma nova autorização.");
      status.disabled = read.disabled = revoke.disabled = true;
    }
    function schedule() {
      clearTimeout(timer);
      paintAgenda();
      if (stopped || next === null || document.hidden) return;
      timer = setTimeout(() => { if (!document.hidden) update(false); }, Math.max(0, next - Date.now()));
    }
    function arm(expires) {
      deadline = Date.parse(expires);
      clearTimeout(expiry);
      expiry = setTimeout(expire, Math.max(0, deadline - Date.now()));
    }
    function element(tag, value) {
      const el = document.createElement(tag);
      if (value) el.textContent = value;
      return el;
    }
    function paint(data, current) {
      if (!validTime(data.checkedAt) || !validTime(data.expiresAt)) throw new Error();
      const fragment = document.createDocumentFragment();
      let unavailable = 0, emptySources = 0, reviewable = false;
      for (const source of data.sources) {
        if (!["OK","UNAVAILABLE"].includes(source.state) || !Array.isArray(source.accounts) ||
            source.accounts.length > 10 || (source.state !== "OK" && source.accounts.length)) throw new Error();
        const section = element("section");
        section.className = "passport-source";
        const institution = {btg:"BTG Pactual", rico:"Rico", xp:"XP Banking"}[source.bank];
        section.append(element("h3", institution));
        const dates = sourceDates(source, data.checkedAt);
        if (!dates) {
          unavailable++;
          const warning = element("p", source.state === "OK" ? "Não foi possível confirmar o período. Atualize a leitura." :
            "Leitura indisponível. " + guidance(source.nextStep));
          warning.className = "passport-warning";
          section.append(warning);
          fragment.append(section);
          continue;
        }
        const updated = element("time", "Atualização no Passport em " + dates.updated);
        updated.dateTime = source.updatedAt;
        section.append(element("p", "Período de " + dates.period), updated);
        if (dates.delayed) {
          const warning = element("p", "Atualização há pelo menos 24 horas. Pode haver movimentos mais recentes no banco.");
          warning.className = "passport-warning";
          section.append(warning);
        }
        if (!source.accounts.length) {
          emptySources++;
          section.append(element("p", "Nenhuma conta ou cartão informado nesta leitura. Confira no Passport quais produtos estão vinculados a esta instituição."));
        }
        if (source.accounts.some(a => !a || typeof a.key !== "string" || !/^account_[a-f0-9]{32}$/.test(a.key) ||
            typeof a.card !== "boolean" || !Number.isSafeInteger(a.pending) || a.pending < 0)) throw new Error();
        const labels = accountLabels(source.accounts);
        if (!labels) {
          section.append(element("p", "Não foi possível distinguir as contas. Confira os dados no banco."));
          fragment.append(section);
          continue;
        }
        if (labels.some(label => label.includes("ref."))) {
          section.append(element("small", "A referência da Clara distingue contas da mesma conexão. Pode mudar após reconectar."));
        }
        source.accounts.forEach((account, index) => {
          const box = element("div");
          box.className = "passport-account";
          box.append(element("h4", labels[index]));
          const options = reviewOptions(account, source);
          if (account.pending) box.append(element("p", account.pending === 1 ? "1 pendente fora do lote" : account.pending + " pendentes fora do lote"));
          if (!options) {
            box.append(element("p", Array.isArray(account.movements) && !account.movements.length ?
              "Nenhum movimento confirmado neste período." : "Lote inconsistente. Confira o extrato no banco."));
            section.append(box);
            return;
          }
          reviewable = true;
          const {all, remaining, imported, uncertain} = options;
          box.append(element("p", all.length === 1 ? "1 movimento confirmado" : all.length + " movimentos confirmados"));
          if (imported) box.append(element("p", imported === 1 ? "1 já constava no diário" : imported + " já constavam no diário"));
          if (uncertain) {
            const note = element("p", uncertain === 1 ? "1 sem correspondência segura. Confira no diário." :
              uncertain + " sem correspondência segura. Confira no diário.");
            note.className = "passport-warning";
            box.append(note);
          }
          const openReview = async (button, rows) => {
            const stamp = visibilityVersion, previous = ofxVersion();
            const canOpen = () => current() && previous === ofxVersion() && Date.now() < deadline &&
              button.isConnected && !masked && (!mobile || (!document.hidden && stamp === visibilityVersion));
            if (!canOpen()) return;
            try { await loadReview(); }
            catch (error) { if (current()) say("Não foi possível abrir a revisão."); return; }
            if (!canOpen()) return;
            const replacing = hasReview(), edits = reviewEdits;
            if (replacing && !root.confirm("Descartar a revisão atual para abrir esta conta?")) return;
            if (!canOpen() || (mobile && !(await update(true)))) return;
            if (!canOpen() || replacing !== hasReview()) return;
            if (edits !== reviewEdits) {
              say("As escolhas mudaram. Confira a revisão antes de trocar de conta.");
              return;
            }
            clearOfx();
            const version = ofxVersion();
            reviewVersion = version;
            const fresh = () => current() && version === ofxVersion() && Date.now() < deadline &&
              !masked && (!mobile || !document.hidden);
            render(rows, account.card, fresh, byId("ofx-message"), byId("ofx-prepare"),
              [institution, labels[index], dates.period].join(" · "), mobile ? () => update(true) : undefined,
              mobile ? syncPrepare : undefined);
            byId("ofx-message").textContent += " Comparação feita na consulta. Confira na prévia antes de importar.";
            byId("ofx-kind-0")?.focus({preventScroll:true});
            byId("ofx-actions").scrollIntoView({block: "start"});
          };
          function choice(title, rows, secondary = false) {
            const button = element("button", title);
            button.type = "button";
            button.className = secondary ? "text-button passport-all" : "text-button";
            button.setAttribute("aria-label", title + " de " + labels[index] + " em " + institution);
            button.onclick = () => openReview(button, rows);
            box.append(button);
          }
          const canFilter = imported > 0 && remaining.length > 0;
          if (canFilter) {
            choice(remaining.length === 1 ? "Revisar 1 restante" : "Revisar " + remaining.length + " restantes", remaining);
          }
          choice(imported ? "Revisar todos" : "Revisar movimentos", all, canFilter);
          section.append(box);
        });
        fragment.append(section);
      }
      results.replaceChildren(fragment);
      return {unavailable, emptySources, reviewable};
    }
    async function update(checkOnly) {
      if (running || stopped || document.hidden) return;
      const current = context();
      if (!current()) { reset(); return; }
      if (deadline && Date.now() >= deadline) return expire();
      clearTimeout(timer);
      const stamp = visibilityVersion;
      let focusRetry = false;
      let verified = false;
      if (!checkOnly) lastAttempt = Date.now();
      running = checkOnly ? "status" : "read";
      if (mobile) {
        statusConfirmed = false;
        say("Verificando conexão…");
      }
      const notice = mobileReview() ? byId("ofx-message") : null;
      const previousNotice = notice?.textContent;
      if (notice) {
        syncPrepare();
        notice.textContent = checkOnly ? "Aguarde a verificação do acesso." : "Aguarde a leitura para preparar o lote.";
      }
      status.disabled = read.disabled = true; revoke.disabled = false;
      paintAgenda();
      try {
        const response = await fetchLedger("/api/passport/status", {cache:"no-store"});
        if (!current()) return;
        if (response.status === 401) { reset(); unauthorized?.(); return; }
        if (response.status === 404 || response.status === 403) { reset(); started = stopped = true; return; }
        if (!response.ok) throw new Error();
        const state = await response.json();
        if (!current()) return;
        if (!state.active || !validTime(state.expiresAt) || Date.parse(state.expiresAt) <= Date.now()) {
          if (deadline) expire(); else { reset(); started = stopped = true; }
          return;
        }
        const selected = selection(state.sources);
        if (!selected || (authorizedBanks !== null && authorizedBanks !== selected)) return suspendSelection();
        authorizedBanks = selected;
        if (deadline && (mobile !== (state.mobile === true) ||
            (mobile && Date.parse(state.expiresAt) !== deadline))) return expire();
        mobile = state.mobile === true;
        initialRetry = false;
        statusConfirmed = verified = true;
        panel.hidden = false; arm(state.expiresAt);
        cover(document.hidden || stamp !== visibilityVersion);
        paintAgenda();
        if (checkOnly || document.hidden || masked) {
          if (!checkOnly || next === null) defer(0);
          if (!masked) say(readSummary || "Conexão local ativa até " + new Date(deadline).toLocaleTimeString("pt-BR") + ".");
          return !document.hidden && !masked;
        }
        defer(interval);
        say("Consultando fontes autorizadas…");
        const responseRead = await send("/api/passport/read", "POST");
        if (!current()) return;
        if (responseRead.status === 401) { reset(); unauthorized?.(); return; }
        if (responseRead.status === 410) { expire(); return; }
        if (responseRead.status === 409) {
          clearResults();
          if (busyRetry) defer(interval);
          else defer(minute, "busy");
          busyRetry = !busyRetry;
          say(busyRetry ? "Consulta ocupada. Aguarde um minuto antes de tentar novamente." :
            "Consulta ainda ocupada. A repetição de um minuto já foi usada.");
          return;
        }
        busyRetry = false;
        if (!responseRead.ok) throw new Error();
        const data = await responseRead.json();
        if (!current()) return;
        if (!Array.isArray(data?.sources) || data.sources.length !== state.sources.length ||
            selection(data.sources.map(source => source?.bank)) !== authorizedBanks) return suspendSelection();
        if (validTime(data.expiresAt) && Date.parse(data.expiresAt) < deadline) arm(data.expiresAt);
        if (Date.now() >= deadline) { expire(); return; }
        const {unavailable, emptySources, reviewable} = paint(data, current);
        lastCheck = data.checkedAt;
        defer(interval);
        const notices = [];
        if (unavailable) notices.push(unavailable === data.sources.length
          ? "Nenhuma instituição disponível. Confira as orientações abaixo."
          : "Leitura parcial. Confira as orientações das instituições indisponíveis.");
        if (emptySources) notices.push(emptySources === data.sources.length
          ? "Nenhuma conta ou cartão informado nesta leitura. Confira os produtos no Passport."
          : "Há instituição disponível sem conta ou cartão informado. Confira os produtos no Passport.");
        if (reviewable) notices.push("Confira cada conta ou cartão antes de preparar o lote.");
        const summary = notices.join(" ") || "Confira os detalhes das contas e cartões abaixo.";
        readSummary = "Consulta da Clara em " + new Date(data.checkedAt).toLocaleString("pt-BR") + ". " + summary;
        if (!masked) say(readSummary);
      } catch (error) {
        if (current()) {
          if (!verified) statusConfirmed = false;
          if (mobile) {
            cover(true);
            say("Não foi possível confirmar o acesso. Use Verificar conexão para retomar a revisão.");
            focusRetry = reviewVersion !== null && reviewVersion === ofxVersion();
          } else {
            clearResults(); say("Não foi possível consultar a conexão. Tente novamente.");
          }
          if (!deadline) {
            if (initialRetry) next = null;
            else defer(minute, "unavailable");
            initialRetry = true;
          } else if (!checkOnly) { defer(interval, "unavailable"); busyRetry = false; }
        }
      } finally {
        if (current()) {
          running = false; status.disabled = read.disabled = revoke.disabled = false;
          if (notice && mobileReview()) {
            notice.textContent = previousNotice;
            syncPrepare();
          }
          const resume = resumeQueued && !document.hidden && masked;
          resumeQueued = false;
          if (resume) update(true);
          else {
            if (focusRetry && !document.hidden) status.focus();
            schedule();
          }
        }
      }
    }
    function suspend() {
      generation++; stopped = true; clearTimers(); running = false;
      authorizedBanks = null;
      lastAttempt = lastCheck = next = nextKind = null;
      paintAgenda();
      clearResults();
      if (reviewVersion !== null && reviewVersion === ofxVersion()) clearOfx();
      reviewVersion = null;
      status.disabled = read.disabled = true;
    }
    function suspendSelection() {
      suspend();
      panel.hidden = false;
      revoke.disabled = false;
      say("Não foi possível confirmar as instituições selecionadas. Encerre a conexão local e confira a seleção no computador.");
    }
    async function stop() {
      if (!sessionMatches?.()) { reset(); return; }
      if (!root.confirm("Encerrar a conexão local e limpar a leitura?")) return;
      suspend();
      say("Encerrando conexão local…");
      const current = context();
      if (!current()) return;
      running = true; revoke.disabled = true;
      try {
        const response = await send("/api/passport/revoke", "POST");
        if (!current()) return;
        if (response.status === 401) { reset(); unauthorized?.(); return; }
        if (response.status === 204 || response.status === 410) {
          try { channel?.postMessage("revoked"); } catch (error) { /* Other tabs check the server independently. */ }
          expire(); return;
        }
      } catch (error) { /* The server may still have an active grant. Only retry the stop. */ }
      finally {
        if (current()) {
          say("Leituras suspensas nesta aba. Encerramento sem confirmação. Tente encerrar novamente ou feche o iniciador no computador.");
          running = false; revoke.disabled = false;
          if (deadline) arm(new Date(deadline).toISOString());
        }
      }
    }
    // The shared list can also hold a local OFX or spreadsheet review.
    byId("ofx-rows").addEventListener("change", () => { reviewEdits++; });
    status.addEventListener("click", () => update(true));
    read.addEventListener("click", () => update(false));
    revoke.addEventListener("click", stop);
    document.addEventListener("visibilitychange", () => {
      clearTimeout(timer);
      if (sessionMatches && !sessionMatches()) { reset(); return; }
      if (document.hidden) {
        visibilityVersion++;
        cover(true);
        paintAgenda();
        return;
      }
      if (started && !stopped) {
        if (deadline && Date.now() >= deadline) expire();
        else if (running) {
          resumeQueued = masked;
          paintAgenda();
        } else if (masked) update(true);
        else if (next === null) return;
        else if (Date.now() >= next) update(false);
        else schedule();
      }
    });
    function start() {
      const {owner, session, authenticated} = identity();
      if (sessionMatches && !sessionMatches()) reset();
      if (stopped || !owner || !authenticated) return;
      if (started) {
        if (next === null && initialRetry) {
          defer(0); update(false);
        }
        return;
      }
      sessionMatches = () => {
        const now = identity();
        return now.authenticated && now.owner === owner && now.session === session;
      };
      if (typeof root.BroadcastChannel === "function") {
        try {
          const connection = new root.BroadcastChannel("clara-passport-invalidation");
          channel = connection;
          connection.onmessage = event => {
            const now = identity();
            if (event.data === "revoked" && connection === channel && now.authenticated &&
                now.owner === owner && now.session === session) expire(!panel.hidden);
          };
        } catch (error) { /* Other tabs check the server independently. */ }
      }
      started = true; defer(0); update(false);
    }
    return {start, reset};
  }
  const api = {create, validMovement, reviewRows, sourceDates, accountLabels, reviewOptions, guidance};
  root.ClaraPassportUI = api;
  if (typeof module === "object" && module.exports) module.exports = api;
})(globalThis);
