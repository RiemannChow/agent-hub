const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const page = fs.readFileSync(path.join(__dirname, '../../main/resources/static/chat.html'), 'utf8');
function section(start, end) {
    const a = page.indexOf(start);
    const b = page.indexOf(end, a);
    assert.ok(a >= 0 && b > a, 'Missing chat section ' + start);
    return page.slice(a, b);
}
const logic = [
    section('const USER_ID =', '// ===== 登录态守卫'),
    section('function addUserMessage(', 'function addThinking('),
    section('function stripMarkdownTable(', 'function escapeHtml('),
    section('async function openConversation(', '// ===== 侧边栏'),
].join('\n');

function chat(authFetch) {
    const noop = () => {};
    const element = () => ({appendChild: noop, remove: noop, style: {}, classList: {add: noop, remove: noop}});
    const context = {
        crypto: require('node:crypto').webcrypto, authFetch, AbortController, AbortSignal, TextDecoder, document: {createElement: element},
        $: element, inputEl: {...element(), value: 'draft'}, sendBtn: element(), stopBtn: element(),
        messagesEl: element(), shareBtn: element(), pendingAttachments: [],
        scrollToBottom: noop, renderAttachments: noop, setConvTitle: noop, enableShare: noop,
        loadHistory: noop, addToolCard: noop, setStatus: noop, renderMarkdown: s => s,
    };
    vm.runInNewContext(logic + '\nthis.state = () => ({ conversationId, currentMessages, activeTurn });', context);
    return context;
}
function deferred() {
    let resolve;
    const promise = new Promise(r => { resolve = r; });
    return { promise, resolve };
}
function staleEvents() {
    return {done: false, value: new TextEncoder().encode(
        'event:token\ndata:{"delta":"old answer"}\n\nevent:completed\ndata:{"conversationId":"old"}\n\n')};
}

test('stop aborts the first POST before headers and ignores a late response', async () => {
    const headers = deferred();
    let signal, read = false;
    const c = chat((_, options) => { signal = options.signal; return headers.promise; });
    const pending = c.send();
    c.stopGeneration();
    assert.ok(signal.aborted);
    assert.equal(c.sendBtn.disabled, false);
    headers.resolve({ok: true, body: {getReader() { read = true; }}});
    await pending;
    assert.equal(read, false);
    assert.equal(c.state().conversationId, '');
    assert.equal(c.state().currentMessages.length, 1);
});

test('switching during a pending read cancels the reader and protects the new turn', async () => {
    const first = deferred(), started = deferred(), next = deferred();
    let cancelled = false, calls = 0;
    const c = chat(async () => ++calls === 1 ? {ok: true, body: {getReader: () => ({
        read() { started.resolve(); return first.promise; },
        async cancel() { cancelled = true; },
    })}} : next.promise);
    const old = c.send();
    await started.promise;
    c.newConversation();
    c.inputEl.value = 'second';
    const fresh = c.send();
    first.resolve(staleEvents());
    await old;
    assert.ok(cancelled);
    assert.equal(c.state().conversationId, '');
    assert.equal(c.state().currentMessages.length, 1);
    assert.equal(c.state().currentMessages[0].content, 'second');
    assert.equal(c.sendBtn.disabled, true);
    c.stopGeneration();
    next.resolve({ok: false});
    await fresh;
});

test('late history cannot replace the selected conversation or duplicate its prompt', async () => {
    const old = deferred();
    const c = chat(async url => ({ok: true, json: () => url.endsWith('/first') ?
        old.promise : {messages: [{type: 'user', content: 'selected'}]}}));
    const pending = c.openConversation('first');
    await c.openConversation('second');
    old.resolve({messages: [{type: 'user', content: 'stale'}]});
    await pending;
    assert.equal(c.state().conversationId, 'second');
    assert.equal(c.state().currentMessages.length, 1);
    assert.equal(c.state().currentMessages[0].content, 'selected');
});

test('HTTP 413 preserves the draft and attachment for a retry', async () => {
    const c = chat(async () => ({ok: false, status: 413}));
    c.pendingAttachments.push({data: 'YQ=='});
    await c.send();
    assert.equal(c.inputEl.value, 'draft');
    assert.equal(c.pendingAttachments.length, 1);
    assert.equal(c.state().currentMessages.length, 0);
    assert.equal(c.sendBtn.disabled, false);
});

test('retries of the restored draft preserve the logical turn ID', async () => {
    const ids = [];
    const c = chat(async (_, init) => {
        ids.push(JSON.parse(init.body).clientMessageId);
        throw new Error('disconnected');
    });
    await c.send();
    await c.send();
    c.inputEl.value = 'changed';
    await c.send();
    assert.ok(ids[0]);
    assert.equal(ids[0], ids[1]);
    assert.notEqual(ids[1], ids[2]);
});
