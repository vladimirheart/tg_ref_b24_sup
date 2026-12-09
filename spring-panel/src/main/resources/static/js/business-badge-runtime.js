/* One presentation contract for initial rows, fetched rows and the dialog header. */
(function () {
  const hex = value => /^#[0-9a-f]{6}$/i.test(String(value || '').trim()) ? String(value).trim() : '';
  const icon = value => /^(https?:\/\/|\/(?!\/)|data:image\/)/i.test(String(value || '').trim()) ? String(value).trim() : '';
  function normalize(raw) {
    return Object.fromEntries(Object.entries(raw || {}).filter(([key]) => key.trim()).map(([key, config]) => [key.trim(), {
      background: hex(config?.background_color), text: hex(config?.text_color), icon: icon(config?.icon),
    }]));
  }
  function resolve(styles, label) {
    const key = String(label || '').trim();
    if (!styles || !key) return {};
    if (Object.hasOwn(styles, key)) return styles[key];
    const matches = Object.keys(styles).filter(name => name.toLocaleLowerCase('ru') === key.toLocaleLowerCase('ru'));
    return matches.length === 1 ? styles[matches[0]] : {};
  }
  function apply(element, label, style = {}) {
    if (!element) return;
    const text = String(label || '—').trim() || '—';
    element.style.removeProperty('background-color');
    element.style.removeProperty('color');
    for (const [key, value] of [['--business-bg', hex(style.background)], ['--business-fg', hex(style.text)]]) {
      if (value) element.style.setProperty(key, value); else element.style.removeProperty(key);
    }
    const name = document.createElement('span'); name.className = 'dialog-business-text'; name.textContent = text;
    element.replaceChildren(name);
    if (icon(style.icon)) {
      const picture = document.createElement('img'); picture.src = icon(style.icon); picture.alt = ''; picture.width = picture.height = 4;
      const spot = document.createElement('span'); spot.className = 'dialog-business-icon'; spot.setAttribute('aria-hidden', 'true'); spot.append(picture);
      element.prepend(spot);
    }
    element.dataset.uiTooltip = `Бизнес: ${text}`;
    element.setAttribute('aria-label', `Бизнес: ${text}`);
    element.removeAttribute('title');
  }
  function render(label, style) {
    const pill = document.createElement('div'); pill.className = 'dialog-business-pill'; apply(pill, label, style); return pill.outerHTML;
  }
  window.BusinessBadgeRuntime = Object.freeze({ normalize, resolve, apply, render });
})();
