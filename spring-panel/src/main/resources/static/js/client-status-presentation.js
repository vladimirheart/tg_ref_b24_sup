/* Client status appearance is shared by server rows, fetched rows and cards. */
(function () {
  if (window.ClientStatusPresentation) return;
  const text = value => String(value == null ? '' : value).trim();
  const color = value => /^#[0-9a-f]{6}$/i.test(text(value)) ? text(value) : '';
  function create(raw = {}) {
    const colors = Object.fromEntries(Object.entries(raw || {}).filter(([key, value]) => text(key) && color(value)).map(([key, value]) => [text(key), color(value)]));
    function resolve(label) {
      const key = text(label);
      if (Object.hasOwn(colors, key)) return colors[key];
      const matches = Object.keys(colors).filter(name => name.toLocaleLowerCase('ru') === key.toLocaleLowerCase('ru'));
      return matches.length === 1 ? colors[matches[0]] : '';
    }
    function apply(element, label) {
      if (!element) return;
      element.classList.add('client-status-badge');
      element.dataset.clientStatusLabel = text(label);
      element.textContent = text(label) || '—';
      const value = resolve(label);
      if (value) element.style.setProperty('--client-status-color', value); else element.style.removeProperty('--client-status-color');
    }
    function render(label) {
      const element = document.createElement('span'); apply(element, label); return element.outerHTML;
    }
    function refresh(root = document) {
      const nodes = [...root.querySelectorAll('[data-client-status-label]')];
      if (root.matches?.('[data-client-status-label]')) nodes.unshift(root);
      nodes.forEach(element => apply(element, element.dataset.clientStatusLabel));
      root.querySelectorAll('[data-client-status-ring]').forEach(element => {
        const label = element.dataset.clientStatusRing, value = resolve(label);
        element.classList.toggle('status-has-color', Boolean(text(label)));
        if (value) element.style.setProperty('--status-color', value); else element.style.removeProperty('--status-color');
      });
    }
    return Object.freeze({ apply, render, refresh });
  }
  window.ClientStatusPresentation = Object.freeze({ create });
}());
