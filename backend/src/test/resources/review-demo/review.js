'use strict';

const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const exact = value => typeof value === 'string' && /^(?:0|[1-9]\d{0,18})$/.test(value);
const labels = {LINK: 'Vínculo registrado', UNLINK: 'Vínculo desfeito', REJECT: 'Rejeição registrada',
    REOPEN: 'Captura reaberta'};

function money(value, currency) {
    if (value == null) return currency ? 'Valor desconhecido · ' + currency : 'Valor e moeda desconhecidos';
    if (typeof value !== 'string' || !/^-?(?:0|[1-9]\d{0,18})$/.test(value)) throw Error('Centavos inválidos');
    const digits = value.replace('-', '').padStart(3, '0');
    const whole = digits.slice(0, -2).replace(/\B(?=(\d{3})+(?!\d))/g, '.');
    const amount = (value.startsWith('-') ? '−' : '') + whole + ',' + digits.slice(-2);
    if (!currency) return amount + ' · moeda desconhecida';
    return (currency === 'BRL' ? 'R$' : currency) + ' ' + amount;
}

function dateText(iso) {
    return iso ? iso.split('-').reverse().join('/') : 'Data desconhecida';
}

function pagePath(collection, after) {
    if (!['capturas', 'manuais'].includes(collection) || (after !== null && !uuid.test(after))) throw Error();
    return collection + '?size=' + (collection === 'capturas' ? 4 : 3) + (after ? '&after=' + after : '');
}

// A reload retains only the operation key. Use the receipt's capture to rebuild pagination.
async function capturePage(stack, preserve, read) {
    const history = [...stack];
    let data = await read(pagePath('capturas', history.at(-1)));
    while (preserve && data.next && data.next < preserve) {
        if (history.at(-1) !== null && data.next <= history.at(-1)) throw Error('Cursor repetido');
        history.push(data.next);
        data = await read(pagePath('capturas', data.next));
    }
    const current = preserve ? data.entries.find(row => row.id === preserve) : data.entries[0];
    return {history, page: data, current};
}

function statusOf(choice) {
    if (choice.rejected) return 'Rejeitada';
    if (choice.linkedManual) return 'Vinculada';
    if (choice.openConflict) return 'Divergência';
    return choice.actions.length ? 'Para revisar' : 'Só leitura';
}

function decisionCommand(row, action, manual) {
    const origin = row.origin;
    const revision = row.decision.revision;
    if (!Object.hasOwn(labels, action) || !row.decision.actions.includes(action)
            || !uuid.test(row.id) || !uuid.test(origin.source) || !exact(revision)
            || !exact(origin.currentGeneration) || (action === 'LINK') !== Boolean(manual)) throw Error();
    const command = {action, source: origin.source, generation: origin.currentGeneration, capture: row.id, revision};
    if (manual) {
        if (!uuid.test(manual.id) || !exact(manual.revision)) throw Error();
        command.manual = manual.id;
        command.manualRevision = manual.revision;
    }
    return command;
}

function describe(receipt) {
    if (receipt.outcome === 'DECLINED') return 'Decisão recusada. Confira os dados atualizados antes de escolher outra ação.';
    return labels[receipt.action] + ' na revisão ' + receipt.revision + ' da captura ' + receipt.capture.slice(0, 8)
        + '. Esse é o recibo da operação. A decisão pode ter mudado depois.';
}

function matches(receipt, id, body) {
    if (!receipt || receipt.operation !== id) return false;
    if (receipt.outcome === 'DECLINED') {
        return receipt.action === null && receipt.revision === null && receipt.capture === null;
    }
    if (receipt.outcome !== 'APPLIED' || !Object.hasOwn(labels, receipt.action) || !uuid.test(receipt.capture)
            || !exact(receipt.revision) || receipt.revision === '0') return false;
    if (!body) return true;
    const command = JSON.parse(body);
    return command.action === receipt.action && command.capture === receipt.capture
        && BigInt(command.revision) + 1n === BigInt(receipt.revision);
}

