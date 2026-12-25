(function (root) {
    'use strict';

    const ALL = [
        { type: 'chart.filter', uiType: 'chart', label: '筛选', toolName: 'seek_sql_query' },
        { type: 'chart.drilldown', uiType: 'chart', label: '下钻', toolName: 'seek_sql_query' },
        { type: 'chart.export', uiType: 'chart', label: 'Export JSON', toolName: null },
        { type: 'table.sort', uiType: 'table', label: '排序', toolName: 'seek_sql_query' },
        { type: 'table.filter', uiType: 'table', label: '筛选', toolName: 'seek_sql_query' },
        { type: 'table.export', uiType: 'table', label: 'Export JSON', toolName: null },
        { type: 'card.save', uiType: '', label: 'Save to dashboard', toolName: null }
    ];

    function actionsFor(uiType) {
        return ALL.filter((a) => a.uiType === uiType || a.uiType === '');
    }

    function allowedActions(uiType) {
        return (uiType ? actionsFor(uiType) : ALL).map((a) => a.type);
    }

    function actionArguments(ui, type) {
        const title = ui.title || '';
        if (type === 'card.save') return { title };
        if (ui.type === 'chart') {
            const labels = Array.isArray(ui.labels) ? ui.labels : [];
            if (type === 'chart.drilldown') {
                return { label: labels[0] ?? '', value: ui.values?.[0] ?? 0 };
            }
            return { labels: labels.slice(0, 20), title };
        }
        const columns = Array.isArray(ui.columns) ? ui.columns : [];
        return { columns: columns.slice(0, 20), column: columns[0] || '', title };
    }

    function buildActions(ui) {
        if (!ui || typeof ui !== 'object') return [];
        return actionsFor(ui.type)
            .map(({ type, label, toolName }) => ({
                type, label, toolName, arguments: actionArguments(ui, type)
            }));
    }

    async function dispatchAction(action, ui, { authFetch, conversationId, downloadFile }) {
        async function post(url, payload) {
            const response = await authFetch(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(payload)
            });
            if (!response.ok) throw new Error('HTTP ' + response.status);
            return response.json();
        }

        const result = await post('/api/agent/ui-actions', {
            type: action.type, uiType: ui.type, toolName: action.toolName,
            arguments: action.arguments, conversationId
        });
        if (!result.accepted) return result;

        if (action.type === 'chart.export' || action.type === 'table.export') {
            downloadFile('agent-hub-' + ui.type + '.json',
                JSON.stringify(ui, null, 2), 'application/json;charset=utf-8');
        } else if (action.type === 'card.save') {
            const dashboard = await post('/api/agent/dashboards', {
                title: ui.title || 'Dashboard',
                spec: serializeDashboard(ui, ui.title)
            });
            return { ...result, dashboard };
        }
        return result;
    }

    function applyFilter(ui, filter) {
        if (!ui || typeof ui !== 'object') return ui;
        const needle = String(filter == null ? '' : filter).toLowerCase();
        if (!needle) return Object.assign({}, ui);
        if (ui.type === 'chart') {
            const labels = Array.isArray(ui.labels) ? ui.labels : [];
            const values = Array.isArray(ui.values) ? ui.values : [];
            const keep = labels
                .map((label, i) => ({ label, value: values[i], i }))
                .filter((entry) => String(entry.label).toLowerCase().includes(needle));
            return Object.assign({}, ui, {
                labels: keep.map((entry) => entry.label),
                values: keep.map((entry) => entry.value)
            });
        }
        if (ui.type === 'table') {
            const rows = Array.isArray(ui.rows) ? ui.rows : [];
            return Object.assign({}, ui, {
                rows: rows.filter((row) =>
                    (row || []).some((cell) => String(cell == null ? '' : cell).toLowerCase().includes(needle)))
            });
        }
        return Object.assign({}, ui);
    }

    function serializeDashboard(ui, title) {
        return JSON.stringify({
            version: 2,
            title: title || (ui && ui.title) || 'Dashboard',
            card: ui || null
        });
    }

    function enhance(wrap, ui, dispatch) {
        if (!wrap || !wrap.appendChild || wrap.dataset.a2ui2 === '1') return wrap;
        wrap.dataset.a2ui2 = '1';
        const bar = document.createElement('div');
        bar.className = 'a2ui2-bar';
        buildActions(ui).forEach((action) => {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'a2ui2-action';
            button.textContent = action.label;
            button.dataset.action = action.type;
            button.onclick = () => {
                if (typeof dispatch === 'function') dispatch(action, ui);
            };
            bar.appendChild(button);
        });
        if (bar.childNodes.length) wrap.appendChild(bar);
        return wrap;
    }

    const api = {
        ALL,
        allowedActions,
        buildActions,
        dispatchAction,
        applyFilter,
        serializeDashboard,
        enhance
    };
    if (typeof module !== 'undefined' && module.exports) module.exports = api;
    if (root) root.A2UI2 = api;
})(typeof window !== 'undefined' ? window : null);
