/* Аналитика только по уже загруженным обращениям текущего клиента. */
(function () {
  'use strict';
  const root = document.querySelector('[data-client-analytics]');
  if (!root) return;
  const form = root.querySelector('form'), search = document.getElementById('clientAnalyticsSearch');
  const metrics = root.querySelector('[data-client-analytics-metrics]');
  const summary = root.querySelector('[data-client-analytics-summary]');
  const calendar = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Moscow', year: 'numeric', month: '2-digit', day: '2-digit' });
  const normalize = value => String(value || '').trim().toLocaleLowerCase('ru').replaceAll('ё', 'е');
  function instant(value) {
    let text = String(value || '').trim().replace(' ', 'T');
    if (!text) return NaN;
    text = text.replace(/([+-]\d{2})$/, '$1:00');
    if (!/(Z|[+-]\d{2}:?\d{2})$/i.test(text)) text += text.length === 10 ? 'T00:00:00+03:00' : '+03:00';
    return Date.parse(text);
  }
  const tickets = [], identities = new Set();
  document.querySelectorAll('[data-client-analytics-ticket]').forEach(node => {
    const data = Object.fromEntries(['ticketId', 'channelId', 'business', 'createdAt', 'resolvedAt', 'status', 'category', 'city', 'location']
      .map(key => [key, node.dataset['analytics' + key[0].toUpperCase() + key.slice(1)]]));
    const identity = JSON.stringify([data.ticketId, data.channelId, data.business]);
    if (identities.has(identity)) return;
    identities.add(identity);
    const created = instant(data.createdAt), resolved = instant(data.resolvedAt);
    tickets.push({ category: data.category?.trim() || 'Без темы', location: [data.city, data.location].filter(Boolean).join(' — ') || 'Без локации',
      closed: normalize(data.status) === 'resolved', date: Number.isFinite(created) ? calendar.format(created) : '',
      duration: Number.isFinite(created) && Number.isFinite(resolved) && resolved >= created ? (resolved - created) / 60000 : null });
  });
  function text(tag, value, className) { const node = document.createElement(tag); node.textContent = value; if (className) node.className = className; return node; }
  function metric(label, value) { const card = document.createElement('article'); card.append(text('span', label), text('strong', value)); return card; }
  function breakdown(selector, items, key) {
    const target = root.querySelector(selector), counts = new Map();
    target.replaceChildren();
    for (const ticket of items) counts.set(ticket[key], (counts.get(ticket[key]) || 0) + 1);
    for (const [label, count] of [...counts].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0], 'ru'))) {
      const row = document.createElement('div'); row.className = 'client-analytics-row';
      const name = text('span', label), value = text('strong', `${count} · ${Math.round(count / items.length * 100)}%`);
      const track = document.createElement('div'), bar = document.createElement('i');
      track.className = 'client-analytics-bar'; bar.style.width = `${count / items.length * 100}%`; track.append(bar);
      row.append(name, value, track); target.append(row);
    }
    if (!counts.size) target.append(text('p', 'Нет обращений за выбранный период.', 'text-muted small'));
  }
  function render() {
    const from = form.elements.from.value, to = form.elements.to.value;
    form.elements.to.setCustomValidity(from && to && from > to ? 'Дата окончания должна быть не раньше начала.' : '');
    if (!form.checkValidity()) return;
    const query = normalize(search.value);
    const selected = tickets.filter(item => (!from && !to || item.date) && (!from || item.date >= from) && (!to || item.date <= to)
      && (!query || normalize(item.category + ' ' + item.location).includes(query)));
    const closed = selected.filter(item => item.closed).length;
    const times = selected.filter(item => item.closed && item.duration != null).map(item => item.duration);
    const average = times.length ? `${Math.round(times.reduce((sum, item) => sum + item, 0) / times.length)} мин` : '—';
    metrics.replaceChildren(metric('Обращений', selected.length), metric('Решено', closed), metric('В работе', selected.length - closed),
      metric('Доля решённых', selected.length ? `${Math.round(closed / selected.length * 100)}%` : '—'), metric('Среднее время решения', average));
    summary.textContent = `${from || 'Всё время'}${to ? ' — ' + to : ''} · ${selected.length} из ${tickets.length} обращений`
      + (tickets.some(item => !item.date) ? ` · без даты: ${tickets.filter(item => !item.date).length}` : '')
      + (times.length ? ` · время рассчитано по ${times.length} решённым` : '');
    breakdown('[data-client-analytics-categories]', selected, 'category'); breakdown('[data-client-analytics-locations]', selected, 'location');
  }
  form.addEventListener('submit', event => { event.preventDefault(); render(); form.reportValidity(); });
  form.addEventListener('input', render);
  root.querySelector('[data-client-analytics-reset]').addEventListener('click', () => { form.reset(); render(); });
  render();
})();