// Persist only an operation UUID under a per-owner namespace. Neither value authorizes a request.
// A new document can look up a receipt but has no command to replay.
function receiptClient(scope, store, request, newId) {
    if (!uuid.test(scope)) throw Error();
    const slot = 'review.waiting.' + scope;
    let previous = null;
    let busy = false;

    function pending() {
        const id = store.getItem(slot);
        if (id !== null && !uuid.test(id)) throw Error('Referência inválida');
        return id;
    }

    function canRetry() {
        return !busy && previous !== null && previous.id === pending();
    }

    async function send(id, body) {
        if (busy || !id || id !== pending()) throw Error();
        busy = true;
        try {
            const receipt = await request('decisoes/' + id, body);
            const original = previous?.id === id ? previous.body : null;
            if (!matches(receipt, id, original) || pending() !== id) throw Error();
            store.removeItem(slot);
            previous = null;
            return receipt;
        } finally {
            busy = false;
        }
    }

    return {
        pending, canRetry,
        async begin(command) {
            if (busy || pending()) throw Error();
            const id = newId();
            if (!uuid.test(id)) throw Error();
            const body = JSON.stringify(command);
            store.setItem(slot, id);
            previous = {id, body};
            return send(id, body);
        },
        async check() { return send(pending()); },
        async retry() {
            if (!canRetry()) throw Error();
            return send(previous.id, previous.body);
        },
        forget(id) {
            if (busy || !id || pending() !== id) throw Error();
            store.removeItem(slot);
            previous = null;
        }
    };
}

if (typeof document === 'undefined') {
    module.exports = {money, dateText, pagePath, capturePage, statusOf, decisionCommand, describe, receiptClient};
} else {
    startReview();
}

