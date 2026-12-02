'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
    allowedActions,
    buildActions,
    applyFilter,
    serializeDashboard
} = require('../../main/resources/static/js/a2ui2.js');

test('builds semantic actions for chart cards', () => {
    const actions = buildActions({ type: 'chart', title: 'Books', labels: ['Fiction'], values: [240] });
    const types = actions.map((a) => a.type);
    assert.deepEqual(types, ['chart.filter', 'chart.drilldown', 'chart.export']);
    assert.equal(actions[0].toolName, 'seek_sql_query');
    assert.deepEqual(actions[1].arguments, { label: 'Fiction', value: 240 });
});

test('builds semantic actions for table cards', () => {
    const actions = buildActions({ type: 'table', columns: ['title', 'year'], rows: [] });
    assert.deepEqual(actions.map((a) => a.type), ['table.sort', 'table.filter', 'table.export']);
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
