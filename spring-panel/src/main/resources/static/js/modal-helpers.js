/* Application bubbles share the notification component; no browser dialog fallback. */
(function () {
  if (window.__appModalHelpersInitialized) return;
  window.__appModalHelpersInitialized = true;
  let queue = Promise.resolve(), serial = 0;
  const ready = () => document.body ? Promise.resolve() : new Promise(resolve => document.addEventListener('DOMContentLoaded', resolve, { once: true }));
  function node(tag, className, text) {
    const element = document.createElement(tag); element.className = className || '';
    if (text != null) element.textContent = String(text);
    return element;
  }
  async function open(kind, options) {
    await ready();
    return new Promise(resolve => {
      const previous = document.activeElement, id = 'app-bubble-' + (++serial);
      const parent = document.fullscreenElement || Array.from(document.querySelectorAll('.modal.show')).at(-1) || document.body;
      const scrollHost = parent === document.body ? document.body : parent;
      const previousOverflow = scrollHost.style.overflow; scrollHost.style.overflow = 'hidden';
      const overlay = node('div', 'ui-notification-overlay');
      overlay.style.overscrollBehavior = 'contain';
      overlay.id = kind === 'prompt' ? 'promptActionModal' : kind === 'confirm' ? 'confirmActionModal' : 'appMessageModal';
      const popup = node('section', 'ui-notification-popup');
      popup.setAttribute('role', 'alertdialog'); popup.setAttribute('aria-modal', 'true');
      popup.setAttribute('aria-labelledby', id + '-title'); popup.setAttribute('aria-describedby', id + '-message');
      const tone = options.confirmVariant || options.variant || (kind === 'confirm' ? 'danger' : 'info');
      const header = node('div', 'ui-notification-header ui-notification-header--' + (['danger','warning','success'].includes(tone) ? tone : 'info'));
      const title = node('strong', '', options.title || (kind === 'prompt' ? 'Введите значение' : kind === 'confirm' ? 'Подтвердите действие' : 'Сообщение')); title.id = id + '-title';
      const close = node('button', 'btn-close ui-notification-close'); close.type = 'button'; close.setAttribute('aria-label', 'Закрыть');
      header.append(title, close);
      const body = node('div', 'ui-notification-body');
      const message = node(kind === 'prompt' ? 'label' : 'p', kind === 'prompt' ? 'form-label' : 'mb-0', options.message || ''); message.id = id + '-message'; body.append(message);
      let input, feedback;
      if (kind === 'prompt') {
        input = node('input', 'form-control'); input.type = 'text'; input.id = id + '-input'; input.dataset.promptInput = '';
        input.value = String(options.defaultValue ?? ''); input.placeholder = options.placeholder || '';
        input.setAttribute('aria-label', options.message || options.title || 'Введите значение'); message.htmlFor = input.id;
        feedback = node('div', 'invalid-feedback'); feedback.id = id + '-feedback'; feedback.dataset.promptFeedback = '';
        input.setAttribute('aria-describedby', feedback.id); body.append(input, feedback);
      }
      const footer = node('div', 'ui-notification-footer gap-2');
      const cancel = node('button', 'btn btn-outline-secondary btn-sm', options.cancelText || 'Отмена'); cancel.type = 'button'; cancel.dataset.bubbleCancel = '';
      if (!options.cancelText || options.cancelText === 'Отмена') {
        cancel.classList.add('ui-icon-button'); cancel.setAttribute('aria-label', 'Отмена'); cancel.dataset.uiTooltip = 'Отмена';
        cancel.innerHTML = '<i class="bi bi-x-lg" aria-hidden="true"></i>';
      }
      const accept = node('button', 'btn btn-' + (kind === 'confirm' && tone === 'danger' ? 'danger' : 'primary') + ' btn-sm', options.confirmText || (kind === 'prompt' ? 'Сохранить' : kind === 'confirm' ? 'Продолжить' : 'ОК'));
      accept.type = 'button'; accept.dataset[kind === 'prompt' ? 'promptAccept' : 'confirmAccept'] = '';
      if (kind !== 'alert') footer.append(cancel); footer.append(accept); popup.append(header, body, footer); overlay.append(popup); parent.append(overlay);
      let finished = false;
      function finish(accepted) {
        if (finished) return;
        const value = kind === 'prompt' ? (accepted ? input.value : null) : Boolean(accepted);
        if (accepted && kind === 'prompt' && typeof options.validate === 'function') {
          const error = options.validate(value);
          if (error) { feedback.textContent = String(error); feedback.style.display = 'block'; input.classList.add('is-invalid'); input.setAttribute('aria-invalid', 'true'); input.focus(); return; }
        }
        finished = true; parent.removeEventListener('hide.bs.modal', parentClosing); overlay.remove(); scrollHost.style.overflow = previousOverflow;
        if (previous instanceof HTMLElement && previous.isConnected) previous.focus({ preventScroll: true });
        try {
          const callback = kind === 'alert' ? options.onHidden : accepted ? (kind === 'prompt' ? options.onSubmit : options.onConfirm) : options.onCancel;
          if (typeof callback === 'function') Promise.resolve(callback(value)).catch(error => console.error('Application bubble callback failed', error));
        } catch (error) { console.error('Application bubble callback failed', error); } finally { resolve(value); }
      }
      function parentClosing(event) { if (!event.defaultPrevented) finish(false); }
      parent.addEventListener('hide.bs.modal', parentClosing);
      close.addEventListener('click', () => finish(false)); cancel.addEventListener('click', () => finish(false)); accept.addEventListener('click', () => finish(true));
      overlay.addEventListener('click', event => { if (event.target === overlay) finish(false); });
      overlay.addEventListener('keydown', event => {
        event.stopPropagation();
        if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); finish(false); return; }
        if (event.key === 'Enter' && event.target === input && !event.isComposing) { event.preventDefault(); finish(true); return; }
        if (event.key !== 'Tab') return;
        const controls = Array.from(popup.querySelectorAll('button:not(:disabled),input:not(:disabled)')).filter(control => control.getClientRects().length);
        const first = controls[0], last = controls.at(-1);
        if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
        else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
      });
      (input || (kind === 'confirm' ? cancel : accept)).focus({ preventScroll: true }); if (input) input.select();
    });
  }
  function enqueue(kind, options = {}) {
    const pending = queue.then(() => open(kind, options));
    queue = pending.catch(error => { console.error('Application bubble failed', error); });
    return pending;
  }
  window.showAppModalMessage = options => { void enqueue('alert', options); return true; };
  window.showConfirmActionModal = options => enqueue('confirm', options);
  window.showPromptModal = options => enqueue('prompt', options);
  window.PanelDialogs = Object.freeze({
    alert: message => { void enqueue('alert', { message }); },
    confirm: message => enqueue('confirm', { message }),
    prompt: (message, defaultValue = '') => enqueue('prompt', { message, defaultValue }),
  });
  const confirmedForms = new WeakSet(), pendingForms = new WeakSet();
  document.addEventListener('submit', event => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.hasAttribute('data-confirm-submit')) return;
    if (confirmedForms.has(form)) { confirmedForms.delete(form); return; }
    event.preventDefault(); event.stopImmediatePropagation();
    if (pendingForms.has(form)) return;
    pendingForms.add(form);
    const submitter = event.submitter;
    window.PanelDialogs.confirm(form.dataset.confirmSubmit).then(accepted => {
      pendingForms.delete(form);
      if (accepted && form.isConnected) { confirmedForms.add(form); form.requestSubmit(submitter || undefined); confirmedForms.delete(form); }
    });
  }, true);
})();
