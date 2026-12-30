/* Единый выбор сотрудников. Исходное поле и его server-provided scope остаются источником значения. */
(function () {
  'use strict';
  const mounted = new WeakMap();
  let sequence = 0, directory;
  const normalize = value => String(value || '').toLocaleLowerCase('ru').replace(/ё/g, 'е');
  const split = value => String(value || '').split(/[,;\n]+/).map(item => item.trim()).filter(Boolean);
  function mount(source) {
    if (mounted.has(source) || source.closest('.employee-picker')) return;
    const multiple = source.multiple || source.dataset.employeeMultiple === 'true';
    const wrapper = document.createElement('div'); wrapper.className = 'employee-picker';
    const trigger = document.createElement('button'); trigger.type = 'button'; trigger.className = 'form-select employee-picker__trigger';
    trigger.setAttribute('aria-haspopup', 'dialog'); trigger.setAttribute('aria-expanded', 'false');
    const label = document.querySelector(`label[for="${source.id}"]`)?.textContent || source.getAttribute('aria-label') || source.closest('div')?.querySelector('label')?.textContent || 'Сотрудники';
    trigger.setAttribute('aria-label', label.trim());
    const menu = document.createElement('div'); menu.className = 'employee-picker__menu'; menu.hidden = true;
    menu.id = 'employee-picker-' + ++sequence; menu.setAttribute('role', 'dialog'); menu.setAttribute('aria-label', label.trim());
    trigger.setAttribute('aria-controls', menu.id);
    const search = document.createElement('input'); search.type = 'search'; search.className = 'form-control form-control-sm'; search.placeholder = 'Поиск сотрудника'; search.setAttribute('aria-label', 'Поиск сотрудника');
    const list = document.createElement('div'); list.className = 'employee-picker__list';
    const status = document.createElement('div'); status.className = 'small text-muted'; status.setAttribute('role', 'status');
    const scrollHint = document.createElement('div'); scrollHint.className = 'employee-picker__scroll-hint small text-muted'; scrollHint.hidden = true;
    scrollHint.textContent = 'Прокрутите список, чтобы увидеть остальных сотрудников.';
    const done = document.createElement('button'); done.type = 'button'; done.className = 'btn btn-sm btn-outline-secondary'; done.textContent = 'Готово';
    menu.append(search, scrollHint, list, status, done);
    source.before(wrapper); wrapper.append(source, trigger, menu);
    // Не меняем type: legacy form.elements/value и submit остаются прежними.
    source.hidden = true; source.dataset.employeeSource = 'true';
    let remote = null, busy = false, error = '', triggerSnapshot = '', listSnapshot = '', listInteractionSnapshot = '';
    function usesTypedUsernames() { return multiple && source.dataset.employeeValueFormat === 'username-json'; }
    function options() {
      function fromOption(option) {
        const label = option.label || option.textContent || option.value;
        const identity = option.dataset.employeeId ? { userId: option.dataset.employeeId, username: option.dataset.employeeUsername || '' } : { username: option.value };
        const person = window.EmployeeProfiles?.get(identity);
        const fullName = option.dataset.employeeName || (person?.fullName !== option.value ? person?.fullName : '') || label.replace(' · ' + option.value, '');
        const photo = person?.resolved ? person.photo : option.dataset.employeePhoto || person?.photo;
        return { value: option.value, label, fullName, photo, identity };
      }
      if (source instanceof HTMLSelectElement) return Array.from(source.options).filter(option => option.value && !option.disabled).map(fromOption);
      if (source.list) return Array.from(source.list.options).map(fromOption);
      const values = remote || [];
      return usesTypedUsernames()
        ? values.filter(option => typeof option.value === 'string' && option.value.trim())
          .map(option => ({ ...option, value: option.value.toLowerCase() }))
        : values;
    }
    function selected() {
      if (multiple && source instanceof HTMLSelectElement) return Array.from(source.selectedOptions).map(option => option.value);
      if (usesTypedUsernames()) {
        try {
          const values = JSON.parse(source.value || '[]');
          return Array.isArray(values) ? values.filter(value => typeof value === 'string' && value.trim()).map(value => value.toLowerCase()) : [];
        } catch (_) { return []; }
      }
      return multiple ? split(source.value) : (source.value ? [source.value] : []);
    }
    function refresh() {
      const values = selected(), all = options();
      const selectedOptions = values.map(value => {
        const option = all.find(option => option.value === value);
        const person = window.EmployeeProfiles?.get(option?.identity || value);
        const label = option?.fullName || person?.fullName || option?.label || value;
        return { value, label, photo: option?.photo || person?.photo, identity: option?.identity };
      });
      const placeholder = source.dataset.employeePlaceholder || 'Выберите сотрудника';
      const snapshot = JSON.stringify([selectedOptions, placeholder]);
      if (snapshot !== triggerSnapshot) {
        triggerSnapshot = snapshot; trigger.replaceChildren();
        for (const { value, label, photo, identity } of selectedOptions) {
          const chip = document.createElement('span'); chip.className = 'employee-picker__selection';
          if (window.EmployeeProfiles) chip.innerHTML = window.EmployeeProfiles.avatar({ ...identity, username: identity?.username || value, fullName: label, photo });
          const text = document.createElement('span'); text.textContent = label; chip.append(text); trigger.append(chip);
        }
        if (!values.length) trigger.textContent = placeholder;
      }
      trigger.disabled = source.disabled;
      if (source.validity.valid) trigger.removeAttribute('aria-invalid');
      trigger.dataset.uiTooltip = trigger.textContent;
      if (!menu.hidden) render();
    }
    function setValue(values) {
      if (source.disabled) return;
      if (source instanceof HTMLSelectElement && multiple) Array.from(source.options).forEach(option => { option.selected = values.includes(option.value); });
      else if (usesTypedUsernames()) source.value = JSON.stringify(values);
      else source.value = values.join(', ');
      source.dispatchEvent(new Event('input', { bubbles: true })); source.dispatchEvent(new Event('change', { bubbles: true })); refresh();
    }
    const profileAttempts = new Set(), profileQueue = [];
    let profileRequests = 0;
    function hydrateVisibleProfiles() {
      if (menu.hidden || !source.isConnected || !window.EmployeeProfiles?.load) return;
      const bounds = list.getBoundingClientRect(), all = options();
      for (const button of list.querySelectorAll('[data-employee-value]')) {
        const rect = button.getBoundingClientRect();
        if (rect.bottom < bounds.top - 40 || rect.top > bounds.bottom + 40) continue;
        const option = all.find(item => item.value === button.dataset.employeeValue);
        const identity = option?.identity || { username: option?.value };
        if (!option || window.EmployeeProfiles.get(identity)?.resolved) continue;
        const key = JSON.stringify(identity);
        if (!profileAttempts.has(key)) { profileAttempts.add(key); profileQueue.push(identity); }
      }
      pumpProfiles();
    }
    function pumpProfiles() {
      while (profileRequests < 4 && profileQueue.length && !menu.hidden && source.isConnected) {
        const identity = profileQueue.shift();
        if (!options().some(item => JSON.stringify(item.identity || { username: item.value }) === JSON.stringify(identity))) continue;
        profileRequests++;
        window.EmployeeProfiles.load(identity).catch(() => {}).finally(() => { profileRequests--; pumpProfiles(); });
      }
    }
    list.addEventListener('scroll', hydrateVisibleProfiles, { passive: true });
    function render() {
      const current = selected(), query = normalize(search.value), all = options();
      const items = all.filter(option => normalize(option.fullName + ' ' + option.label + ' ' + option.value).includes(query));
      const message = busy ? 'Загрузка сотрудников…' : error || (items.length ? `Найдено: ${items.length}` : 'Сотрудники не найдены');
      if (status.textContent !== message) status.textContent = message;
      queueMicrotask(() => { scrollHint.hidden = menu.hidden || list.scrollHeight <= list.clientHeight + 1; hydrateVisibleProfiles(); });
      const snapshot = JSON.stringify([current, query, items, source.required, source.disabled]);
      // Repeated page/profile refreshes must not remove a focused or pressed option before its click.
      if (snapshot === listSnapshot) return;
      const interaction = JSON.stringify([current, query, source.required, source.disabled]);
      const focused = document.activeElement;
      if (interaction === listInteractionSnapshot && !source.disabled && list.contains(focused)
          && focused?.dataset.employeeValue && items.some(item => item.value === focused.dataset.employeeValue)) return;
      listInteractionSnapshot = interaction;
      listSnapshot = snapshot;
      list.replaceChildren();
      if (!source.required || multiple) {
        const clear = document.createElement('button'); clear.type = 'button'; clear.className = 'employee-picker__option'; clear.textContent = 'Очистить выбор'; clear.addEventListener('click', () => { setValue([]); if (!multiple) close(); }); list.append(clear);
      }
      for (const option of items) {
        const button = document.createElement('button'); button.type = 'button'; button.className = 'employee-picker__option';
        button.disabled = source.disabled;
        if (window.EmployeeProfiles) button.innerHTML = window.EmployeeProfiles.avatar({ ...option.identity, username: option.identity?.username || option.value, fullName: option.fullName || option.label, photo: option.photo });
        const label = document.createElement('span'); label.textContent = option.fullName || option.label;
        const check = document.createElement('span'); check.className = 'employee-picker__check'; check.textContent = current.includes(option.value) ? '✓' : '';
        button.append(label, check); button.dataset.uiTooltip = option.label;
        button.dataset.employeeValue = option.value;
        button.setAttribute('aria-pressed', String(current.includes(option.value)));
        button.addEventListener('click', () => { if (source.disabled || !options().some(item => item.value === option.value)) return; const values = selected(); setValue(multiple ? (values.includes(option.value) ? values.filter(value => value !== option.value) : [...values, option.value]) : [option.value]); if (!multiple) close(); else search.focus({ preventScroll: true }); }); list.append(button);
      }
    }
    function revealInDialog(node) {
      const viewport = wrapper.closest('#dialogParticipantsModal .modal-body, #dialogReassignModal .modal-body');
      if (!viewport) return;
      const visible = viewport.getBoundingClientRect(), bounds = node.getBoundingClientRect();
      if (bounds.top < visible.top || bounds.bottom > visible.bottom) viewport.scrollTop += bounds.top - visible.top - 8;
    }
    function close(restore = true) { menu.hidden = true; trigger.setAttribute('aria-expanded', 'false'); if (restore) { trigger.focus({ preventScroll: true }); revealInDialog(trigger); } }
    async function open() {
      profileAttempts.clear(); profileQueue.length = 0;
      menu.hidden = false; trigger.setAttribute('aria-expanded', 'true'); search.value = ''; refresh(); search.focus({ preventScroll: true }); revealInDialog(menu);
      if (!(source instanceof HTMLSelectElement) && !source.list && !remote) {
        busy = true; error = ''; render();
        try {
          directory ||= fetch('/api/panel-users/options', { credentials: 'same-origin', headers: { Accept: 'application/json' } }).then(async response => { if (!response.ok) throw new Error('Не удалось загрузить сотрудников'); return response.json(); }).catch(ex => { directory = null; throw ex; });
          remote = await directory; if (!Array.isArray(remote)) throw new Error('Неверный ответ справочника');
        } catch (ex) { error = ex.message; } finally { busy = false; if (source.isConnected) refresh(); }
      }
    }
    trigger.addEventListener('click', () => { if (menu.hidden) void open(); else close(); });
    done.addEventListener('click', () => close()); search.addEventListener('input', render);
    wrapper.addEventListener('keydown', event => {
      if (event.key === 'Enter' && event.target === search) { event.preventDefault(); event.stopPropagation(); list.querySelector('[data-employee-value]')?.click(); }
      if (event.key === 'Escape' && !menu.hidden) { event.preventDefault(); event.stopPropagation(); close(); }
      if (['ArrowDown', 'ArrowUp'].includes(event.key) && !menu.hidden) {
        const buttons = Array.from(list.querySelectorAll('button')); const index = buttons.indexOf(document.activeElement);
        event.preventDefault(); (buttons[index + (event.key === 'ArrowDown' ? 1 : -1)] || (event.key === 'ArrowDown' ? buttons[0] : search))?.focus();
      }
    });
    wrapper.addEventListener('focusout', () => setTimeout(() => { if (!wrapper.contains(document.activeElement)) close(false); }, 0));
    document.addEventListener('pointerdown', event => { if (!wrapper.contains(event.target) && !menu.hidden) close(false); }, { signal: (() => { const controller = new AbortController(); wrapper.__employeeAbort = controller; return controller.signal; })() });
    source.addEventListener('change', refresh);
    source.addEventListener('invalid', event => { event.preventDefault(); trigger.focus(); trigger.setAttribute('aria-invalid', 'true'); });
    new MutationObserver(refresh).observe(source, { attributes: true, childList: true, subtree: true });
    mounted.set(source, { refresh, close }); refresh();
  }
  function scan(root = document) {
    const selectors = "#taskForm input[list='usersList'], input[list='projectUsersList'], #dialogParticipantsSelect, #dialogReassignSelect, #membershipUser, #allGrantUser, #assignmentTarget, select[name='assigneeId'], select[name='memberId'], .tasks-property-group select[name='assignee'], #channelEditorAssignmentSingleOperator, #channelEditorAssignmentPoolOperators, #channelEditorPanelNotifEmployees, #channelEditorPanelNotifExclude, [data-ticket-assignee-candidate], [data-ticket-participant-candidate]";
    root.querySelectorAll(selectors).forEach(source => {
      if (source.dataset.employeePicker !== 'true') source.dataset.employeePicker = 'true';
      if (['co', 'watchers'].includes(source.name) || ['channelEditorPanelNotifEmployees', 'channelEditorPanelNotifExclude'].includes(source.id)) source.dataset.employeeMultiple = 'true';
    });
    root.querySelectorAll('[data-employee-picker]:not([data-employee-source])').forEach(mount);
    root.querySelectorAll('[data-employee-source]').forEach(source => mounted.get(source)?.refresh());
  }
  let queued = false;
  new MutationObserver(records => {
    for (const record of records) for (const node of record.removedNodes) if (node instanceof Element) {
      if (!node.isConnected) { node.__employeeAbort?.abort(); node.querySelectorAll('.employee-picker').forEach(item => item.__employeeAbort?.abort()); }
    }
    if (!queued && records.some(record => Array.from(record.addedNodes).some(node => node instanceof Element && node.isConnected && !node.closest('.employee-picker')))) {
      queued = true; queueMicrotask(() => { queued = false; scan(); });
    }
  }).observe(document.documentElement, { childList: true, subtree: true });
  document.addEventListener('shown.bs.modal', () => scan());
  document.addEventListener('reset', () => setTimeout(() => scan(), 0));
  window.EmployeePicker = { refresh: scan };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => scan()); else scan();
})();
