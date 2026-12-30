(function () {
  const table = document.getElementById('tasksTable');
  if (!table) return;

  const tbody = document.getElementById('tasksBody') || table.querySelector('tbody');
  const filters = document.getElementById('filters');
  const filtersPanel = document.getElementById('taskFiltersPanel');
  const filterButton = document.getElementById('filtersBtn');
  const filterStatus = document.getElementById('taskFilterStatus');
  let appliedFilters = new URLSearchParams(filters ? new FormData(filters) : undefined);
  let listGeneration = 0, listLoading = false;
  const pageSizeSel = document.getElementById('pageSizeSel');
  const pager = document.getElementById('pagination');
  const totalCounter = document.getElementById('tasksTotal');
  const shownCounter = document.getElementById('tasksShown');
  const summaryEl = document.getElementById('tasksSummary');
  const projectScope = document.getElementById('taskProjectScope');
  const scopeButtons = Array.from(document.querySelectorAll('[data-task-scope]'));

  const taskModalEl = document.getElementById('taskModal');
  const taskModal = (taskModalEl && typeof bootstrap !== 'undefined' && bootstrap.Modal)
    ? bootstrap.Modal.getOrCreateInstance(taskModalEl)
    : null;
  const taskForm = document.getElementById('taskForm');
  const taskId = document.getElementById('taskId');
  const taskNumber = document.getElementById('taskNumber');
  const taskBody = document.getElementById('bodyEditor');
  const taskProjects = document.getElementById('taskProjectsSelect');
  const clearTaskProjectsBtn = document.getElementById('clearTaskProjectsBtn');
  const taskEvents = document.getElementById('taskEvents');
  const taskHistory = document.getElementById('history');
  const commentsBlock = document.getElementById('commentsBlock');
  const comments = document.getElementById('comments');
  const commentEditor = document.getElementById('commentEditor');
  const sendCommentBtn = document.getElementById('sendCommentBtn');
  const saveTaskBtn = document.getElementById('saveTaskBtn');
  const deleteTaskBtn = document.getElementById('deleteTaskBtn');
  const editTaskBtn = document.getElementById('editToggleBtn');
  const timeLeft = document.getElementById('timeLeft');
  const createdAt = document.getElementById('createdAt');

  const FINAL_STATUSES = new Set(['завершена', 'отменена']);
  const state = {
    page: 1,
    pageSize: pageSizeSel ? (Number.parseInt(pageSizeSel.value, 10) || 20) : 20,
    sortBy: 'last_activity_at',
    sortDir: 'desc',
    total: 0,
    mine: false,
    projectId: '',
    projects: [],
  };

  let dirty = false;
  let commentDirty = false;
  let forcedClose = false;
  let saving = false, openGeneration = 0;
  let sendingComment = false, currentComments = [], editingComment = null, deletingAttachment = false;
  let commentsMore = false, commentsBefore = null, commentsLoading = false, commentsError = '';
  let commentPageGeneration = 0, lastCommentScrollTop = 0, commentTouchY = null;
  let stickCommentsToLatest = true;
  const commentResizeObserver = typeof ResizeObserver === 'function' ? new ResizeObserver(() => {
    if (stickCommentsToLatest && comments) { comments.scrollTop = comments.scrollHeight; lastCommentScrollTop = comments.scrollTop; }
  }) : null;
  const attachments = window.TaskAttachments?.create({
    modal: taskModalEl, body: taskBody, comment: commentEditor,
    onChange: scope => { if (scope === 'body') markDirty(); else commentDirty = !!editingComment || !!commentEditor?.textContent?.trim() || !!attachments?.files('comment').length; },
    onError: error => showError('Ошибка вложения', error),
    onRemove: removeAttachment,
  });
  const employeeProfiles = window.EmployeeProfiles;
  document.querySelectorAll('#usersList option').forEach(option => employeeProfiles?.remember({
    username: option.value, fullName: option.dataset.employeeName || option.label,
    photo: option.dataset.employeePhoto, department: option.dataset.employeeDepartment,
  }));
  const employeeLink = username => employeeProfiles?.link(username) || escapeHtml(username || '—');

  function markDirty() {
    dirty = true;
    const message = document.getElementById('taskSaveState');
    if (message) message.textContent = 'Есть изменения';
  }

  function selectTaskPane(pane) {
    if (!taskModalEl) return;
    taskModalEl.dataset.activePane = pane;
    taskModalEl.querySelectorAll('[data-task-pane-tab]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.taskPaneTab === pane)));
    if (pane === 'chat') { stickCommentsToLatest = true; requestAnimationFrame(() => { if (comments) { comments.scrollTop = comments.scrollHeight; lastCommentScrollTop = comments.scrollTop; } }); }
  }

  taskModalEl?.querySelectorAll('[data-task-pane-tab]').forEach(button => button.addEventListener('click', () => selectTaskPane(button.dataset.taskPaneTab)));

  function renderPeople() {
    const container = document.getElementById('taskPeople');
    if (!container || !taskForm) return;
    const groups = [
      ['creator', 'Постановщик'], ['assignee', 'Ответственный'],
      ['co', 'Соисполнитель'], ['watchers', 'Наблюдатель'],
    ];
    const people = new Map();
    groups.forEach(([name, label]) => {
      const raw = String(taskForm.elements.namedItem(name)?.value || '');
      const values = ['co', 'watchers'].includes(name) ? raw.split(/[,;\n]+/).map(value => value.trim()).filter(Boolean) : (raw ? [raw] : []);
      values.forEach(username => {
        const identity = username.toLowerCase();
        if (!people.has(identity)) people.set(identity, { username, roles: new Set() });
        people.get(identity).roles.add(label);
      });
    });
    container.innerHTML = Array.from(people.values()).map(person => `<div class="tasks-person-group">${employeeLink(person.username)}<span class="tasks-person-role">${Array.from(person.roles).join(' · ')}</span></div>`).join('');
    if (!taskForm.elements.namedItem('assignee')?.value) container.insertAdjacentHTML('afterbegin', '<div class="small text-muted">Ответственный не выбран</div>');
    employeeProfiles?.refresh(container);
  }

  function updateExtraSummary() {
    const summary = document.getElementById('taskExtraSummary');
    const projects = Array.from(taskProjects?.selectedOptions || []).map(option => option.textContent);
    const tags = String(taskForm?.elements.namedItem('tags')?.value || '').split(',').map(value => value.trim()).filter(Boolean);
    if (summary) summary.textContent = [...projects, ...tags].join(' · ') || 'Не указаны';
  }

  function resetDisclosures(creating = false) {
    taskModalEl?.querySelectorAll('[data-task-disclosure]').forEach(panel => { panel.open = creating && panel.classList.contains('tasks-participant-editor'); });
    resetTaskPaneScroll();
    const message = document.getElementById('taskSaveState');
    if (message) message.textContent = '';
    if (commentEditor) commentEditor.innerHTML = '';
    commentDirty = false;
    editingComment = null;
    syncCommentMode();
  }

  const csrfToken = document.querySelector('meta[name="_csrf"]')?.getAttribute('content') || '';
  const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.getAttribute('content') || 'X-XSRF-TOKEN';

  function requestOptions(options = {}) {
    const merged = { credentials: 'same-origin', ...options };
    const method = String(merged.method || 'GET').toUpperCase();
    if (['GET', 'HEAD', 'OPTIONS', 'TRACE'].includes(method) || !csrfToken) return merged;
    const headers = new Headers(merged.headers || {});
    headers.set(csrfHeader, csrfToken);
    return { ...merged, headers };
  }

  function escapeHtml(value) {
    return String(value ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#039;');
  }

  function fmtDateTime(value) {
    if (!value) return '—';
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString();
  }

  function toLocalDateTime(value) {
    if (!value) return '';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return '';
    const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
    return local.toISOString().slice(0, 16);
  }

  function isFinalStatus(value) {
    return FINAL_STATUSES.has(String(value || '').trim().toLowerCase());
  }

  function humanLeft(ms) {
    if (!Number.isFinite(ms)) return '—';
    const overdue = ms < 0;
    let seconds = Math.floor(Math.abs(ms) / 1000);
    let value;
    if (seconds < 3600) value = `${Math.max(1, Math.floor(seconds / 60))} мин`;
    else if (seconds < 86400) value = `${Math.floor(seconds / 3600)} ч`;
    else if (seconds < 604800) value = `${Math.floor(seconds / 86400)} дн`;
    else if (seconds < 2592000) value = `${Math.floor(seconds / 604800)} нед`;
    else value = `${Math.floor(seconds / 2592000)} мес`;
    return overdue ? `-${value}` : value;
  }

  async function httpJson(url, options = {}) {
    const response = await fetch(url, requestOptions(options));
    if (response.status === 401) {
      window.location.href = '/login';
      throw new Error('Unauthorized');
    }
    if (!response.ok) {
      let message = `HTTP ${response.status}`;
      try {
        const payload = await response.json();
        message = payload?.message || payload?.error || payload?.detail || message;
      } catch (_error) {
        // keep HTTP fallback
      }
      throw new Error(message);
    }
    return response;
  }

  function showError(title, error) {
    const message = error instanceof Error ? error.message : String(error || 'Неизвестная ошибка');
    if (typeof showAppModalMessage === 'function') {
      showAppModalMessage({ title, message, variant: 'danger' });
    } else {
      console.error(title, message);
    }
  }

  function activeFiltersQuery() {
    const query = new URLSearchParams(appliedFilters);
    query.set('page', String(state.page));
    query.set('page_size', String(state.pageSize));
    query.set('sort_by', state.sortBy);
    query.set('sort_dir', state.sortDir);
    if (state.mine) query.set('mine', 'true');
    if (state.projectId) query.set('project_id', state.projectId);
    return query;
  }

  function updateFilterState(message) {
    const draft = new URLSearchParams(filters ? new FormData(filters) : undefined);
    const changed = draft.toString() !== appliedFilters.toString();
    const count = Array.from(appliedFilters.values()).filter(value => value.trim()).length;
    filterButton?.classList.toggle('has-active-filter', count > 0);
    filterButton?.setAttribute('data-ui-tooltip', count ? `Фильтры задач · условий: ${count}` : 'Фильтры задач');
    if (filterStatus) filterStatus.textContent = changed ? 'Есть неприменённые изменения' : message || (count ? `Применено условий: ${count}` : 'Показаны все задачи в выбранной области');
  }

  function renderProjectChips(projects) {
    const list = Array.isArray(projects) ? projects : [];
    if (!list.length) return '<span class="text-muted">—</span>';
    const shown = list.slice(0, 2).map(project => (
      `<span class="tasks-project-chip" data-ui-tooltip="${escapeHtml(project.project_key || '')}">${escapeHtml(project.name || project.project_key || 'Проект')}</span>`
    ));
    if (list.length > 2) shown.push(`<span class="tasks-project-chip tasks-project-chip--more">+${list.length - 2}</span>`);
    return shown.join(' ');
  }

  function renderTagChips(tags) {
    const list = Array.isArray(tags) ? tags : [];
    if (!list.length) return '<span class="text-muted">—</span>';
    const shown = list.slice(0, 3).map(tag => `<span class="tasks-tag-chip">${escapeHtml(tag.name || '')}</span>`);
    if (list.length > 3) shown.push(`<span class="tasks-tag-chip tasks-tag-chip--more">+${list.length - 3}</span>`);
    return shown.join(' ');
  }

  function deadlineState(task) {
    if (!task?.due_at) return { rowClass: '', text: '—', meta: '' };
    const due = new Date(task.due_at).getTime();
    if (!Number.isFinite(due)) return { rowClass: '', text: '—', meta: '' };
    if (isFinalStatus(task.status)) {
      const closed = task.closed_at ? new Date(task.closed_at).getTime() : Date.now();
      const late = Number.isFinite(closed) && closed > due;
      return {
        rowClass: late ? 'overdue' : '',
        text: fmtDateTime(task.due_at),
        meta: late ? `Просрочено на ${humanLeft(-(closed - due)).replace('-', '')}` : 'Завершена в срок',
      };
    }
    const diff = due - Date.now();
    return {
      rowClass: diff < 0 ? 'overdue' : (diff < 86400000 ? 'warn' : ''),
      text: fmtDateTime(task.due_at),
      meta: humanLeft(diff),
    };
  }

  function renderRows(items) {
    tbody.innerHTML = '';
    if (!items.length) {
      const row = document.createElement('tr');
      row.className = 'ops-empty-state-row';
      row.innerHTML = '<td colspan="9" class="text-center text-muted py-4">Задачи не найдены. Измените условия или создайте новую задачу.</td>';
      tbody.appendChild(row);
      return;
    }

    for (const task of items) {
      const deadline = deadlineState(task);
      const row = document.createElement('tr');
      row.className = `tasks-row ${deadline.rowClass}`.trim();
      row.dataset.id = task.id || '';
      row.innerHTML = `
        <td class="tasks-cell-number">${escapeHtml(task.display_no || '')}</td>
        <td class="tasks-cell-title">
          <button class="tasks-title-button" type="button" data-open-task="${escapeHtml(task.id)}">
            ${escapeHtml(task.title || 'Без названия')}
          </button>
        </td>
        <td><div class="tasks-chip-stack">${renderProjectChips(task.projects)}</div></td>
        <td>${employeeLink(task.assignee)}</td>
        <td>
          <div>${window.iguanaUiTime?.renderDateTime?.(task.due_at, { fallback: deadline.text }) || escapeHtml(deadline.text)}</div>
          <div class="small ${deadline.rowClass === 'overdue' ? 'text-danger fw-semibold' : 'text-muted'}">${escapeHtml(deadline.meta)}</div>
        </td>
        <td><div class="tasks-chip-stack">${renderTagChips(task.tags)}</div></td>
        <td><span class="badge task-status-badge" data-task-status="${escapeHtml(task.status || '')}">${escapeHtml(task.status || '—')}</span></td>
        <td class="text-muted small">${window.iguanaUiTime?.renderDateTime?.(task.last_activity_at, { fallback: fmtDateTime(task.last_activity_at) }) || escapeHtml(fmtDateTime(task.last_activity_at))}</td>
        <td class="text-end"><button class="btn btn-sm btn-outline-secondary tasks-row-open" type="button" data-open-task="${escapeHtml(task.id)}" aria-label="Открыть задачу"><i class="bi bi-chevron-right" aria-hidden="true"></i></button></td>
      `;
      tbody.appendChild(row);
    }
    employeeProfiles?.refresh(tbody);
  }

  function renderPagination() {
    if (!pager) return;
    pager.innerHTML = '';
    const totalPages = Math.max(1, Math.ceil(state.total / state.pageSize));
    const append = (page, label, icon, disabled) => {
      const link = document.createElement('button');
      link.type = 'button';
      link.className = 'btn btn-sm btn-outline-secondary ui-icon-button';
      link.setAttribute('aria-label', label); link.dataset.uiTooltip = label;
      link.innerHTML = `<i class="bi bi-${icon}" aria-hidden="true"></i>`;
      link.disabled = disabled || listLoading;
      link.addEventListener('click', () => {
        if (disabled) return;
        state.page = page;
        loadTasks();
      });
      pager.appendChild(link);
    };
    append(Math.max(1, state.page - 1), 'Предыдущая страница', 'chevron-left', state.page <= 1);
    const info = document.createElement('span'); info.className = 'ui-pagination-info';
    info.setAttribute('aria-label', `Страница ${state.page} из ${totalPages}`);
    info.textContent = `${state.page} / ${totalPages}`; pager.appendChild(info);
    append(Math.min(totalPages, state.page + 1), 'Следующая страница', 'chevron-right', state.page >= totalPages);
  }

  function markSort() {
    table.querySelectorAll('th.sortable').forEach(header => {
      const active = header.dataset.sort === state.sortBy;
      const indicator = header.querySelector('.sort-ind');
      if (indicator) indicator.textContent = active ? (state.sortDir === 'asc' ? '↑' : '↓') : '↕';
      if (active) header.setAttribute('aria-sort', state.sortDir === 'asc' ? 'ascending' : 'descending');
      else header.removeAttribute('aria-sort');
    });
  }

  async function loadTasks() {
    const generation = ++listGeneration;
    listLoading = true;
    tbody?.setAttribute('aria-busy', 'true'); renderPagination();
    try {
      const response = await httpJson(`/api/tasks?${activeFiltersQuery().toString()}`);
      const payload = await response.json();
      if (generation !== listGeneration) return false;
      const items = Array.isArray(payload.items) ? payload.items : [];
      state.total = Number(payload.total || 0);
      state.page = Number(payload.page || state.page || 1);
      state.pageSize = Number(payload.page_size || state.pageSize || 20);
      if (pageSizeSel) pageSizeSel.value = String(state.pageSize);
      renderRows(items);
      renderPagination();
      markSort();
      if (totalCounter) totalCounter.textContent = String(state.total);
      if (shownCounter) shownCounter.textContent = String(items.length);
      const info = document.getElementById('paginationInfo');
      if (info) info.textContent = state.total ? `Показано ${(state.page - 1) * state.pageSize + 1}–${(state.page - 1) * state.pageSize + items.length} из ${state.total}` : 'Показано 0 из 0';
      updateFilterState();
      if (summaryEl) {
        const pages = Math.max(1, Math.ceil(Math.max(state.total, 1) / state.pageSize));
        summaryEl.textContent = state.total
          ? `Показано ${items.length} из ${state.total} · Страница ${state.page}/${pages}`
          : 'Нет задач, подходящих под текущий срез.';
      }
      return true;
    } catch (error) {
      if (generation !== listGeneration) return false;
      updateFilterState('Не удалось обновить задачи. Повторите применение.');
      showError('Не удалось загрузить задачи', error);
      return false;
    } finally {
      if (generation === listGeneration) { listLoading = false; tbody?.setAttribute('aria-busy', 'false'); renderPagination(); }
    }
  }

  function updateScopeUi() {
    scopeButtons.forEach(button => {
      const active = button.dataset.taskScope === (state.mine ? 'mine' : 'all');
      button.classList.toggle('active', active);
      button.setAttribute('aria-pressed', active ? 'true' : 'false');
    });
  }

  function populateProjectControls() {
    if (projectScope) {
      const previous = state.projectId;
      projectScope.innerHTML = '<option value="">Все проекты</option>';
      for (const project of state.projects) {
        const option = document.createElement('option');
        option.value = String(project.id);
        option.textContent = `${project.project_key || ''} ${project.name || ''}`.trim();
        projectScope.appendChild(option);
      }
      projectScope.value = previous;
    }
    if (taskProjects) {
      const selected = new Set(Array.from(taskProjects.selectedOptions).map(option => option.value));
      taskProjects.innerHTML = '';
      for (const project of state.projects) {
        const option = document.createElement('option');
        option.value = String(project.id);
        option.selected = selected.has(option.value);
        option.textContent = `${project.project_key || ''} · ${project.name || ''}`.replace(/^ · /, '');
        taskProjects.appendChild(option);
      }
    }
  }

  async function loadProjects() {
    try {
      const response = await httpJson('/api/projects');
      const payload = await response.json();
      state.projects = Array.isArray(payload.items) ? payload.items : [];
      const params = new URLSearchParams(window.location.search);
      const requestedProject = params.get('project');
      if (requestedProject && state.projects.some(project => String(project.id) === requestedProject)) {
        state.projectId = requestedProject;
      }
      populateProjectControls();
    } catch (error) {
      showError('Не удалось загрузить проекты', error);
    }
  }

  function selectedProjectIds() {
    if (!taskProjects) return '';
    return Array.from(taskProjects.selectedOptions).map(option => option.value).filter(Boolean).join(',');
  }

  function setSelectedProjects(projects) {
    const desired = new Set((Array.isArray(projects) ? projects : []).map(project => String(project.id)));
    if (!taskProjects) return;
    Array.from(taskProjects.options).forEach(option => { option.selected = desired.has(option.value); });
  }

  function syncStatus(value) {
    if (!taskForm) return;
    const status = String(value || 'Новая').trim() || 'Новая';
    taskForm.dataset.status = status;
    const select = taskForm.elements.namedItem('status');
    if (select) select.value = status;
  }

  function setEditorMode(editing) {
    if (!taskForm) return;
    const title = taskForm.elements.namedItem('title');
    if (title) title.readOnly = !editing;
    if (taskBody) taskBody.setAttribute('contenteditable', editing ? 'true' : 'false');
    taskForm.classList.toggle('is-editing', editing);
    if (editTaskBtn) {
      editTaskBtn.hidden = !taskId?.value;
      editTaskBtn.innerHTML = editing ? '<i class="bi bi-check2" aria-hidden="true"></i> Готово' : '<i class="bi bi-pencil" aria-hidden="true"></i> Редактировать';
      editTaskBtn.setAttribute('aria-pressed', String(editing));
    }
  }

  function resetCommentPaging(task = {}) {
    commentPageGeneration++;
    commentsMore = task.comments_has_more === true;
    commentsBefore = task.comments_before_id || null;
    commentsLoading = false; commentsError = ''; lastCommentScrollTop = 0;
    stickCommentsToLatest = true;
  }

  function renderComments(items, { scroll = 'bottom' } = {}) {
    if (!comments) return;
    const list = Array.isArray(items) ? items : [];
    currentComments = list;
    const count = document.getElementById('taskCommentsCount');
    if (count) count.textContent = list.length ? String(list.length) + (commentsMore ? '+' : '') : '';
    const oldHeight = comments.scrollHeight, oldTop = comments.scrollTop;
    if (scroll === 'bottom') stickCommentsToLatest = true;
    const hint = commentsLoading ? '<div class="tasks-chat-history-state" role="status">Загрузка предыдущих сообщений…</div>'
      : commentsError ? '<div class="tasks-chat-history-state" role="status">Не удалось загрузить сообщения. <button type="button" class="btn btn-sm btn-link ui-icon-button" data-task-comments-retry aria-label="Повторить" data-ui-tooltip="Повторить"><i class="bi bi-arrow-repeat" aria-hidden="true"></i><span class="visually-hidden">Повторить</span></button></div>'
      : commentsMore ? '<div class="tasks-chat-history-state">Предыдущие сообщения — выше</div>' : '';
    comments.innerHTML = '<div class="tasks-comments-content">' + hint + (list.length ? list.map(item => `
      <article class="tasks-comment" data-comment-id="${escapeHtml(item.id)}">
        <div class="tasks-comment-meta">${employeeLink(item.author)} <time>${escapeHtml(fmtDateTime(item.created_at))}</time>${item.can_edit ? `<button type="button" class="tasks-comment-edit" data-edit-task-comment="${escapeHtml(item.id)}" aria-label="Редактировать комментарий" data-ui-tooltip="Редактировать комментарий"><i class="bi bi-pencil" aria-hidden="true"></i></button>` : ''}</div>
        <div class="tasks-comment-body">${window.TaskAttachments?.compactComment(item.html) ?? item.html ?? ''}</div>
      </article>
    `).join('') : `<div class="text-muted small">${taskId?.value ? 'Комментариев пока нет.' : 'Чат будет доступен после создания задачи.'}</div>`) + '</div>';
    commentResizeObserver?.disconnect();
    if (commentResizeObserver) { commentResizeObserver.observe(comments); commentResizeObserver.observe(comments.firstElementChild); }
    employeeProfiles?.refresh(comments);
    attachments?.update(taskBody?.innerHTML, currentComments);
    requestAnimationFrame(() => {
      if (!comments) return;
      comments.scrollTop = scroll === 'anchor' ? oldTop + comments.scrollHeight - oldHeight : scroll === 'keep' ? oldTop : comments.scrollHeight;
      lastCommentScrollTop = comments.scrollTop;
    });
  }

  async function loadOlderComments() {
    const id = String(taskId?.value || ''), cursor = commentsBefore, generation = commentPageGeneration;
    if (!id || !cursor || !commentsMore || commentsLoading) return;
    commentsLoading = true; commentsError = ''; renderComments(currentComments, { scroll: 'anchor' });
    try {
      const payload = await (await httpJson(`/api/tasks/${encodeURIComponent(id)}/comments?before_id=${encodeURIComponent(cursor)}`)).json();
      if (generation !== commentPageGeneration || String(taskId?.value || '') !== id) return;
      const known = new Set(currentComments.map(item => String(item.id)));
      const older = (Array.isArray(payload.items) ? payload.items : []).filter(item => !known.has(String(item.id)));
      if (payload.hasMore && (!older.length || !payload.beforeId || String(payload.beforeId) === String(cursor))) throw new Error('Некорректная порция сообщений');
      commentsMore = payload.hasMore === true; commentsBefore = payload.beforeId || null;
      commentsLoading = false; renderComments([...older, ...currentComments], { scroll: 'anchor' });
    } catch (error) {
      if (generation !== commentPageGeneration || String(taskId?.value || '') !== id) return;
      commentsLoading = false; commentsError = error.message || 'Ошибка'; renderComments(currentComments, { scroll: 'anchor' });
    }
  }
  comments?.addEventListener('scroll', () => {
    const top = comments.scrollTop, up = top < lastCommentScrollTop;
    if (up && comments.scrollHeight - comments.clientHeight - top > 4) stickCommentsToLatest = false;
    lastCommentScrollTop = top;
    if (up && top <= 64) loadOlderComments();
  }, { passive: true });
  comments?.addEventListener('wheel', event => { if (event.deltaY < 0) { stickCommentsToLatest = false; if (comments.scrollTop <= 64) loadOlderComments(); } }, { passive: true });
  comments?.addEventListener('keydown', event => { if (['ArrowUp', 'PageUp', 'Home'].includes(event.key)) { stickCommentsToLatest = false; if (comments.scrollTop <= 64) loadOlderComments(); } });
  comments?.addEventListener('touchstart', event => { commentTouchY = event.touches[0]?.clientY ?? null; }, { passive: true });
  comments?.addEventListener('touchmove', event => {
    if (commentTouchY != null && event.touches[0]?.clientY - commentTouchY > 20) { stickCommentsToLatest = false; if (comments.scrollTop <= 64) { commentTouchY = null; loadOlderComments(); } }
  }, { passive: true });
  comments?.addEventListener('click', event => { if (event.target.closest('[data-task-comments-retry]')) loadOlderComments(); });
  taskModalEl?.addEventListener('hidden.bs.modal', () => { commentPageGeneration++; });

  async function removeAttachment(item) {
    if (saving || sendingComment || editingComment || deletingAttachment) throw new Error('Дождитесь окончания отправки и завершите редактирование комментария.');
    const id = String(taskId?.value || '');
    deletingAttachment = true;
    if (saveTaskBtn) saveTaskBtn.disabled = true;
    syncCommentMode();
    try {
      const response = await httpJson(`/api/tasks/${encodeURIComponent(id)}/attachments`, {
        method: 'DELETE', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ scope: item.scope, commentId: item.commentId, reference: item.reference }),
      });
      const payload = await response.json();
      if (String(taskId?.value || '') !== id) return;
      if (item.scope === 'body') taskBody.innerHTML = dirty ? window.TaskAttachments.removeSavedReference(taskBody.innerHTML, item.reference) : payload.html;
      else currentComments = currentComments.map(comment => String(comment.id) === String(item.commentId) ? { ...comment, html: payload.html } : comment);
      renderComments(currentComments);
    } finally {
      deletingAttachment = false;
      if (saveTaskBtn) saveTaskBtn.disabled = taskForm?.dataset.canWrite === 'false';
      syncCommentMode();
    }
  }

  function eventText(event) {
    const fieldLabels = { title: 'название', body_html: 'описание', status: 'статус', assignee: 'ответственный', due_at: 'срок', co: 'соисполнители', watchers: 'наблюдатели' };
    const field = event.field_name ? ` · ${fieldLabels[event.field_name] || event.field_name}` : '';
    if (event.event_type === 'FIELD_CHANGED') return `Изменено${field}`;
    if (event.event_type === 'TAG_ADDED') return `Добавлен тег ${event.new_value || ''}`.trim();
    if (event.event_type === 'TAG_REMOVED') return `Удалён тег ${event.old_value || ''}`.trim();
    if (event.event_type === 'PROJECT_ADDED') return `Добавлен проект ${event.new_value || ''}`.trim();
    if (event.event_type === 'PROJECT_REMOVED') return `Удалён проект ${event.old_value || ''}`.trim();
    if (event.event_type === 'COMMENT_ADDED') return 'Добавлен комментарий';
    if (event.event_type === 'BOARD_CARD_MOVED') return 'Карточка перемещена на доске';
    if (event.event_type === 'TASK_CREATED') return 'Задача создана';
    return String(event.event_type || 'Событие');
  }

  function renderEvents(items) {
    if (!taskEvents) return;
    const list = Array.isArray(items) ? items : [];
    taskEvents.innerHTML = list.length ? list.map(event => `
      <div class="tasks-event-row">
        <span class="tasks-event-dot" aria-hidden="true"></span>
        <span class="tasks-event-copy">
          <strong>${escapeHtml(eventText(event))}</strong>
          <span>${event.actor && event.actor !== 'system' ? employeeLink(event.actor) : 'Система'} · ${escapeHtml(fmtDateTime(event.occurred_at))}</span>
        </span>
      </div>
    `).join('') : '<div class="text-muted small">Структурированных событий пока нет.</div>';
    employeeProfiles?.refresh(taskEvents);
  }

  function renderLegacyHistory(items) {
    if (!taskHistory) return;
    const list = Array.isArray(items) ? items : [];
    taskHistory.innerHTML = list.length ? list.map(item => `
      <div class="tasks-history-row"><span>${escapeHtml(fmtDateTime(item.at))}</span>${escapeHtml(item.text || '')}</div>
    `).join('') : '';
    taskHistory.hidden = !list.length || !!taskEvents?.querySelector('.tasks-event-row');
  }

  function updateTaskTime(task) {
    if (createdAt) { createdAt.textContent = fmtDateTime(task?.created_at); createdAt.dataset.value = task?.created_at || ''; }
    if (!timeLeft) return;
    if (!task?.due_at || isFinalStatus(task.status)) {
      timeLeft.textContent = '—';
      return;
    }
    timeLeft.textContent = humanLeft(new Date(task.due_at).getTime() - Date.now());
  }

  function resetTaskForm() {
    resetCommentPaging();
    openGeneration++;
    window.SharedWorkAccess?.openObject('TASK', null);
    taskForm?.reset();
    taskForm?.querySelectorAll('[data-historical-assignee]').forEach(option => option.remove());
    if (taskId) taskId.value = '';
    if (taskBody) taskBody.innerHTML = '';
    if (taskNumber) taskNumber.textContent = 'Новая задача';
    if (commentsBlock) commentsBlock.hidden = false;
    attachments?.reset();
    renderComments([]);
    selectTaskPane('description');
    if (taskEvents) taskEvents.innerHTML = '<div class="text-muted small">События появятся после сохранения.</div>';
    if (taskHistory) taskHistory.innerHTML = '<div class="text-muted small">История появится после сохранения.</div>';
    if (deleteTaskBtn) deleteTaskBtn.hidden = true;
    setSelectedProjects([]);
    syncStatus('Новая');
    updateTaskTime(null);
    setEditorMode(true);
    resetDisclosures(true);
    renderPeople();
    updateExtraSummary();
    dirty = false;
  }

  function resetTaskPaneScroll() {
    taskModalEl?.querySelectorAll('[data-task-pane]').forEach(panel => { panel.scrollTop = 0; });
  }
  function showTaskModal() {
    if (taskModal) { taskModal.show(); requestAnimationFrame(resetTaskPaneScroll); }
  }
  taskModalEl?.addEventListener('shown.bs.modal', () => {
    resetTaskPaneScroll();
    requestAnimationFrame(() => { if (comments) { comments.scrollTop = comments.scrollHeight; lastCommentScrollTop = comments.scrollTop; } });
  });

  function hideTaskModal(force = false) {
    if (!taskModal) return;
    forcedClose = force;
    taskModal.hide();
  }

  async function openTask(id) {
    if (!id) return;
    const generation = ++openGeneration;
    try {
      const response = await httpJson(`/api/tasks/${encodeURIComponent(id)}`);
      const task = await response.json();
      if (generation !== openGeneration) return;
      if (taskId) taskId.value = String(task.id || '');
      if (taskNumber) taskNumber.textContent = task.display_no || `DL_${task.id}`;
      if (taskForm?.elements.namedItem('title')) taskForm.elements.namedItem('title').value = task.title || '';
      if (taskForm?.elements.namedItem('creator')) taskForm.elements.namedItem('creator').value = task.creator || '';
      const assignee = taskForm?.elements.namedItem('assignee');
      if (assignee) {
        assignee.querySelectorAll('[data-historical-assignee]').forEach(option => option.remove());
        if (task.assignee && !Array.from(assignee.options).some(option => option.value === task.assignee)) {
          const option = new Option(employeeProfiles?.get(task.assignee).fullName || task.assignee, task.assignee);
          option.dataset.historicalAssignee = 'true'; assignee.append(option);
        }
        assignee.value = task.assignee || '';
      }
      if (taskForm?.elements.namedItem('co')) taskForm.elements.namedItem('co').value = (task.co || []).join(', ');
      if (taskForm?.elements.namedItem('watchers')) taskForm.elements.namedItem('watchers').value = (task.watchers || []).join(', ');
      if (taskForm?.elements.namedItem('tags')) taskForm.elements.namedItem('tags').value = (task.tags || []).map(tag => tag.name).join(', ');
      if (taskForm?.elements.namedItem('due_at')) taskForm.elements.namedItem('due_at').value = toLocalDateTime(task.due_at);
      if (taskBody) taskBody.innerHTML = task.body_html || '';
      attachments?.reset();
      selectTaskPane('description');
      setSelectedProjects(task.projects || []);
      syncStatus(task.status || 'Новая');
      resetCommentPaging(task);
      renderComments(task.comments || []);
      renderEvents(task.events || []);
      renderLegacyHistory(task.history || []);
      if (commentsBlock) commentsBlock.hidden = false;
      if (deleteTaskBtn) deleteTaskBtn.hidden = false;
      updateTaskTime(task);
      setEditorMode(false);
      resetDisclosures();
      renderPeople();
      updateExtraSummary();
      window.EmployeePicker?.refresh();
      dirty = false;
      showTaskModal();
      window.SharedWorkAccess?.openObject('TASK', String(task.id));
    } catch (error) {
      showError('Не удалось открыть задачу', error);
    }
  }

  function taskDescriptionText() {
    return String(taskBody?.innerText || taskBody?.textContent || '').replace(/\u00a0/g, ' ').trim();
  }

  async function saveTask() {
    if (saving || deletingAttachment || saveTaskBtn?.disabled) return;
    const participants = taskModalEl?.querySelector('.tasks-participant-editor');
    if (!taskForm?.elements.namedItem('assignee')?.value && participants) participants.open = true;
    const invalidField = taskForm?.querySelector(':invalid');
    if (invalidField) selectTaskPane(invalidField.closest('[data-task-pane]')?.dataset.taskPane || 'description');
    if (!taskForm || !taskForm.reportValidity()) return;
    if (!taskDescriptionText()) {
      showError('Не удалось сохранить задачу', new Error('Описание задачи обязательно'));
      selectTaskPane('description');
      taskBody?.focus();
      return;
    }
    const data = new FormData();
    const id = String(taskId?.value || '').trim();
    const tags = String(taskForm.elements.namedItem('tags')?.value || '').trim();
    data.append('id', id);
    data.append('title', String(taskForm.elements.namedItem('title')?.value || '').trim());
    data.append('body_html', taskBody?.innerHTML || '');
    data.append('creator', String(taskForm.elements.namedItem('creator')?.value || '').trim());
    data.append('assignee', String(taskForm.elements.namedItem('assignee')?.value || '').trim());
    data.append('co', String(taskForm.elements.namedItem('co')?.value || '').trim());
    data.append('watchers', String(taskForm.elements.namedItem('watchers')?.value || '').trim());
    data.append('tags', tags);
    data.append('tag', tags);
    data.append('project_ids', selectedProjectIds());
    data.append('due_at', String(taskForm.elements.namedItem('due_at')?.value || '').trim());
    const currentStatus = String(taskForm.elements.namedItem('status')?.value || taskForm.dataset.status || 'Новая').trim() || 'Новая';
    data.append('status', currentStatus);
    attachments?.files('body').forEach(file => data.append('files', file));

    saving = true;
    const saveLabel = saveTaskBtn?.textContent;
    if (saveTaskBtn) { saveTaskBtn.disabled = true; saveTaskBtn.textContent = 'Сохранение…'; }
    try {
      const response = await httpJson('/api/tasks', { method: 'POST', body: data });
      const payload = await response.json();
      if (payload?.ok === false) throw new Error(payload.error || 'Ошибка сохранения');
      attachments?.clear('body');
      if (payload.body_html != null && taskBody) taskBody.innerHTML = payload.body_html;
      if (payload.id && taskId) taskId.value = String(payload.id);
      attachments?.update(taskBody?.innerHTML, currentComments);
      dirty = false;
      if (commentDirty) {
        setEditorMode(false);
        const message = document.getElementById('taskSaveState');
        if (message) message.textContent = 'Задача сохранена';
      } else hideTaskModal(true);
      await loadTasks();
    } catch (error) {
      showError('Не удалось сохранить задачу', error);
    } finally {
      saving = false;
      if (saveTaskBtn) { saveTaskBtn.disabled = taskForm.dataset.canWrite === 'false'; saveTaskBtn.textContent = saveLabel; }
    }
  }

  async function addComment() {
    if (sendingComment || sendCommentBtn?.disabled) return;
    if (dirty) { showError('Сохраните изменения', new Error('Сохраните изменения задачи перед отправкой комментария.')); return; }
    const id = String(taskId?.value || '').trim();
    const html = String(commentEditor?.innerHTML || '').trim();
    const files = attachments?.files('comment') || [];
    const editing = editingComment;
    if (!id || (!editing && !commentEditor?.textContent?.trim() && !commentEditor?.querySelector('img') && !files.length)) return;
    const data = new FormData();
    data.append('html', html);
    files.forEach(file => data.append('files', file));
    sendingComment = true;
    syncCommentMode();
    try {
      const response = editing
        ? await httpJson(`/api/tasks/${encodeURIComponent(id)}/comments/${encodeURIComponent(editing.id)}`, {
            method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ html, expectedHtml: editing.originalHtml }),
          })
        : await httpJson(`/api/tasks/${encodeURIComponent(id)}/comments`, { method: 'POST', body: data });
      const payload = await response.json();
      if (payload?.ok === false) throw new Error(payload.error || 'Не удалось отправить комментарий');
      if (String(taskId?.value || '') !== id) return;
      if (commentEditor) commentEditor.innerHTML = '';
      attachments?.clear('comment');
      commentDirty = false;
      editingComment = null;
      if (payload.item) renderComments(editing ? currentComments.map(item => String(item.id) === String(editing.id) ? payload.item : item) : [...currentComments, payload.item], { scroll: editing ? 'keep' : 'bottom' });
      try {
        const fresh = await (await httpJson(`/api/tasks/${encodeURIComponent(id)}`)).json();
        if (String(taskId?.value || '') === id) { renderEvents(fresh.events || []); renderLegacyHistory(fresh.history || []); }
      } catch (_) { /* The comment was saved; a failed refresh must not prompt a duplicate send. */ }
      commentEditor?.focus();
    } catch (error) {
      showError('Не удалось добавить комментарий', error);
    } finally {
      sendingComment = false;
      syncCommentMode();
    }
  }

  function syncCommentMode() {
    const allowed = taskForm?.dataset.canWrite !== 'false' && !!taskId?.value && !sendingComment && !deletingAttachment;
    const state = document.getElementById('taskCommentEditState');
    if (state) state.hidden = !editingComment;
    if (sendCommentBtn) { sendCommentBtn.disabled = !allowed; sendCommentBtn.textContent = sendingComment ? 'Отправка…' : editingComment ? 'Сохранить' : 'Отправить'; }
    commentEditor?.setAttribute('contenteditable', String(allowed));
    attachments?.setCommentEnabled(allowed && !editingComment);
    for (const id of ['attachCommentFileBtn', 'commentFileInput']) {
      const node = document.getElementById(id); if (node) node.disabled = !allowed || !!editingComment;
    }
    comments?.classList.toggle('is-readonly', taskForm?.dataset.canWrite === 'false');
  }

  comments?.addEventListener('click', event => {
    const button = event.target.closest('[data-edit-task-comment]'); if (!button || sendingComment || taskForm?.dataset.canWrite === 'false') return;
    const item = currentComments.find(item => String(item.id) === button.dataset.editTaskComment);
    if (!item?.can_edit) return;
    if (commentDirty) { showError('Есть черновик комментария', new Error('Сначала отправьте текущий комментарий или отмените его редактирование.')); return; }
    editingComment = { id: item.id, originalHtml: item.html };
    commentEditor.innerHTML = window.TaskAttachments?.editableText(item.html) ?? item.html;
    commentDirty = true;
    syncCommentMode(); commentEditor.focus();
  });
  document.getElementById('cancelTaskCommentEdit')?.addEventListener('click', () => {
    if (sendingComment) return;
    editingComment = null; commentDirty = false; commentEditor.innerHTML = ''; syncCommentMode(); commentEditor.focus();
  });
  commentEditor?.addEventListener('keydown', event => {
    if (event.key === 'Enter' && (event.ctrlKey || event.metaKey) && !event.isComposing
        && !commentEditor.closest('[data-html-editor]')?.querySelector('.tasks-rich-menu:not([hidden])')) {
      event.preventDefault(); addComment();
    }
  });

  async function deleteTask() {
    const id = String(taskId?.value || '').trim();
    if (!id) return;
    const confirmed = typeof showConfirmActionModal === 'function'
      ? await showConfirmActionModal({
          title: 'Удалить задачу',
          message: 'Задача и её комментарии будут удалены. Продолжить?',
          confirmText: 'Удалить',
          confirmVariant: 'danger',
        })
      : (await window.PanelDialogs.confirm('Удалить задачу?'));
    if (!confirmed) return;
    try {
      await httpJson(`/api/tasks/${encodeURIComponent(id)}`, { method: 'DELETE' });
      dirty = false;
      hideTaskModal(true);
      await loadTasks();
    } catch (error) {
      showError('Не удалось удалить задачу', error);
    }
  }

  function openCreateFromDialogContext() {
    let context = null;
    try {
      const params = new URLSearchParams(window.location.search);
      if (params.get('create') === '1' && params.get('ticketId')) {
        context = {
          ticketId: params.get('ticketId'),
          requestNumber: params.get('requestNumber') || '',
          client: params.get('client') || '',
        };
        params.delete('create');
        params.delete('ticketId');
        params.delete('requestNumber');
        params.delete('client');
        const suffix = params.toString();
        window.history.replaceState({}, '', `${window.location.pathname}${suffix ? `?${suffix}` : ''}${window.location.hash}`);
      }
    } catch (_error) {
      // ignore malformed location state
    }
    if (!context) {
      try {
        const raw = localStorage.getItem('iguana:dialogs:create-task');
        if (raw) {
          localStorage.removeItem('iguana:dialogs:create-task');
          context = JSON.parse(raw);
        }
      } catch (_error) {
        // ignore stale client context
      }
    }
    if (!context?.ticketId) return;
    resetTaskForm();
    const requestNumber = String(context.requestNumber || '').trim();
    const displayTitle = requestNumber ? `Обращение №${requestNumber}` : 'Обращение';
    const sourceLabel = requestNumber ? `обращения №${requestNumber}` : 'обращения';
    const title = taskForm?.elements.namedItem('title');
    if (title) title.value = `${displayTitle}${context.client ? `: ${context.client}` : ''}`;
    const tags = taskForm?.elements.namedItem('tags');
    if (tags) tags.value = 'dialog';
    if (taskBody) taskBody.innerHTML = `<p>Создано из ${escapeHtml(sourceLabel)}${context.client ? `, клиент: ${escapeHtml(context.client)}` : ''}.</p>`;
    dirty = true;
    showTaskModal();
  }

  const applyFilterButton = document.getElementById('applyFiltersBtn');
  async function applyTaskFilters() {
    if (applyFilterButton?.disabled) return;
    appliedFilters = new URLSearchParams(filters ? new FormData(filters) : undefined);
    state.page = 1;
    const content = applyFilterButton?.innerHTML;
    if (applyFilterButton) { applyFilterButton.disabled = true; applyFilterButton.setAttribute('aria-busy', 'true'); applyFilterButton.innerHTML = '<span class="spinner-border spinner-border-sm" aria-hidden="true"></span>'; }
    updateFilterState('Применение фильтров…');
    try { if (await loadTasks()) updateFilterState('Фильтры применены'); }
    finally { if (applyFilterButton) { applyFilterButton.innerHTML = content; applyFilterButton.disabled = false; applyFilterButton.removeAttribute('aria-busy'); } }
  }
  applyFilterButton?.addEventListener('click', () => void applyTaskFilters());
  document.getElementById('resetFiltersBtn')?.addEventListener('click', () => { if (!applyFilterButton?.disabled) { filters?.reset(); void applyTaskFilters(); } });
  filters?.addEventListener('submit', event => { event.preventDefault(); void applyTaskFilters(); });
  filters?.addEventListener('input', () => updateFilterState());
  filters?.addEventListener('change', () => updateFilterState());
  filtersPanel?.addEventListener('shown.bs.collapse', () => filters?.querySelector('input')?.focus());

  pageSizeSel?.addEventListener('change', () => {
    state.pageSize = Number.parseInt(pageSizeSel.value, 10) || 20;
    state.page = 1;
    loadTasks();
  });

  projectScope?.addEventListener('change', () => {
    state.projectId = projectScope.value || '';
    state.page = 1;
    const url = new URL(window.location.href);
    if (state.projectId) url.searchParams.set('project', state.projectId);
    else url.searchParams.delete('project');
    window.history.replaceState({}, '', `${url.pathname}${url.search}${url.hash}`);
    loadTasks();
  });

  scopeButtons.forEach(button => button.addEventListener('click', () => {
    state.mine = button.dataset.taskScope === 'mine';
    state.page = 1;
    updateScopeUi();
    loadTasks();
  }));

  table.querySelectorAll('th.sortable').forEach(header => {
    const activate = () => {
      const key = header.dataset.sort;
      if (!key) return;
      if (state.sortBy === key) state.sortDir = state.sortDir === 'asc' ? 'desc' : 'asc';
      else {
        state.sortBy = key;
        state.sortDir = 'asc';
      }
      state.page = 1;
      loadTasks();
    };
    header.addEventListener('click', activate);
    header.addEventListener('keydown', event => {
      if (event.key !== 'Enter' && event.key !== ' ') return;
      event.preventDefault();
      activate();
    });
  });

  document.addEventListener('click', event => {
    const opener = event.target.closest('[data-open-task]');
    if (!opener) return;
    openTask(opener.dataset.openTask);
  });

  document.getElementById('createTaskBtn')?.addEventListener('click', () => {
    resetTaskForm();
    showTaskModal();
  });
  editTaskBtn?.addEventListener('click', () => {
    const editing = !taskForm?.classList.contains('is-editing');
    setEditorMode(editing);
    if (editing) taskForm?.elements.namedItem('title')?.focus();
  });
  saveTaskBtn?.addEventListener('click', saveTask);
  clearTaskProjectsBtn?.addEventListener('click', () => {
    setSelectedProjects([]);
    markDirty();
    updateExtraSummary();
    taskProjects?.focus();
  });
  sendCommentBtn?.addEventListener('click', addComment);
  deleteTaskBtn?.addEventListener('click', deleteTask);

  taskForm?.addEventListener('input', event => {
    if (['taskFileInput', 'commentFileInput'].includes(event.target.id)) return;
    if (event.target.closest('#commentEditor')) { commentDirty = !!editingComment || !!commentEditor?.textContent?.trim() || !!attachments?.files('comment').length; return; }
    if (event.target.closest('[data-html-editor="compact"]')) return;
    if (event.target.closest('[data-work-object], .employee-picker__menu')) return;
    markDirty();
    updateExtraSummary();
  });
  taskForm?.addEventListener('submit', event => event.preventDefault());
  taskForm?.addEventListener('change', event => {
    if (['taskFileInput', 'commentFileInput'].includes(event.target.id)) return;
    if (event.target.closest('[data-html-editor="compact"]')) return;
    if (event.target.closest('[data-work-object]')) return;
    markDirty();
    if (['creator', 'assignee', 'co', 'watchers'].includes(event.target.name)) renderPeople();
    updateExtraSummary();
    if (event.target.name === 'status') syncStatus(event.target.value);
    if (event.target.name === 'due_at' || event.target.name === 'status') updateTaskTime({
      due_at: taskForm.elements.namedItem('due_at').value, status: taskForm.elements.namedItem('status').value,
      created_at: createdAt?.dataset.value,
    });
  });
  window.addEventListener('shared-work:writable', event => {
    if (event.detail.kind !== 'TASK' || !taskForm) return;
    const allowed = event.detail.allowed;
    taskForm.dataset.canWrite = String(allowed);
    taskForm.querySelectorAll('input:not([type="hidden"]), select, textarea').forEach(field => {
      if (!field.closest('[data-work-object]')) field.disabled = !allowed;
    });
    taskBody?.setAttribute('contenteditable', String(allowed && taskForm.classList.contains('is-editing')));
    attachments?.setContext(allowed, !!taskId?.value);
    syncCommentMode();
    window.EmployeePicker?.refresh();
  });

  taskModalEl?.addEventListener('hide.bs.modal', async event => {
    if (forcedClose) {
      forcedClose = false;
      return;
    }
    if (!dirty && !commentDirty) return;
    event.preventDefault();
    const confirm = typeof showConfirmActionModal === 'function'
      ? showConfirmActionModal({
          title: 'Закрыть задачу',
          message: 'Есть несохранённые изменения или черновик комментария. Закрыть без сохранения?',
          confirmText: 'Закрыть',
          confirmVariant: 'warning',
        })
      : Promise.resolve((await window.PanelDialogs.confirm('Закрыть без сохранения?')));
    Promise.resolve(confirm).then(accepted => {
      if (accepted) {
        dirty = false;
        commentDirty = false;
        hideTaskModal(true);
      }
    });
  });

  document.querySelectorAll('[data-task-close]').forEach(button => button.addEventListener('click', event => {
    event.preventDefault();
    if (!taskModal) return;
    if (!dirty && !commentDirty) hideTaskModal(true);
    else taskModalEl?.dispatchEvent(new Event('hide.bs.modal', { cancelable: true }));
  }));

  window.addEventListener('hashchange', () => {
    const match = window.location.hash.match(/^#task=(\d+)$/);
    if (match) openTask(match[1]);
  });

  updateScopeUi();
  selectTaskPane('description');
  Promise.resolve()
    .then(loadProjects)
    .then(loadTasks)
    .then(() => {
      const match = window.location.hash.match(/^#task=(\d+)$/);
      if (match) return openTask(match[1]);
      openCreateFromDialogContext();
      return null;
    });

  window.addEventListener('shared-work:changed', () => Promise.resolve().then(loadProjects).then(loadTasks).catch(error => showError('Не удалось обновить задачи', error)));
  window.addEventListener('shared-work:denied', event => { if (event.detail?.kind === 'TASK') { hideTaskModal(true); loadTasks().catch(error => showError('Не удалось обновить задачи', error)); } });
  window.__tasksPrimaryReady = true;
})();
