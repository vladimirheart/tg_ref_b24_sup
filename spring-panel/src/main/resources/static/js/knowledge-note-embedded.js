/* Runs only in the same-origin editor opened from a dialog. */
(function () {
  'use strict';
  function init() {
    const form = document.querySelector('[data-knowledge-note-form]');
    const context = document.body.dataset.noteEditorContext;
    if (!form || !context || window.parent === window) return;
    const state = form.querySelector('[data-note-save-state]'), submit = form.querySelector('[type="submit"]');
    let saving = false;
    function announce(type, extra = {}) { window.parent.postMessage({ type, context, ...extra }, location.origin); }
    form.querySelector('[data-note-editor-close]')?.addEventListener('click', () => announce('iguana-note-editor-close'));
    form.addEventListener('submit', async event => {
      if (event.defaultPrevented) return;
      event.preventDefault();
      if (saving || !form.reportValidity()) return;
      saving = true; submit.disabled = true; state.textContent = 'Сохранение…';
      try {
        const token = form.querySelector('[name="_csrf"]')?.value;
        const header = document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';
        const response = await fetch(form.action, { method: 'POST', credentials: 'same-origin', redirect: 'error',
          headers: { Accept: 'application/json', ...(token ? { [header]: token } : {}) }, body: new FormData(form) });
        if (!response.ok) {
          if (window.PanelErrors?.read) await window.PanelErrors.read(response, { operation: 'Сохранение заметки' });
          throw new Error('Не удалось сохранить заметку. Проверьте доступ и введённые данные.');
        }
        const data = await response.json();
        if (data?.success !== true || !/^[1-9][0-9]*$/.test(String(data.noteId || ''))) throw new Error('Не получено подтверждение сохранения. Проверьте список заметок перед повтором.');
        window.IguanaNoteEditorState?.markSaved();
        state.textContent = 'Заметка сохранена.'; announce('iguana-note-editor-saved', { noteId: String(data.noteId) });
      } catch (error) {
        state.textContent = error?.message || 'Результат сохранения неизвестен. Проверьте список заметок перед повтором.';
        state.scrollIntoView({ block: 'nearest' });
      } finally { saving = false; submit.disabled = false; }
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init, { once: true }); else init();
})();
