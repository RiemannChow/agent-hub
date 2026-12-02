(function (root) {
    'use strict';

    const ALL = [
        { type: 'chart.filter', uiType: 'chart', label: '筛选', toolName: 'seek_sql_query' },
        { type: 'chart.drilldown', uiType: 'chart', label: '下钻', toolName: 'seek_sql_query' },
        { type: 'chart.export', uiType: 'chart', label: '导出', toolName: null },
        { type: 'table.sort', uiType: 'table', label: '排序', toolName: 'seek_sql_query' },
        { type: 'table.filter', uiType: 'table', label: '筛选', toolName: 'seek_sql_query' },
        { type: 'table.export', uiType: 'table', label: '导出', toolName: null },
        { type: 'card.save', uiType: '', label: '保存为仪表盘', toolName: null }
    ];

    function allowedActions(uiType) {
        if (!uiType) return ALL.map((a) => a.type);
        return ALL.filter((a) => a.uiType === uiType || a.uiType === '').map((a) => a.type);
    }

    function buildActions(ui) {
        if (!ui || typeof ui !== 'object') return [];
        if (ui.type === 'chart') {
            const labels = Array.isArray(ui.labels) ? ui.labels : [];
            return ALL.filter((a) => a.uiType === 'chart').map((a) => ({
                type: a.type,
                label: a.label,
                toolName: a.toolName,
                arguments:
                    a.type === 'chart.drilldown'
                        ? { label: labels[0] || '', value: (ui.values || [])[0] || 0 }
                        : { labels: labels.slice(0, 20), title: ui.title || '' }
            }));
        }
        if (ui.type === 'table') {
            const columns = Array.isArray(ui.columns) ? ui.columns : [];
            return ALL.filter((a) => a.uiType === 'table').map((a) => ({
                type: a.type,
                label: a.label,
                toolName: a.toolName,
                arguments: {
                    columns: columns.slice(0, 20),
                    column: columns[0] || '',
                    title: ui.title || ''
                }
            }));
        }
        return ALL.filter((a) => a.type === 'card.save').map((a) => ({
            type: a.type,
            label: a.label,
            toolName: null,
            arguments: { title: ui.title || '' }
        }));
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
        applyFilter,
        serializeDashboard,
        enhance
    };
    if (typeof module !== 'undefined' && module.exports) module.exports = api;
    if (root) root.A2UI2 = api;
})(typeof window !== 'undefined' ? window : null);
