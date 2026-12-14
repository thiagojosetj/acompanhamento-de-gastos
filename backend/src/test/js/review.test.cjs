'use strict';

const {test} = require('node:test');
const assert = require('node:assert/strict');
const {randomUUID} = require('node:crypto');
const {money, dateText, decisionCommand, receiptClient, pagePath, describe, statusOf, capturePage} =
    require('../resources/review-demo/review.js');

const source = randomUUID();
const capture = {id: randomUUID(), origin: {source, currentGeneration: '9007199254740993'},
    decision: {revision: '9007199254740994', actions: ['LINK', 'REJECT']}};
const manual = {id: randomUUID(), revision: '9223372036854775807'};
const operation = randomUUID();
const scope = randomUUID();
const applied = {operation, action: 'LINK', capture: capture.id, outcome: 'APPLIED', revision: '9007199254740995'};
const declined = {operation, action: null, capture: null, outcome: 'DECLINED', revision: null};

function storage() {
    const map = new Map();
    return {map, getItem: key => map.get(key) ?? null, setItem: (key, value) => map.set(key, value),
        removeItem: key => map.delete(key)};
}

function client(store, request, partition = scope) {
    return receiptClient(partition, store, request, () => operation);
}

test('centavos e datas mantêm o valor exato e a distinção entre desconhecido e zero', () => {
    assert.equal(money(null, 'BRL'), 'Valor desconhecido · BRL');
    assert.equal(money(null, null), 'Valor e moeda desconhecidos');
    assert.equal(money('0', 'BRL'), 'R$ 0,00');
    assert.equal(money('-1', 'USD'), 'USD −0,01');
    assert.equal(money('9007199254740993', 'BRL'), 'R$ 90.071.992.547.409,93');
    assert.equal(money('-9223372036854775808', null), '−92.233.720.368.547.758,08 · moeda desconhecida');
    assert.throws(() => money(9007199254740992, 'BRL'));
    assert.equal(dateText(null), 'Data desconhecida');
    assert.equal(dateText('2026-12-01'), '01/12/2026');
});

test('paginação usa o cursor exclusivo na rota local e recusa entradas ambíguas', () => {
    assert.equal(pagePath('capturas', null), 'capturas?size=4');
    assert.equal(pagePath('manuais', source), 'manuais?size=3&after=' + source);
    assert.throws(() => pagePath('capturas', 'outro&size=1'));
    assert.throws(() => pagePath('outra', source));
});

test('o recibo recuperado na recarga retoma a captura certa mesmo em outra página', async () => {
    const [first, after, match, next] = Array.from({length: 4}, randomUUID).sort();
    const calls = [];
    const read = async path => {
        calls.push(path);
        return path.endsWith(after) ? {entries: [{id: match}, {id: next}], next: null}
            : {entries: [{id: first}, {id: after}], next: after};
    };
    const page = await capturePage([null], match, read);
    assert.equal(page.current.id, match);
    assert.deepEqual(page.history, [null, after]);
    assert.deepEqual(calls, [pagePath('capturas', null), pagePath('capturas', after)]);
    assert.equal((await capturePage([null], after, read)).current.id, after);
    assert.equal((await capturePage([null], null, read)).current.id, first);
    assert.equal((await capturePage([null], match, async () => ({entries: [{id: first}], next: null}))).current, undefined);
    await assert.rejects(capturePage([null], next, async () => ({entries: [{id: first}], next: first})));
});

test('um vínculo exige escolha e preserva revisões de 64 bits sem adivinhar campos', () => {
    assert.deepEqual(decisionCommand(capture, 'LINK', manual), {action: 'LINK', source, generation: '9007199254740993',
        capture: capture.id, revision: '9007199254740994', manual: manual.id, manualRevision: manual.revision});
    assert.throws(() => decisionCommand(capture, 'LINK'));
    assert.throws(() => decisionCommand(capture, 'UNLINK'));
    assert.throws(() => decisionCommand(capture, 'REJECT', manual));
    assert.throws(() => decisionCommand({...capture, decision: {...capture.decision, revision: null}}, 'REJECT'));
    for (const action of ['UNLINK', 'REJECT', 'REOPEN']) {
        const row = {...capture, decision: {...capture.decision, actions: [action]}};
        assert.deepEqual(decisionCommand(row, action), {action, source, generation: capture.origin.currentGeneration,
            capture: capture.id, revision: capture.decision.revision});
    }
});

