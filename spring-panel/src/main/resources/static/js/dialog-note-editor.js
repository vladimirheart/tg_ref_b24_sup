/* Reuse the knowledge-note editor without navigating or replacing the customer's composer. */
(function () {
  'use strict';
  let dialog, frame, state, active, returnFocus, previousOverflow;
  let confirmingClose = false;
  async function requestClose() {
    if (confirmingClose || !dialog?.open) return;
    let dirty = false;
    try { dirty = frame?.contentWindow?.IguanaNoteEditorState?.hasChanges() === true; } catch (_) {}
    if (dirty) {
      confirmingClose = true;
      try { if (!await window.PanelDialogs.confirm('Закрыть заметку без сохранения изменений?')) return; }
      finally { confirmingClose = false; }
    }
    dialog.close();
  }
  function ensure() {
    if (dialog) return;
    dialog = document.createElement('dialog'); dialog.id = 'dialogNoteEditor'; dialog.className = 'dialog-note-editor';
    dialog.setAttribute('aria-labelledby', 'dialogNoteEditorTitle');
    const header = document.createElement('header'); header.className = 'dialog-note-editor__header';
    const title = document.createElement('h2'); title.id = 'dialogNoteEditorTitle'; title.className = 'h5 mb-0'; title.textContent = 'Новая заметка';
    const close = document.createElement('button'); close.type = 'button'; close.className = 'btn-close'; close.setAttribute('aria-label', 'Закрыть редактор заметки');
    close.addEventListener('click', requestClose); header.append(title, close);
    state = document.createElement('p'); state.className = 'small text-muted px-3 mb-2'; state.setAttribute('role', 'status');
    dialog.append(header, state); document.body.append(dialog);
    dialog.addEventListener('keydown', event => { if (event.key === 'Escape') event.stopPropagation(); });
    dialog.addEventListener('cancel', event => { event.preventDefault(); void requestClose(); });
    // Bootstrap's underlying modal must not reclaim focus from the top-layer editor.
    document.addEventListener('focusin', event => { if (dialog.open && dialog.contains(event.target)) event.stopImmediatePropagation(); }, true);
    dialog.addEventListener('close', () => {
      if (dialog.open) return;
      const session = active; active = null; frame?.remove(); frame = null;
      document.body.style.overflow = previousOverflow;
      if (returnFocus?.isConnected && session?.isCurrentView(session.view)) returnFocus.focus({ preventScroll: true });
    });
    window.addEventListener('message', event => {
      const session = active, data = event.data;
      if (!session || !dialog.open || event.origin !== location.origin || event.source !== frame?.contentWindow
          || data?.context !== session.context) return;
      if (data.type === 'iguana-note-editor-saved' && /^[1-9][0-9]*$/.test(String(data.noteId || ''))) {
        if (session.isCurrentView(session.view)) session.onSaved?.(String(data.noteId));
        dialog.close();
      } else if (data.type === 'iguana-note-editor-close') void requestClose();
    });
  }
  function open(options) {
    if (!options?.view || !options.isCurrentView?.(options.view)) return;
    ensure();
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    const context = Array.from(bytes, value => value.toString(16).padStart(2, '0')).join('');
    active = { ...options, context }; returnFocus = document.activeElement;
    if (!dialog.open) previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    frame?.remove(); frame = document.createElement('iframe'); frame.className = 'dialog-note-editor__frame'; frame.title = 'Форма создания заметки';
    frame.referrerPolicy = 'same-origin'; state.textContent = 'Загрузка формы…'; state.hidden = false;
    const session = active, currentFrame = frame;
    frame.addEventListener('load', () => {
      if (active !== session || frame !== currentFrame || !dialog.open) return;
      try {
        const ready = frame.contentDocument?.querySelector('[data-knowledge-note-form]');
        state.hidden = Boolean(ready);
        if (!ready) state.textContent = 'Форма недоступна. Проверьте авторизацию и доступ к базе знаний.';
      } catch (_) { state.textContent = 'Не удалось открыть форму заметки.'; }
    });
    frame.src = '/knowledge-base/notes/embedded/new?' + new URLSearchParams({ context });
    dialog.append(frame);
    if (!dialog.open) dialog.showModal();
  }
  window.DialogNoteEditor = { open };
})();