function startReview() {
    const $ = id => document.getElementById(id);
    const apiPath = 'api/revisao/';
    const rows = $('records');
    const detail = $('detail');
    const workspace = $('workspace');
    const narrow = matchMedia('(max-width: 760px)');
    const states = {CONFIRMED: 'Confirmada', PENDING: 'Pendente', UNKNOWN: 'Estado desconhecido'};
    const readers = {PERSONAL: 'Leitor pessoal fictício', SANDBOX: 'Ambiente de testes', UNKNOWN: 'Origem desconhecida'};
    const kinds = {EXPENSE: 'Despesa', INCOME: 'Receita', OWN_TRANSFER: 'Transferência própria',
        CARD_PURCHASE: 'Compra no cartão', INVOICE_PAYMENT: 'Pagamento de fatura',
        INVESTMENT_MOVEMENT: 'Movimentação de investimento'};
    const actions = {LINK: 'Vincular lançamento', UNLINK: 'Desfazer vínculo', REJECT: 'Rejeitar', REOPEN: 'Reabrir'};
    const changes = typeof BroadcastChannel === 'function' ? new BroadcastChannel('review:' + location.pathname) : null;
    let view, csrf, receipts, page, current;
    let history = [null];
    let generation = 0;
    let inFlight = false;
    let nextFocus;

    function element(tag, text, className) {
        const node = document.createElement(tag);
        if (text) node.textContent = text;
        if (className) node.className = className;
        return node;
    }

    function button(text, className, click) {
        const control = element('button', text, className);
        control.type = 'button';
        control.addEventListener('click', click);
        return control;
    }

    function focus(node) {
        if (inFlight) nextFocus = node;
        else if (node) {
            if (node.tagName !== 'BUTTON' && node.tagName !== 'INPUT') node.tabIndex = -1;
            node.focus({preventScroll: true});
            node.scrollIntoView({block: 'nearest'});
        }
    }

    function message(text, warning = false) {
        $('result').hidden = !text;
        $('result').textContent = text;
        $('result').classList.toggle('warn', warning);
    }

    function clearPrivate() {
        generation++;
        view = csrf = receipts = page = current = null;
        history = [null];
        rows.replaceChildren();
        detail.replaceChildren();
        $('pages').replaceChildren();
        $('page-label').textContent = '';
        $('password').value = '';
        $('entry-error').textContent = '';
        $('recovery-note').textContent = '';
        $('recovery').hidden = $('review').hidden = $('logout').hidden = workspace.hidden = true;
        $('failure').hidden = true;
        $('leave').onclick = null;
        message('');
    }

    function loginScreen(note = '', resume = false) {
        clearPrivate();
        $('entry-error').textContent = note;
        $('resume').hidden = !resume;
        $('entry').hidden = false;
        focus(resume ? $('resume') : $('password'));
    }

    function invalidate() {
        loginScreen('A sessão mudou ou terminou. Recarregue para conferir se já existe uma sessão aberta.', true);
    }

    if (changes) changes.onmessage = event => {
        if (event.data === 'logout') loginScreen('Outra aba encerrou a sessão.');
        else invalidate();
    };
    window.addEventListener('pagehide', () => {
        changes?.close();
        clearPrivate();
    });
    window.addEventListener('pageshow', event => { if (event.persisted) location.reload(); });

    function sessionError(error) { return [401, 403, 412].includes(error.status); }

    async function run(label, task) {
        if (inFlight) return;
        inFlight = true;
        nextFocus = null;
        const started = generation;
        $('failure').hidden = true;
        $('progress').textContent = label;
        for (const id of ['entry', 'review', 'logout']) $(id).inert = true;
        try {
            await task();
        } catch (error) {
            if (started !== generation) return;
            if (sessionError(error)) return invalidate();
            workspace.hidden = $('recovery').hidden = true;
            $('failure-note').textContent = 'Não foi possível carregar os dados. Verifique se o ensaio está aberto no terminal.';
            $('failure').hidden = false;
            focus($('reload'));
        } finally {
            $('progress').textContent = '';
            inFlight = false;
            for (const id of ['entry', 'review', 'logout']) $(id).inert = false;
            focus(nextFocus);
        }
    }

    async function request(path, options = {}) {
        const started = generation;
        const response = await fetch(path, {cache: 'no-store', credentials: 'same-origin', redirect: 'error',
            signal: AbortSignal.timeout(20000), ...options});
        if (started !== generation) throw Error();
        if (!response.ok) throw Object.assign(Error('Falha no ensaio'), {status: response.status});
        if (response.status === 204) return null;
        const data = await response.json();
        if (started !== generation) throw Error();
        return data;
    }

    function writeHeaders(token) {
        if (!token || token.headerName !== 'X-CSRF-TOKEN' || !token.token) throw Error();
        return {'X-CSRF-TOKEN': token.token};
    }

    async function query(path, body) {
        const headers = {'X-Review-Context': view};
        if (body !== undefined) Object.assign(headers, writeHeaders(csrf), {'Content-Type': 'application/json'});
        return request(apiPath + path, {headers, method: body === undefined ? 'GET' : 'PUT', body});
    }

    async function open() {
        const identity = await request(apiPath + 'contexto');
        if (!uuid.test(identity.context) || !uuid.test(identity.receiptScope)) throw Error();
        view = identity.context;
        csrf = await request('api/csrf');
        $('entry').hidden = true;
        $('review').hidden = $('logout').hidden = false;
        try {
            receipts = receiptClient(identity.receiptScope, sessionStorage, query, () => crypto.randomUUID());
            if (receipts.pending()) return recover(() => receipts.check());
        } catch {
            receipts = null;
            message('A aba não consegue guardar uma referência de recibo. A revisão fica disponível só para leitura.', true);
        }
        await list([null]);
    }

    $('login').addEventListener('submit', event => {
        event.preventDefault();
        const password = $('password').value;
        $('password').value = $('entry-error').textContent = '';
        run('Entrando no ensaio…', async () => {
            try {
                const token = await request('api/csrf');
                await request('login', {method: 'POST', headers: writeHeaders(token),
                    body: new URLSearchParams({username: 'demo', password})});
            } catch (error) {
                return loginScreen(error.status === 401 ? 'Confira a senha fictícia e tente novamente.'
                    : 'Não foi possível entrar. Confira o ensaio no terminal.');
            }
            changes?.postMessage('login');
            await open();
        });
    });

    $('logout').onclick = () => run('Saindo…', async () => {
        try {
            await request('logout', {method: 'POST', headers: writeHeaders(csrf)});
            changes?.postMessage('logout');
            loginScreen();
        } catch {
            loginScreen('Não foi possível confirmar a saída. Encerre o ensaio no terminal para descartar os dados.');
        }
    });
    $('reload').onclick = () => location.reload();
    $('resume').onclick = () => location.reload();
    $('refresh').onclick = () => run('Atualizando capturas…', () => list([null]));
    $('check').onclick = () => run('Consultando recibo…', () => recover(() => receipts.check()));
    $('retry').onclick = () => run('Conferindo a mesma operação…', () => recover(() => receipts.retry()));

    function waiting(absent) {
        const id = receipts.pending();
        workspace.hidden = $('refresh').hidden = true;
        $('recovery').hidden = false;
        $('retry').hidden = !absent || !receipts.canRetry();
        $('leave').hidden = !absent;
        $('leave').textContent = 'Voltar às capturas';
        $('recovery-note').textContent = absent
            ? 'Ainda não há recibo. A decisão pode estar em andamento. Consulte de novo antes de iniciar outra ação.'
            : 'A resposta não chegou ou não pôde ser confirmada. Consulte o recibo para saber se a decisão foi registrada.';
        $('leave').onclick = () => {
            $('recovery-note').textContent = 'Voltar agora apaga a referência desta aba e não cancela a decisão. Ela ainda pode ser confirmada.';
            $('leave').textContent = 'Esquecer referência e voltar';
            $('leave').onclick = () => run('Atualizando capturas…', async () => {
                receipts.forget(id);
                message('Resultado anterior desconhecido. A lista pode mudar se a operação terminar depois.', true);
                await list([null]);
            });
        };
        focus($('recovery-title'));
    }

    async function recover(attempt) {
        message('');
        let receipt;
        try {
            receipt = await attempt();
        } catch (error) {
            if (sessionError(error) || !receipts) throw error;
            if (receipts.pending()) return waiting(error.status === 404);
            message('A referência não pôde ser salva. Atualize a página antes de decidir.', true);
            return focus($('result'));
        }
        $('recovery').hidden = true;
        message(describe(receipt), receipt.outcome === 'DECLINED');
        await list(history, receipt.capture ?? current?.id);
        focus($('result'));
    }

    function pager(nav, stack, next, load) {
        const prev = button('Anterior', 'page', () => load(stack.slice(0, -1)));
        const more = button('Próxima', 'page', () => load([...stack, next]));
        prev.disabled = stack.length === 1;
        more.disabled = !next;
        nav.replaceChildren(prev, more);
    }

    async function list(stack, preserve) {
        ({history, page, current} = await capturePage(stack, preserve, query));
        $('refresh').hidden = workspace.hidden = false;
        $('recovery').hidden = true;
        $('leave').onclick = null;
        $('page-label').textContent = 'Página ' + history.length;
        workspace.classList.toggle('reading', Boolean(preserve && current));
        pager($('pages'), history, page.next, target => run('Carregando capturas…', async () => {
            message('');
            await list(target);
        }));
        rows.replaceChildren();
        if (!page.entries.length) {
            rows.append(element('li', 'Nenhuma captura nesta página.', 'empty'));
            detail.replaceChildren(element('h2', 'Sem capturas'), element('p', 'Não há decisões para revisar nesta página.'));
            return focus($('captures-title'));
        }
        for (const row of page.entries) {
            const item = element('li');
            const record = button('', 'record', () => {
                current = row;
                message('');
                workspace.classList.add('reading');
                show();
                focus($('detail-title'));
            });
            const badge = statusOf(row.decision);
            if (row.amountMinor?.length > 11) record.classList.add('long-amount');
            record.append(element('span', dateText(row.date), 'record-date'),
                element('span', badge, 'badge' + (row.decision.openConflict ? ' caution' : '')),
                element('strong', money(row.amountMinor, row.currency), 'record-money'),
                element('span', 'Captura ' + row.id.slice(0, 8), 'reference'));
            item.append(record);
            rows.append(item);
        }
        if (current) show();
        else {
            detail.replaceChildren(element('h2', 'Captura indisponível'));
            message($('result').textContent + ' A captura não está nesta página.', true);
        }
        focus($('captures-title'));
    }

    function facts(entries) {
        const dl = element('dl', '', 'facts');
        for (const [name, value] of entries) {
            dl.append(element('dt', name), element('dd', value));
        }
        return dl;
    }

    function chosen() {
        return rows.querySelector('button[aria-pressed="true"]');
    }

    function heading(title) {
        const back = button('‹  Capturas', 'link back', () => {
            workspace.classList.remove('reading');
            show();
            focus(chosen());
        });
        const titleNode = element('h2', title);
        titleNode.id = 'detail-title';
        const line = element('div', '', 'section-heading');
        line.append(element('p', 'Captura ' + current.id.slice(0, 8), 'kicker'), back);
        detail.replaceChildren(line, titleNode);
        return titleNode;
    }

    function warnings(row) {
        const origin = row.origin;
        const choice = row.decision;
        const notes = [];
        if (choice.openConflict) notes.push('Divergência em aberto. O vínculo está bloqueado.');
        if (choice.acknowledgedConflict) notes.push('Há uma divergência já reconhecida.');
        if (!origin.reviewed) notes.push('A geração atual precisa de revisão.');
        if (origin.captureGeneration && origin.captureGeneration !== origin.currentGeneration) {
            notes.push('A captura pertence a uma geração anterior da fonte.');
        }
        if (origin.priorHistoryUnknown) notes.push('Histórico anterior da fonte desconhecido.');
        if (choice.priorHistoryUnknown) notes.push('Histórico de decisões anterior desconhecido.');
        if (origin.reader === 'UNKNOWN') notes.push('A origem desta captura não foi comprovada.');
        if (origin.reader === 'SANDBOX') notes.push('Captura de teste disponível apenas para consulta.');
        if (notes.length) detail.append(element('p', notes.join(' '), 'notice'));
    }

    function show() {
        rows.querySelectorAll('button').forEach((node, index) =>
            node.setAttribute('aria-pressed', String(page.entries[index] === current)));
        const {origin, decision} = current;
        const title = heading(money(current.amountMinor, current.currency));
        if (current.amountMinor?.length > 11) title.classList.add('long-amount');
        detail.append(element('p', dateText(current.date) + ' · ' + states[current.state], 'subtitle'));
        warnings(current);
        const fields = [
            ['Decisão', statusOf(decision)],
            ['Origem', readers[origin.reader]],
            ['Geração da captura', origin.captureGeneration ?? 'Desconhecida'],
            ['Geração atual', origin.currentGeneration + (origin.reviewed ? ' · revisada' : ' · sem revisão')],
            ['Revisão da decisão', decision.revision ?? 'Desconhecida']
        ];
        if (decision.linkedManual) fields.push(['Lançamento vinculado', decision.linkedManual]);
        detail.append(facts(fields));
        const more = element('details');
        more.append(element('summary', 'Referências locais'), facts([['Captura', current.id], ['Fonte', origin.source]]));
        detail.append(more);
        if (!receipts || !decision.actions.length) {
            detail.append(element('p', 'Nenhuma ação disponível para esta captura.', 'empty'));
            return;
        }
        const controls = element('div', '', 'actions');
        for (const action of Object.keys(actions)) {
            if (!decision.actions.includes(action)) continue;
            const control = button(actions[action], action === 'REJECT' ? 'secondary' : 'primary', () => {
                workspace.classList.add('reading');
                message('');
                if (action === 'LINK') loadManuals([null]);
                else confirmChoice(action);
            });
            controls.append(control);
        }
        detail.append(controls);
    }

    function cancel() {
        show();
        focus($('detail-title'));
    }

    function loadManuals(stack) {
        run('Carregando lançamentos…', async () => {
            const data = await query(pagePath('manuais', stack.at(-1)));
            const title = heading('Escolha um lançamento');
            detail.append(element('p', 'Para ' + money(current.amountMinor, current.currency) + ' · ' + dateText(current.date),
                'subtitle'));
            const group = element('fieldset', '', 'manuals');
            group.append(element('legend', 'Lançamentos manuais · Página ' + stack.length));
            const nav = element('nav', '', 'pages');
            nav.setAttribute('aria-label', 'Páginas de lançamentos');
            pager(nav, stack, data.next, loadManuals);
            const controls = element('div', '', 'actions');
            let selected = null;
            const review = button('Revisar vínculo', 'primary', () => confirmChoice('LINK', selected));
            review.disabled = true;
            for (const item of data.entries) {
                const label = element('label', '', 'manual');
                if (item.amountMinor.length > 11) label.classList.add('long-amount');
                const choice = element('input');
                choice.type = 'radio';
                choice.name = 'manual';
                choice.onchange = () => {
                    selected = item;
                    review.disabled = false;
                };
                const text = element('span');
                text.append(element('strong', kinds[item.kind]),
                    element('span', dateText(item.date) + ' · ' + item.id.slice(0, 8), 'reference'));
                label.append(choice, text, element('strong', money(item.amountMinor, item.currency)));
                group.append(label);
            }
            if (!data.entries.length) group.append(element('p', 'Nenhum lançamento nesta página.', 'empty'));
            controls.append(review, button('Cancelar', 'link', cancel));
            detail.append(group, nav, controls);
            focus(title);
        });
    }

    function confirmChoice(action, manual) {
        const command = decisionCommand(current, action, manual);
        const title = heading(actions[action] + '?');
        detail.append(element('p', 'Confira a escolha. Você pode desfazer esta decisão depois.', 'subtitle'));
        const fields = [
            ['Captura', money(current.amountMinor, current.currency) + ' · ' + dateText(current.date)],
            ['Referência', current.id], ['Revisão', command.revision]
        ];
        if (manual) {
            fields.push(['Lançamento', kinds[manual.kind] + ' · ' + dateText(manual.date)],
                ['Valor manual', money(manual.amountMinor, manual.currency)], ['Referência manual', manual.id],
                ['Revisão manual', manual.revision]);
        } else if (current.decision.linkedManual) {
            fields.push(['Lançamento', current.decision.linkedManual]);
        }
        const summary = facts(fields);
        summary.classList.add('confirmation');
        detail.append(summary);
        const controls = element('div', '', 'actions');
        controls.append(button(action === 'LINK' ? 'Confirmar vínculo' : 'Confirmar', 'primary',
            () => run('Registrando decisão…', () => recover(() => receipts.begin(command)))),
            button('Cancelar', 'link', cancel));
        detail.append(controls);
        focus(title);
    }

    run('Abrindo o ensaio…', async () => {
        try {
            await open();
        } catch (error) {
            if (error.status === 401 && !view) return loginScreen();
            throw error;
        }
    });
}