test('os estados não escondem um conflito, uma rejeição ou um vínculo', () => {
    assert.equal(statusOf({openConflict: true}), 'Divergência');
    assert.equal(statusOf({rejected: true, openConflict: true}), 'Rejeitada');
    assert.equal(statusOf({linkedManual: manual.id}), 'Vinculada');
    assert.equal(statusOf({actions: []}), 'Só leitura');
    assert.equal(statusOf(capture.decision), 'Para revisar');
    assert.match(describe(applied), /Vínculo.+revisão 9007199254740995/i);
    assert.match(describe(declined), /recusada/i);
});

test('salva só a chave antes do envio e limpa a pendência apenas com o recibo correto', async () => {
    const store = storage();
    const command = decisionCommand(capture, 'LINK', manual);
    const api = client(store, async (route, body) => {
        assert.equal(route, 'decisoes/' + operation);
        assert.deepEqual([...store.map.values()], [operation]);
        assert.deepEqual(JSON.parse(body), command);
        return applied;
    });
    assert.deepEqual(await api.begin(command), applied);
    assert.equal(api.pending(), null);
    assert.equal(store.map.size, 0);
});

test('perder a resposta e recarregar só permite GET, inclusive depois de trocar de usuário', async () => {
    const store = storage();
    const api = client(store, async () => {throw Error('conexão interrompida');});
    await assert.rejects(api.begin(decisionCommand(capture, 'LINK', manual)));
    assert.equal(api.pending(), operation);
    assert.equal(client(store, assert.fail, randomUUID()).pending(), null);
    const restored = client(store, async (route, body) => {
        assert.equal(route, 'decisoes/' + operation);
        assert.equal(body, undefined);
        return applied;
    });
    assert.equal(restored.canRetry(), false);
    await assert.rejects(restored.retry());
    await assert.rejects(restored.begin(decisionCommand(capture, 'REJECT')));
    assert.deepEqual(await restored.check(), applied);
    assert.equal(api.pending(), null);
});

test('um 404 é inconclusivo e somente uma repetição explícita reusa chave e corpo imutáveis', async () => {
    const store = storage();
    const calls = [];
    const api = client(store, async (path, body) => {
        calls.push([path, body]);
        if (!body) throw Object.assign(Error(), {status: 404});
        if (calls.length === 1) throw Error('resposta perdida');
        return declined;
    });
    const command = decisionCommand(capture, 'REJECT');
    await assert.rejects(api.begin(command));
    command.action = 'REOPEN';
    await assert.rejects(api.check(), {status: 404});
    assert.equal(api.pending(), operation);
    assert.equal(api.canRetry(), true);
    assert.deepEqual(await api.retry(), declined);
    assert.deepEqual(calls[0], calls[2]);
    assert.equal(calls[1][1], undefined);
    assert.equal(api.pending(), null);
});

test('não cria uma segunda intenção enquanto a primeira estiver pendente', async () => {
    let release;
    const store = storage();
    const api = client(store, () => new Promise(resolve => {release = resolve;}));
    const first = api.begin(decisionCommand(capture, 'REJECT'));
    await assert.rejects(api.begin(decisionCommand(capture, 'REJECT')));
    await assert.rejects(api.retry());
    await assert.rejects(api.check());
    release(declined);
    assert.deepEqual(await first, declined);
});

test('resposta inconsistente não dispensa a consulta nem apaga uma chave mais nova', async () => {
    for (const invalid of [null, {...applied, operation: randomUUID()}, {...applied, action: 'REJECT'},
            {...applied, capture: randomUUID()}, {...applied, revision: '1'}, {...declined, revision: '0'}]) {
        const store = storage();
        const api = client(store, async () => invalid);
        await assert.rejects(api.begin(decisionCommand(capture, 'LINK', manual)));
        assert.equal(api.pending(), operation);
    }
    const store = storage();
    const later = randomUUID();
    const api = client(store, async () => {
        store.setItem([...store.map.keys()][0], later);
        return applied;
    });
    await assert.rejects(api.begin(decisionCommand(capture, 'LINK', manual)));
    assert.equal(api.pending(), later);
});

test('sem espaço para a chave, sem envio ou repetição automática', async () => {
    const store = storage();
    store.setItem = () => {throw Error('sem espaço');};
    let attempts = 0;
    const api = client(store, () => attempts++);
    await assert.rejects(api.begin(decisionCommand(capture, 'REJECT')));
    assert.equal(attempts, 0);
    assert.equal(api.pending(), null);
});
