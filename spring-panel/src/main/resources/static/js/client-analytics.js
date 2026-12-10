/* Independent SQL aggregates; the current history page never defines the analytical population. */
(() => {
  'use strict';
  const root = document.querySelector('[data-client-analytics]'); if (!root) return;
  const form = root.querySelector('form'), search = document.getElementById('clientAnalyticsSearch');
  const metrics = root.querySelector('[data-client-analytics-metrics]'), summary = root.querySelector('[data-client-analytics-summary]');
  let controller, generation = 0, timer;
  function text(tag, value, className) { const node = document.createElement(tag); node.textContent = value; if (className) node.className = className; return node; }
  function metric(label, value) { const card = document.createElement('article'); card.append(text('span', label), text('strong', value)); return card; }
  function breakdown(selector, items, total) {
    const target = root.querySelector(selector); target.replaceChildren();
    for (const item of items || []) {
      const count = Number(item.count) || 0, percent = total ? Math.round(count / total * 100) : 0;
      const row = text('div', '', 'client-analytics-row'), track = text('div', '', 'client-analytics-bar'), bar = document.createElement('i');
      bar.style.width = `${percent}%`; track.append(bar); row.append(text('span', item.label), text('strong', `${count} · ${percent}%`), track); target.append(row);
    }
    if (!items?.length) target.append(text('p', 'Нет обращений за выбранный период.', 'text-muted small'));
  }
  async function load() {
    clearTimeout(timer); controller?.abort(); const current = ++generation;
    const from = form.elements.from.value, to = form.elements.to.value;
    form.elements.to.setCustomValidity(from && to && from > to ? 'Дата окончания должна быть не раньше начала.' : '');
    if (!form.checkValidity()) { root.removeAttribute('aria-busy'); summary.textContent = 'Укажите корректный период.'; return; }
    controller = new AbortController(); root.setAttribute('aria-busy', 'true'); summary.textContent = 'Загрузка…';
    const url = new URL(root.dataset.analyticsUrl, location.href);
    for (const [key, value] of [['from', from], ['to', to], ['q', search.value]]) if (value) url.searchParams.set(key, value);
    try {
      const response = await fetch(url, { credentials: 'same-origin', signal: controller.signal, headers: { Accept: 'application/json' } });
      if (response.status === 401) { location.assign('/login?sessionExpired'); return; }
      if (response.status === 403) { location.assign('/error/403'); return; }
      if (!response.ok) throw new Error(`Не удалось загрузить аналитику (${response.status}). Повторите запрос.`);
      const data = await response.json(); if (current !== generation) return;
      const total = Number(data.total) || 0, resolved = Number(data.resolved) || 0;
      metrics.replaceChildren(metric('Обращений', total), metric('Решено', resolved), metric('В работе', Number(data.active) || 0), metric('Закрыто', Number(data.closed) || 0),
        metric('Доля решённых', total ? `${Math.round(resolved / total * 100)}%` : '—'), metric('Среднее время решения', data.averageMinutes == null ? '—' : `${Math.round(data.averageMinutes)} мин`));
      breakdown('[data-client-analytics-categories]', data.categories, total); breakdown('[data-client-analytics-locations]', data.locations, total);
      summary.textContent = `${from || 'Всё время'}${to ? ' — ' + to : ''} · ${total} обращений · МСК`;
    } catch (failure) { if (failure.name !== 'AbortError' && current === generation) summary.textContent = failure.message; }
    finally { if (current === generation) root.removeAttribute('aria-busy'); }
  }
  form.addEventListener('submit', event => { event.preventDefault(); void load(); form.reportValidity(); });
  form.addEventListener('input', () => { controller?.abort(); ++generation; clearTimeout(timer); timer = setTimeout(load, 250); });
  root.querySelector('[data-client-analytics-reset]').addEventListener('click', () => { form.reset(); void load(); });
  document.getElementById('clientAnalyticsCollapse')?.addEventListener('shown.bs.collapse', () => { if (!metrics.childElementCount) void load(); });
})();
