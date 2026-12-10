(function () {
  'use strict';

  function formatTimes() {
    const uiTime = window.iguanaUiTime;
    document.querySelectorAll('[data-note-time]').forEach(function (element) {
      const value = element.getAttribute('datetime') || element.textContent || '';
      if (!value) return;
      if (uiTime && typeof uiTime.formatDateTime === 'function') {
        element.textContent = uiTime.formatDateTime(value, { fallback: value });
      }
    });
  }

  function bindCustomFields() {
    const container = document.querySelector('[data-note-custom-fields]');
    const addButton = document.querySelector('[data-note-add-field]');
    if (!container || !addButton) return;

    function bindRemove(button) {
      if (!button || button.dataset.noteBound === '1') return;
      button.dataset.noteBound = '1';
      button.addEventListener('click', function () {
        const row = button.closest('[data-note-field-row]');
        if (row) { row.remove(); container.closest('form')?.dispatchEvent(new Event('input', { bubbles: true })); }
      });
    }

    container.querySelectorAll('[data-note-remove-field]').forEach(bindRemove);
    addButton.addEventListener('click', function () {
      const row = document.createElement('div');
      row.className = 'row g-2 mb-2';
      row.setAttribute('data-note-field-row', '');
      row.innerHTML = '<div class="col-md-5"><input class="form-control" name="customFieldKey" maxlength="120" placeholder="Название поля"></div>' +
        '<div class="col-md-6"><input class="form-control" name="customFieldValue" maxlength="4000" placeholder="Значение"></div>' +
        '<div class="col-md-1 d-grid"><button class="btn btn-outline-secondary" type="button" data-note-remove-field aria-label="Удалить поле"><i class="bi bi-x-lg"></i></button></div>';
      container.appendChild(row);
      container.closest('form')?.dispatchEvent(new Event('input', { bubbles: true }));
      bindRemove(row.querySelector('[data-note-remove-field]'));
      row.querySelector('input')?.focus();
    });
  }

  function bindPhotos() {
    const form = document.querySelector('[data-knowledge-note-form]');
    const body = form?.querySelector('[name="body"]');
    const textarea = form?.querySelector('[data-note-text]');
    const button = form?.querySelector('[data-note-add-photo]');
    const input = form?.querySelector('[data-note-photo-input]');
    const state = form?.querySelector('[data-note-photo-state]');
    const preview = form?.querySelector('[data-note-body-preview]');
    const content = window.IguanaNoteContent;
    if (!body || !textarea || !button || !input || !state || !preview || !content) return;
    let uploading = false;
    const parts = content.parts(body.value);
    const files = parts.filter(part => part.photo || part.file).map(part => part.photo
      ? `![${part.alt}](${part.photo})` : `[${part.name}](${part.file})`);
    textarea.value = parts.filter(part => part.text).map(part => part.text).join('');
    function syncBody() {
      body.value = textarea.value + (files.length ? '\n' + files.join('\n') + '\n' : '');
      textarea.setCustomValidity(body.value.length > 100000 ? 'Текст и вложения превышают допустимую длину заметки.' : '');
      form.dispatchEvent(new Event('input', { bubbles: true }));
    }
    function refreshPreview() {
      preview.hidden = !files.length;
      preview.replaceChildren();
      files.forEach((reference, index) => {
        const row = document.createElement('div'); row.className = 'note-attachment-row';
        const card = document.createElement('div'); content.render(card, reference);
        const remove = document.createElement('button'); remove.type = 'button'; remove.className = 'btn btn-outline-secondary ui-icon-button';
        remove.setAttribute('aria-label', 'Убрать вложение из заметки'); remove.setAttribute('data-ui-tooltip', 'Убрать вложение');
        remove.innerHTML = '<i class="bi bi-x-lg" aria-hidden="true"></i>';
        remove.addEventListener('click', () => { files.splice(index, 1); syncBody(); refreshPreview(); });
        row.append(card, remove); preview.append(row);
      });
    }
    async function upload(files) {
      if (uploading || !files.length) return;
      uploading = true; form.dataset.noteUploading = '1'; button.disabled = true;
      const submit = form.querySelector('[type="submit"]');
      const wasDisabled = submit?.disabled;
      if (submit) submit.disabled = true;
      state.classList.remove('text-danger');
      let added = 0;
      try {
        for (const file of files) {
          const isPhoto = /\.(png|jpe?g|gif|webp)$/i.test(file.name);
          if (!file.size || file.size > (isPhoto ? 10 : 50) * 1024 * 1024) throw new Error('Фотографии — до 10 МБ, остальные файлы — до 50 МБ.');
          if (body.value.length > 99000) throw new Error('В заметке недостаточно места для вложения.');
          state.textContent = `Загрузка файла ${added + 1} из ${files.length}…`;
          const data = new FormData(); data.append('file', file);
          const token = document.querySelector('meta[name="_csrf"]')?.content || form.querySelector('[name="_csrf"]')?.value;
          const header = document.querySelector('meta[name="_csrf_header"]')?.content || 'X-CSRF-TOKEN';
          const response = await fetch('/api/attachments/knowledge-base/note-files', {
            method: 'POST', credentials: 'same-origin', headers: token ? { [header]: token } : {}, body: data
          });
          if (!response.ok || response.redirected) throw new Error('Не удалось загрузить файл. Проверьте доступ и повторите попытку.');
          const metadata = await response.json();
          const path = content.attachmentPath('/api/attachments/knowledge-base/' + encodeURIComponent(metadata.storedName || ''));
          if (!path) throw new Error('Хранилище вернуло неподдерживаемое имя файла.');
          const label = String(metadata.originalName || file.name).replace(/[\[\]\r\n]/g, ' ');
          const reference = isPhoto && content.photoPath(path) ? `\n![Фото](${path})\n` : `\n[${label}](${path})\n`;
          if (body.value.length + reference.length > 100000) throw new Error('Превышена максимальная длина заметки.');
          files.push(reference.trim()); syncBody();
          added++;
        }
        state.textContent = `Добавлено файлов: ${added}. Сохраните заметку.`;
      } catch (error) {
        state.classList.add('text-danger');
        state.textContent = `${added ? `Добавлено: ${added}. ` : ''}${error.message}`;
      } finally {
        uploading = false; delete form.dataset.noteUploading; button.disabled = false; input.value = '';
        if (submit) submit.disabled = wasDisabled;
        form.dispatchEvent(new Event('input', { bubbles: true }));
        refreshPreview();
      }
    }
    button.addEventListener('click', () => input.click());
    input.addEventListener('change', () => upload(Array.from(input.files || [])));
    textarea.addEventListener('paste', event => {
      const files = Array.from(event.clipboardData?.files || []);
      if (files.length) { event.preventDefault(); upload(files); }
    });
    textarea.addEventListener('input', syncBody);
    form.addEventListener('submit', event => {
      if (uploading) { event.preventDefault(); state.textContent = 'Дождитесь окончания загрузки файлов.'; }
    });
    refreshPreview();
  }

  function bindChanges() {
    const form = document.querySelector('[data-knowledge-note-form]');
    if (!form) return;
    const snapshot = () => JSON.stringify(Array.from(new FormData(form), ([key, value]) => [key, String(value)]));
    let saved = snapshot(), submitting = false;
    const hasChanges = () => saved !== snapshot();
    function refresh() {
      form.dataset.noteDirty = String(hasChanges());
      const state = form.querySelector('[data-note-save-state]');
      if (state && !submitting) state.textContent = hasChanges() ? 'Есть несохранённые изменения.' : '';
    }
    window.IguanaNoteEditorState = Object.freeze({ hasChanges,
      markSaved() { saved = snapshot(); submitting = false; refresh(); },
    });
    form.addEventListener('input', refresh); form.addEventListener('change', refresh);
    form.addEventListener('submit', event => {
      if (event.defaultPrevented || !form.checkValidity() || form.dataset.noteUploading === '1') return;
      if (window.parent === window) submitting = true;
    });
    window.addEventListener('beforeunload', event => {
      if (hasChanges() && !submitting) { event.preventDefault(); event.returnValue = ''; }
    });
    document.addEventListener('click', async event => {
      const link = event.target.closest('a[href]');
      if (!link || !hasChanges() || event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey
        || event.altKey || link.hasAttribute('download') || link.target === '_blank' || link.getAttribute('href').startsWith('#')) return;
      event.preventDefault();
      if (await window.PanelDialogs.confirm('Есть несохранённые изменения. Уйти без сохранения?')) { submitting = true; window.location.assign(link.href); }
    });
    refresh();
  }

  function init() {
    formatTimes();
    bindCustomFields();
    bindPhotos();
    bindChanges();
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init, { once: true });
  else init();
})();
