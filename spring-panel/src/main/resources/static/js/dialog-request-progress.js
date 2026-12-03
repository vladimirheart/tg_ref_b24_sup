(function () {
  if (window.DialogRequestProgress) return;
  const pending = new WeakMap();
  function begin(button, isCurrent = () => true) {
    if (!button) return () => {};
    const previous = pending.get(button);
    if (previous?.isCurrent()) return null;
    previous?.finish();
    const iconOnly = button.classList.contains('dialog-details-action-icon');
    const concealed = iconOnly ? Array.from(button.children).filter(child => !child.classList.contains('d-none')) : [];
    concealed.forEach(child => child.classList.add('d-none'));
    const spinner = document.createElement('span');
    spinner.className = 'spinner-border spinner-border-sm' + (iconOnly ? '' : ' me-1');
    spinner.setAttribute('aria-hidden', 'true');
    button.insertBefore(spinner, button.firstChild);
    button.setAttribute('aria-busy', 'true');
    let timer;
    const entry = { isCurrent, finish };
    pending.set(button, entry);
    function finish() {
      clearTimeout(timer);
      spinner.remove();
      if (pending.get(button) !== entry) return;
      pending.delete(button);
      concealed.forEach(child => { if (child.parentNode === button) child.classList.remove('d-none'); });
      button.removeAttribute('aria-busy');
    }
    function watch() {
      if (button.isConnected === false || !isCurrent()) { finish(); return; }
      timer = setTimeout(watch, 200);
    }
    watch();
    return finish;
  }
  window.DialogRequestProgress = { begin };
})();
