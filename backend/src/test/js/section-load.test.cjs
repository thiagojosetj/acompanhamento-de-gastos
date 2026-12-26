const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const {readFileSync} = require("node:fs");
const source = readFileSync(require.resolve("../../main/resources/static/app.js"), "utf8");

function setup(failure) {
  const section = new EventTarget();
  section.contains = element => element === section;
  const status = {};
  const state = {calls: 0, disconnected: 0};
  const context = {
    document: {}, ledgerHasPendingOperation: () => state.pending,
    byId: id => id.endsWith("-status") ? status : {closest: () => section},
    IntersectionObserver: class {
      constructor(callback, options) {
        if (failure === "constructor") throw Error();
        state.margin = options.rootMargin;
        state.intersect = isIntersecting => callback([{isIntersecting}]);
      }
      observe(target) {
        assert.equal(target, section);
        if (failure === "observe") throw Error();
      }
      disconnect() { state.disconnected++; }
    }
  };
  if (failure === "absent") delete context.IntersectionObserver;
  if (failure === "focused") context.document.activeElement = section;
  const start = vm.runInNewContext(source.slice(source.indexOf("function deferSectionLoad("),
    source.indexOf("function clearRefundCandidates(")) + "\ndeferSectionLoad", context);
  state.schedule = () => start("refund", () => state.calls++, () => !state.stale);
  state.focus = () => section.dispatchEvent(new Event("focusin"));
  state.status = status;
  return state;
}

test("aguarda proximidade e dispara uma vez mesmo com eventos enfileirados", () => {
  const state = setup();
  state.schedule();
  assert.match(state.status.textContent, /aproximar/);
  state.intersect(false);
  assert.equal(state.calls, 0);
  state.intersect(true);
  state.focus();
  state.intersect(true);
  assert.equal(state.calls, 1);
  assert.equal(state.disconnected, 1);
});

test("atalho de teclado antecipa a consulta e remove o observador", () => {
  const state = setup();
  state.schedule();
  state.focus();
  assert.equal(state.calls, 1);
  assert.equal(state.disconnected, 1);
  state.intersect(true);
  assert.equal(state.calls, 1);
});

for (const failure of ["absent", "constructor", "observe", "focused"]) {
  test("consulta imediata: " + failure, () => {
    const state = setup(failure);
    state.schedule();
    state.focus();
    assert.equal(state.calls, 1);
    if (failure === "observe") assert.equal(state.disconnected, 1);
  });
}

for (const reason of ["stale", "pending", "cancel"]) {
  test("descarta sinais após " + reason, () => {
    const state = setup();
    const cancel = state.schedule();
    if (reason === "cancel") cancel();
    else state[reason] = true;
    state.intersect(true);
    state.focus();
    assert.equal(state.calls, 0);
    assert.equal(state.disconnected, 1);
  });
}
