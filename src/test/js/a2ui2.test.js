'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
    allowedActions,
    buildActions,
    dispatchAction,
    applyFilter,
    serializeDashboard
} = require('../../main/resources/static/js/a2ui2.js');

test('builds semantic actions for chart cards', () => {
    const actions = buildActions({ type: 'chart', title: 'Books', labels: ['Fiction'], values: [240] });
    const types = actions.map((a) => a.type);
    assert.deepEqual(types, ['chart.filter', 'chart.drilldown', 'chart.export', 'card.save']);
    assert.equal(actions[0].toolName, 'seek_sql_query');
    assert.deepEqual(actions[1].arguments, { label: 'Fiction', value: 240 });
});

test('builds semantic actions for table cards', () => {
    const actions = buildActions({ type: 'table', columns: ['title', 'year'], rows: [] });
    assert.deepEqual(actions.map((a) => a.type), ['table.sort', 'table.filter', 'table.export', 'card.save']);
    assert.deepEqual(actions[0].arguments.columns, ['title', 'year']);
});

test('filters client-side data without mutating the original card', () => {
    const ui = { type: 'chart', labels: ['Fiction', 'Non Fiction'], values: [240, 310] };
    const filtered = applyFilter(ui, 'fiction');
    assert.deepEqual(filtered.labels, ['Fiction', 'Non Fiction']);
    assert.deepEqual(applyFilter(ui, 'non').labels, ['Non Fiction']);
    assert.equal(ui.labels.length, 2);
});

test('allowed actions are scoped to the card type', () => {
    assert.ok(!allowedActions('chart').includes('table.sort'));
    assert.ok(allowedActions('chart').includes('chart.drilldown'));
    assert.ok(allowedActions('table').includes('card.save'));
});

test('serializes a reusable dashboard spec', () => {
    const spec = JSON.parse(serializeDashboard({ type: 'chart', title: 'Sales' }, 'My board'));
    assert.equal(spec.version, 2);
    assert.equal(spec.title, 'My board');
    assert.equal(spec.card.type, 'chart');
});

test('every supported card offers the dashboard action exactly once', () => {
    for (const type of ['chart', 'table', 'hybrid']) {
        const actions = buildActions({ type, title: 'Sales' });
        assert.deepEqual(actions.map((action) => action.type), allowedActions(type));
        const saves = actions.filter((action) => action.type === 'card.save');
        assert.equal(saves.length, 1);
        assert.deepEqual(saves[0].arguments, { title: 'Sales' });
    }
});

function response(data) {
    return { ok: true, json: async () => data };
}

test('approved exports download the full card without sending its rows for validation', async () => {
    const cards = [
        { type: 'chart', labels: ['A', 'B'], values: [0, 3.25] },
        { type: 'table', columns: ['Name', 'Value'], rows: [['café, "x"', null], ['Line\nbreak', false]] }
    ];
    for (const card of cards) {
        const action = buildActions(card).find((item) => item.type === card.type + '.export');
        const events = [];
        const result = await dispatchAction(action, card, {
            conversationId: 'thread',
            authFetch: async (url, options) => {
                events.push(url);
                assert.equal(options.method, 'POST');
                const request = JSON.parse(options.body);
                assert.equal(request.conversationId, 'thread');
                assert.equal(request.type, action.type);
                assert.equal(request.uiType, card.type);
                assert.equal(request.arguments.rows, undefined);
                assert.equal(request.arguments.values, undefined);
                return response({ accepted: true, toolName: null });
            },
            downloadFile: (name, text, mime) => {
                events.push(name);
                assert.match(mime, /^application\/json/);
                assert.deepEqual(JSON.parse(text), card);
            }
        });
        assert.deepEqual(events, ['/api/agent/ui-actions', 'agent-hub-' + card.type + '.json']);
        assert.equal(result.accepted, true);
    }
});

test('rejected actions cannot download or save a card', async () => {
    const card = { type: 'chart', labels: ['A'], values: [4] };
    for (const action of buildActions(card).filter((item) => !item.toolName)) {
        const result = await dispatchAction(action, card, {
            authFetch: async (url) => {
                assert.equal(url, '/api/agent/ui-actions');
                return response({ accepted: false, message: 'denied' });
            },
            downloadFile: () => assert.fail('unexpected download')
        });
        assert.equal(result.accepted, false);
    }
});

test('save posts a reusable spec and propagates dashboard write failures', async () => {
    const card = { type: 'table', title: 'Books', columns: ['Title'], rows: [['Example']] };
    const action = buildActions(card).find((item) => item.type === 'card.save');
    let failWrite = false;
    const authFetch = async (url, options) => {
        if (url === '/api/agent/ui-actions') return response({ accepted: true });
        assert.equal(url, '/api/agent/dashboards');
        const data = JSON.parse(options.body);
        assert.equal(data.title, card.title);
        assert.deepEqual(JSON.parse(data.spec), { version: 2, title: card.title, card });
        return failWrite ? { ok: false, status: 503 } : response({ id: 'saved', title: card.title });
    };
    const result = await dispatchAction(action, card, { authFetch });
    assert.equal(result.dashboard.id, 'saved');
    failWrite = true;
    await assert.rejects(dispatchAction(action, card, { authFetch }), /503/);
});

test('tool actions return the server decision without saving or downloading', async () => {
    const card = { type: 'chart', labels: ['A'], values: [9] };
    const decision = { accepted: true, toolName: 'seek_sql_query' };
    const result = await dispatchAction(buildActions(card)[0], card, {
        authFetch: async (url) => {
            assert.equal(url, '/api/agent/ui-actions');
            return response(decision);
        }
    });
    assert.deepEqual(result, decision);
});
