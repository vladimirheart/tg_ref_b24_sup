/* Server-side directory: filters, sorting and pagination always address the full population. */
(() => {
  'use strict';
  const root = document.getElementById('clientsDirectory');
  if (!root) return;
  const statusPresentation = window.ClientStatusPresentation?.create(window.CLIENT_STATUS_COLORS);
  statusPresentation?.refresh(root);
  const search = document.getElementById('searchClients'), blacklist = document.getElementById('clientBlacklistFilter');
  const error = document.getElementById('clientDirectoryError'), spinner = document.getElementById('clientDirectoryBusy');
  const sorts = ['id', 'username', 'name', 'channel', 'tickets', 'time', 'first', 'last', 'status'];
  let generation = 0, controller, timer;
  function urlFor(page = 1) {
    const url = new URL(location.href);
    for (const [key, value] of [['q', search.value], ['blacklist', blacklist.value], ['page', page]]) {
      if (String(value)) url.searchParams.set(key, value); else url.searchParams.delete(key);
    }
    return url;
  }
  function reflect(url) {
    document.getElementById('clientsSearchToggle').classList.toggle('has-active-filter', !!url.searchParams.get('q'));
    document.getElementById('clientsBlacklistToggle').classList.toggle('has-active-filter', !!url.searchParams.get('blacklist'));
    root.querySelectorAll('th[data-sort-index]').forEach(header => {
      const active = sorts[Number(header.dataset.sortIndex)] === (url.searchParams.get('sort') || 'last');
      const ascending = url.searchParams.get('direction') === 'asc';
      header.classList.toggle('sort-asc', active && ascending); header.classList.toggle('sort-desc', active && !ascending);
      if (active) header.setAttribute('aria-sort', ascending ? 'ascending' : 'descending'); else header.removeAttribute('aria-sort');
    });
  }
  async function navigate(url, historyMode = 'push') {
    clearTimeout(timer); controller?.abort();
    const current = ++generation; controller = new AbortController();
    root.setAttribute('aria-busy', 'true'); spinner.classList.remove('d-none'); error.classList.add('d-none');
    try {
      const response = await fetch(url, { credentials: 'same-origin', signal: controller.signal, headers: { Accept: 'text/html' } });
      if (new URL(response.url).pathname === '/login') { location.assign(response.url); return; }
      if (response.status === 403 || new URL(response.url).pathname === '/error/403') { location.assign('/error/403'); return; }
      if (!response.ok) throw new Error(`Не удалось загрузить клиентов (${response.status}). Повторите запрос.`);
      const doc = new DOMParser().parseFromString(await response.text(), 'text/html');
      const next = doc.getElementById('clientsDirectory');
      if (!next) throw new Error('Сервер вернул неполную страницу клиентов. Повторите запрос.');
      if (current !== generation) return;
      root.replaceChildren(...next.childNodes);
      statusPresentation?.refresh(root);
      for (const id of ['clientsTotalCount', 'clientsBlacklistCount']) document.getElementById(id).textContent = doc.getElementById(id).textContent;
      if (historyMode === 'push') history.pushState(null, '', url.pathname + url.search);
      reflect(url);
    } catch (failure) {
      if (failure.name !== 'AbortError' && current === generation) { error.textContent = failure.message; error.classList.remove('d-none'); }
    } finally {
      if (current === generation) { root.removeAttribute('aria-busy'); spinner.classList.add('d-none'); }
    }
  }
  search.addEventListener('input', () => {
    controller?.abort(); ++generation; clearTimeout(timer);
    timer = setTimeout(() => navigate(urlFor()), 350);
  });
  search.addEventListener('keydown', event => { if (event.key === 'Enter') { event.preventDefault(); void navigate(urlFor()); } });
  blacklist.addEventListener('change', () => navigate(urlFor()));
  root.addEventListener('click', event => {
    const page = event.target.closest('[data-client-page]');
    if (page) { if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return; event.preventDefault(); if (page.getAttribute('aria-disabled') !== 'true') void navigate(new URL(page.href)); return; }
    const header = event.target.closest('th[data-sort-index]');
    if (!header) return;
    const sort = sorts[Number(header.dataset.sortIndex)]; if (!sort) return;
    const url = urlFor(); const previous = new URL(location.href);
    url.searchParams.set('sort', sort);
    url.searchParams.set('direction', (previous.searchParams.get('sort') || 'last') === sort && previous.searchParams.get('direction') !== 'asc' ? 'asc' : 'desc');
    void navigate(url);
  });
  root.addEventListener('keydown', event => { if (event.target.matches('th[data-sort-index]') && ['Enter', ' '].includes(event.key)) { event.preventDefault(); event.target.click(); } });
  window.addEventListener('popstate', () => { const url = new URL(location.href); search.value = url.searchParams.get('q') || ''; blacklist.value = url.searchParams.get('blacklist') || ''; void navigate(url, 'none'); });
  document.getElementById('clientsSearchPanel').addEventListener('shown.bs.collapse', () => search.focus());
  reflect(new URL(location.href));
})();
