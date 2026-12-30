// panel/static/sidebar.js
(function () {
  const SIDEBAR_RUNTIME_FLAG = '__IGUANA_SIDEBAR_RUNTIME_READY__';
  if (window[SIDEBAR_RUNTIME_FLAG] === true) return;
  const sidebar = document.getElementById('app-sidebar');
  if (!sidebar) return;
  window[SIDEBAR_RUNTIME_FLAG] = true;
  const prefApi = window.iguanaUiPreferences || null;

  const collapseToggleBtn = document.getElementById('sidebarCollapseToggle');
  const bellBtn = document.getElementById('bellBtn');
  const bellBadge = document.getElementById('notify-count');
  const root = document.body;
  const mobileToggleBtn = document.getElementById('sidebarMobileToggle');
  const mobileOverlay = document.getElementById('sidebarMobileOverlay');
  const changePasswordBtn = sidebar.querySelector('[data-sidebar-change-password]');
  const sidebarUserAvatar = sidebar.querySelector('[data-sidebar-user-avatar]');
  const sidebarUserAvatarImg = sidebar.querySelector('[data-sidebar-user-avatar-img]');
  const changePasswordModalEl = document.querySelector('[data-sidebar-password-modal]');
  const changePasswordForm = changePasswordModalEl ? changePasswordModalEl.querySelector('[data-change-password-form]') : null;
  const changePasswordError = changePasswordModalEl ? changePasswordModalEl.querySelector('[data-change-password-error]') : null;
  const changePasswordSuccess = changePasswordModalEl ? changePasswordModalEl.querySelector('[data-change-password-success]') : null;
  const changePasswordSpinner = changePasswordModalEl ? changePasswordModalEl.querySelector('[data-change-password-spinner]') : null;
  const changePasswordSubmitText = changePasswordModalEl ? changePasswordModalEl.querySelector('[data-change-password-submit-text]') : null;
  const actionMenu = sidebar.querySelector('[data-sidebar-action-menu]');
  const actionMenuTrigger = sidebar.querySelector('[data-sidebar-action-trigger]');
  const actionMenuList = sidebar.querySelector('#sidebarActionMenu');
  const resizeHandle = sidebar.querySelector('[data-sidebar-resize-handle]');
  let changePasswordModalInstance = null;

  const PREF_KEY_PIN = 'sidebarPinned';
  const PREF_KEY_WIDTH = 'sidebarWidth';
  const PREF_KEY_NAV_SCROLL = 'sidebarNavScrollTop';
  const NOTIFICATIONS_POLL_INTERVAL_MS = 5000;
  const NOTIFICATIONS_POLL_MAX_INTERVAL_MS = 60000;
  const UNBLOCK_POLL_INTERVAL_MS = 30000;
  const PANEL_SSE_URL = '/api/events/stream';
  const PANEL_SSE_STATUS_EVENT = 'panel:sse-status';
  const PANEL_SSE_EVENT_PREFIX = 'panel:sse:';
  const SIDEBAR_WIDTH_DEFAULT = 286;
  const SIDEBAR_WIDTH_MIN = 240;
  const SIDEBAR_WIDTH_MAX = 420;
  const SIDEBAR_WIDTH_KEYBOARD_STEP = 12;
  let expanded = (prefApi ? prefApi.get(PREF_KEY_PIN) : localStorage.getItem(PREF_KEY_PIN)) === '1';
  let sidebarWidth = SIDEBAR_WIDTH_DEFAULT;
  let resizePointerId = null;
  const MOBILE_BREAKPOINT = 991.98;
  let actionMenuOpen = false;
  let panelEventsSource = null;
  let panelSessionProbeAttempted = false;
  let panelEventsReconnectTimer = null;
  let panelEventsConnected = false;
  let notificationsPollTimer = null;
  let notificationCountRequest = null;
  let notificationPollFailureCount = 0;
  let unblockPollTimer = null;

  function parseSsePayload(event) {
    if (!event || typeof event.data !== 'string' || !event.data.trim()) {
      return {};
    }
    try {
      return JSON.parse(event.data);
    } catch (_error) {
      return {};
    }
  }

  function dispatchPanelSseEvent(eventName, detail = {}) {
    window.dispatchEvent(new CustomEvent(`${PANEL_SSE_EVENT_PREFIX}${eventName}`, {
      detail,
    }));
  }

  function dispatchPanelSseStatus(connected) {
    window.dispatchEvent(new CustomEvent(PANEL_SSE_STATUS_EVENT, {
      detail: { connected: connected === true },
    }));
  }

  function stopNotificationPolling() {
    if (notificationsPollTimer) {
      clearTimeout(notificationsPollTimer);
      notificationsPollTimer = null;
    }
    notificationPollFailureCount = 0;
  }

  function stopUnblockPolling() {
    if (unblockPollTimer) {
      clearInterval(unblockPollTimer);
      unblockPollTimer = null;
    }
  }

  function moveModalToBody(modalEl) {
    if (!(modalEl instanceof HTMLElement) || !document.body) return;
    if (modalEl.parentElement === document.body) return;
    document.body.appendChild(modalEl);
  }

  function moveDropdownToBody(dropdownEl) {
    if (!(dropdownEl instanceof HTMLElement) || !document.body) return;
    if (dropdownEl.parentElement === document.body) return;
    document.body.appendChild(dropdownEl);
  }

  function setSidebarAvatarLoaded(loaded) {
    if (!sidebarUserAvatar) return;
    sidebarUserAvatar.classList.toggle('is-loaded', Boolean(loaded));
  }

  function initSidebarUserAvatar() {
    if (!sidebarUserAvatarImg) {
      setSidebarAvatarLoaded(false);
      return;
    }
    const applyStateFromImage = () => {
      setSidebarAvatarLoaded(
        sidebarUserAvatarImg.complete
        && typeof sidebarUserAvatarImg.naturalWidth === 'number'
        && sidebarUserAvatarImg.naturalWidth > 0
      );
    };
    sidebarUserAvatarImg.addEventListener('load', applyStateFromImage);
    sidebarUserAvatarImg.addEventListener('error', () => setSidebarAvatarLoaded(false));
    applyStateFromImage();
  }

  moveModalToBody(changePasswordModalEl);
  initSidebarUserAvatar();

  function getPreference(name, fallback = null) {
    if (prefApi) {
      const value = prefApi.get(name);
      return value == null ? fallback : value;
    }
    try {
      const value = localStorage.getItem(name);
      return value == null ? fallback : value;
    } catch (_error) {
      return fallback;
    }
  }

  function setPreference(name, value, source = 'sidebar') {
    if (prefApi) {
      return prefApi.set(name, value, source);
    }
    try {
      localStorage.setItem(name, value);
      return value;
    } catch (_error) {
      return null;
    }
  }

  function removePreference(name, source = 'sidebar') {
    if (prefApi) {
      prefApi.remove(name, source);
      return;
    }
    try {
      localStorage.removeItem(name);
    } catch (_error) {
      // ignore storage errors
    }
  }

  function isMobileViewport() {
    return window.innerWidth <= MOBILE_BREAKPOINT;
  }

  function setMobileOpen(open) {
    const mobile = isMobileViewport();
    const shouldOpen = mobile && Boolean(open);

    const activeElement =
        document.activeElement instanceof HTMLElement
            ? document.activeElement
            : null;

    const restoreToggleFocus =
        mobile &&
        !shouldOpen &&
        activeElement &&
        sidebar.contains(activeElement);

    root.classList.toggle('sidebar-mobile-open', shouldOpen);

    if (mobileOverlay) {
        mobileOverlay.hidden = !shouldOpen;
    }

    if (mobileToggleBtn) {
        const icon = mobileToggleBtn.querySelector('.icon');

        if (icon) {
            icon.textContent = shouldOpen ? '×' : '☰';
        }

        mobileToggleBtn.setAttribute(
            'aria-label',
            shouldOpen ? 'Закрыть меню' : 'Открыть меню'
        );

        mobileToggleBtn.setAttribute(
            'aria-expanded',
            shouldOpen ? 'true' : 'false'
        );
    }

    const shouldHideSidebar = mobile && !shouldOpen;

    sidebar.toggleAttribute('inert', shouldHideSidebar);

    if (shouldHideSidebar) {
        sidebar.setAttribute('aria-hidden', 'true');
    } else {
        sidebar.removeAttribute('aria-hidden');
    }

    if (restoreToggleFocus && mobileToggleBtn) {
        window.requestAnimationFrame(() => {
            mobileToggleBtn.focus({ preventScroll: true });
        });
    }
}

  // оборачиваем страницу, чтобы не было пустоты справа
  function ensureLayoutWrap() {
    const root = document.body;
    if (!root.classList.contains('with-sidebar')) root.classList.add('with-sidebar');

    const main = document.querySelector('main') || document.getElementById('main');
    if (!main) return;

    let wrap = document.querySelector('.sidebar-layout');
    if (!wrap) {
      wrap = document.createElement('div');
      wrap.className = 'sidebar-layout';
      const parent = main.parentElement || root;
      parent.insertBefore(wrap, main);
    }

    if (sidebar.parentElement !== wrap) {
      wrap.appendChild(sidebar);
    }

    if (main.parentElement !== wrap) {
      wrap.appendChild(main);
    }

    main.classList.add('main-content');
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', ensureLayoutWrap, { once: true });
  } else {
    ensureLayoutWrap();
  }

  function setBodyCollapsedState(collapsed) {
    if (!root) return;
    root.classList.toggle('sidebar-collapsed', Boolean(collapsed));
  }

  function normalizeSidebarWidth(value) {
    const parsed = Number.parseInt(String(value ?? ''), 10);
    if (!Number.isFinite(parsed)) return SIDEBAR_WIDTH_DEFAULT;
    return Math.max(SIDEBAR_WIDTH_MIN, Math.min(SIDEBAR_WIDTH_MAX, parsed));
  }

  function applySidebarWidth(value, options = {}) {
    const nextWidth = normalizeSidebarWidth(value);
    sidebarWidth = nextWidth;
    document.documentElement.style.setProperty('--sidebar-w', `${nextWidth}px`);
    if (resizeHandle) resizeHandle.setAttribute('aria-valuenow', String(nextWidth));
    if (options.persist === true) {
      setPreference(PREF_KEY_WIDTH, String(nextWidth), options.source || 'sidebar-width');
    }
    return nextWidth;
  }

  function syncSidebarControls() {
    const showPageHints = !expanded && !isMobileViewport();
    sidebar.querySelectorAll('.sidebar-nav .nav-link').forEach(link => {
      const name = link.querySelector('.nav-label-main')?.textContent?.trim();
      const description = link.querySelector('.nav-label-sub')?.textContent?.trim();
      if (!name) return;
      link.setAttribute('aria-label', name);
      if (showPageHints) link.dataset.uiTooltip = [name, description].filter(Boolean).join(' — ');
      else delete link.dataset.uiTooltip;
      link.dispatchEvent(new CustomEvent('ui:tooltipchange', { bubbles: true }));
    });
    const desktop = !isMobileViewport();
    if (collapseToggleBtn) {
      const label = expanded ? 'Свернуть боковую панель' : 'Развернуть боковую панель';
      const icon = collapseToggleBtn.querySelector('.sidebar-collapse-toggle__icon');
      collapseToggleBtn.hidden = !desktop;
      collapseToggleBtn.dataset.uiTooltip = label;
      collapseToggleBtn.setAttribute('aria-label', label);
      collapseToggleBtn.setAttribute('aria-expanded', expanded ? 'true' : 'false');
      if (icon) icon.textContent = expanded ? '‹' : '›';
    }
    if (resizeHandle) {
      const enabled = desktop && expanded;
      resizeHandle.hidden = !enabled;
      resizeHandle.tabIndex = enabled ? 0 : -1;
      resizeHandle.setAttribute('aria-disabled', enabled ? 'false' : 'true');
    }
  }

  function applyState() {
    document.documentElement.dataset.sidebarExpanded = expanded ? '1' : '0';
    if (isMobileViewport()) {
      sidebar.classList.remove('pinned', 'collapsed');
      setBodyCollapsedState(false);
      syncSidebarControls();
      return;
    }
    sidebar.classList.toggle('pinned', expanded);
    sidebar.classList.toggle('collapsed', !expanded);
    setBodyCollapsedState(!expanded);
    syncSidebarControls();
  }

  applySidebarWidth(getPreference(PREF_KEY_WIDTH, String(SIDEBAR_WIDTH_DEFAULT)));
  applyState();

  function setActionMenuOpen(open) {
    const nextState = Boolean(open);
    actionMenuOpen = nextState;
    if (actionMenu) {
      actionMenu.classList.toggle('is-open', nextState);
    }
    if (actionMenuTrigger) {
      actionMenuTrigger.setAttribute('aria-expanded', nextState ? 'true' : 'false');
      actionMenuTrigger.dataset.uiTooltip = nextState ? 'Скрыть быстрые действия' : 'Быстрые действия';
    }
    if (actionMenuList) {
      actionMenuList.hidden = !nextState;
    }
  }

  function syncSidebarForViewport() {
    const mobile = isMobileViewport();

    setMobileOpen(
        mobile &&
        root.classList.contains('sidebar-mobile-open')
    );

    if (mobile) {
        setActionMenuOpen(false);
    }

    applyState();
}

  if (mobileToggleBtn) {
    mobileToggleBtn.addEventListener('click', () => {
      setMobileOpen(!root.classList.contains('sidebar-mobile-open'));
    });
  }

  if (mobileOverlay) {
    mobileOverlay.addEventListener('click', () => setMobileOpen(false));
  }

  window.addEventListener('resize', syncSidebarForViewport);
  syncSidebarForViewport();

  const nav = sidebar.querySelector('.sidebar-nav');

  function restoreNavScrollPosition() {
    if (!nav) return;
    const rawValue = getPreference(PREF_KEY_NAV_SCROLL, '0');
    const scrollTop = Number.parseInt(String(rawValue ?? '0'), 10);
    if (Number.isFinite(scrollTop) && scrollTop > 0) nav.scrollTop = scrollTop;
  }

  function persistNavScrollPosition() {
    if (!nav) return;
    setPreference(PREF_KEY_NAV_SCROLL, String(nav.scrollTop || 0), 'sidebar-nav-scroll');
  }

  if (nav) {
    restoreNavScrollPosition();
    nav.addEventListener('scroll', persistNavScrollPosition, { passive: true });
    nav.addEventListener('click', (event) => {
      const link = event.target.closest('.nav-link');
      if (!link) return;
      persistNavScrollPosition();
      if (isMobileViewport()) setMobileOpen(false);
    });
  }
  function togglePasswordMessage(element, message) {
    if (!element) return;
    if (message) {
      element.textContent = message;
      element.classList.remove('d-none');
    } else {
      element.textContent = '';
      element.classList.add('d-none');
    }
  }

  function hasInvalidCredentialCharacters(value) {
      return /[\u0000-\u001F\u007F-\u009F]/.test(value) || Array.from(value).some(character => {
        const point = character.codePointAt(0);
        return point >= 0xD800 && point <= 0xDFFF;
      });
    }

  function credentialPasswordError(value) {
      if (!value || /^\s*$/u.test(value)) return 'Пароль не может быть пустым или состоять только из пробелов.';
      if (hasInvalidCredentialCharacters(value)) return 'Пароль содержит недопустимые управляющие символы или некорректный Unicode. Удалите их.';
      if (Array.from(value).length < 12) return 'Пароль слишком короткий: минимум 12 символов.';
        if (new TextEncoder().encode(value).length > 72) return 'Пароль слишком длинный: максимум 72 байта UTF-8; кириллица и emoji занимают больше одного байта.';
      return '';
    }

  const passwordInputs = changePasswordForm ? Array.from(changePasswordForm.querySelectorAll('input[type="password"]')) : [];

  function sidebarPasswordFeedback(input, message) {
    input.setCustomValidity(message);
    input.classList.toggle('is-invalid', Boolean(message));
    if (message) input.setAttribute('aria-invalid', 'true'); else input.removeAttribute('aria-invalid');
    const feedback = document.getElementById(input.id + 'Error');
    if (feedback) feedback.textContent = message;
  }

  function validateSidebarPassword(input) {
    let message = '';
    if (input.dataset.credentialPasteError) message = 'Вставка содержит недопустимые управляющие символы. Измените поле или вставьте значение без них.';
    else if (input.name === 'new_password') message = credentialPasswordError(input.value);
    else if (input.name === 'confirm_password' && input.value !== changePasswordForm.elements.new_password.value) message = 'Пароли не совпадают. Пробелы тоже учитываются.';
    else if (!input.value) message = input.name === 'current_password' ? 'Укажите текущий пароль.' : 'Повторите пароль.';
    sidebarPasswordFeedback(input, message);
    return !message;
  }

  for (const input of passwordInputs) {
    input.addEventListener('input', () => {
      delete input.dataset.credentialPasteError; validateSidebarPassword(input);
      const confirm = changePasswordForm.elements.confirm_password;
      if (input.name === 'new_password' && confirm.value) validateSidebarPassword(confirm);
    });
    input.addEventListener('paste', event => {
      if (hasInvalidCredentialCharacters(event.clipboardData?.getData('text') || '')) {
        event.preventDefault(); input.dataset.credentialPasteError = 'true'; validateSidebarPassword(input);
      }
    });
  }

  function resetChangePasswordState() {
    for (const input of passwordInputs) { delete input.dataset.credentialPasteError; sidebarPasswordFeedback(input, ''); }
    if (changePasswordForm) {
      changePasswordForm.reset();
    }
    togglePasswordMessage(changePasswordError, '');
    togglePasswordMessage(changePasswordSuccess, '');
    if (changePasswordSpinner) changePasswordSpinner.classList.add('d-none');
    if (changePasswordSubmitText) changePasswordSubmitText.textContent = 'Сменить пароль';
  }

  function ensureChangePasswordModal() {
    if (!changePasswordModalEl || !window.bootstrap) return null;
    if (!changePasswordModalInstance) {
      changePasswordModalInstance = window.bootstrap.Modal.getOrCreateInstance(changePasswordModalEl, {
        backdrop: 'static',
      });
    }
    return changePasswordModalInstance;
  }

  if (changePasswordModalEl) {
    changePasswordModalEl.addEventListener('hidden.bs.modal', () => {
      resetChangePasswordState();
    });
  }

  if (changePasswordBtn) {
    changePasswordBtn.addEventListener('click', (event) => {
      event.preventDefault();
      const modal = ensureChangePasswordModal();
      if (modal) {
        resetChangePasswordState();
        modal.show();
        setActionMenuOpen(false);
      }
    });
  }

  if (changePasswordForm) {
    changePasswordForm.addEventListener('submit', async (event) => {
      event.preventDefault();
      togglePasswordMessage(changePasswordError, '');
      togglePasswordMessage(changePasswordSuccess, '');

      const formData = new FormData(changePasswordForm);
      const currentPassword = (formData.get('current_password') || '').toString();
      const newPassword = (formData.get('new_password') || '').toString();
      const confirmPassword = (formData.get('confirm_password') || '').toString();

      if (!passwordInputs.every(validateSidebarPassword)) {
        togglePasswordMessage(changePasswordError, 'Проверьте пароль и подтверждение: подсказка показана под полем.');
        return;
      }
      if (!currentPassword) {
        togglePasswordMessage(changePasswordError, 'Укажите текущий пароль.');
        return;
      }
      if (!newPassword) {
        togglePasswordMessage(changePasswordError, 'Новый пароль не может быть пустым.');
        return;
      }
      if (newPassword !== confirmPassword) {
        togglePasswordMessage(changePasswordError, 'Новый пароль и подтверждение не совпадают.');
        return;
      }

      if (changePasswordSpinner) changePasswordSpinner.classList.remove('d-none');
      if (changePasswordSubmitText) changePasswordSubmitText.textContent = 'Сохранение...';

      try {
        const response = await fetch('/profile/password', {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            current_password: currentPassword,
            new_password: newPassword,
            confirm_password: confirmPassword,
          }),
        });
        const payload = await response.json().catch(() => ({}));
        if (!response.ok || !payload.success) {
          const message = payload && payload.error ? payload.error : 'Не удалось изменить пароль.';
          togglePasswordMessage(changePasswordError, message);
          return;
        }
        togglePasswordMessage(changePasswordSuccess, payload.message || 'Пароль успешно обновлён.');
        if (changePasswordSpinner) changePasswordSpinner.classList.add('d-none');
        if (changePasswordSubmitText) changePasswordSubmitText.textContent = 'Готово';
        const modal = ensureChangePasswordModal();
        if (modal) {
          setTimeout(() => {
            modal.hide();
          }, 1400);
        }
      } catch (error) {
        togglePasswordMessage(changePasswordError, 'Ошибка соединения. Попробуйте позже.');
      } finally {
        if (changePasswordSpinner) changePasswordSpinner.classList.add('d-none');
        if (changePasswordSubmitText && changePasswordSubmitText.textContent !== 'Готово') {
          changePasswordSubmitText.textContent = 'Сменить пароль';
        }
      }
    });
  }

  if (actionMenuTrigger) {
    actionMenuTrigger.addEventListener('click', (event) => {
      event.preventDefault();
      event.stopPropagation();
      setActionMenuOpen(!actionMenuOpen);
    });
  }

  if (actionMenuList) {
    actionMenuList.addEventListener('click', (event) => {
      const actionItem = event.target.closest('.sidebar-action-item');
      if (!actionItem) return;
      setActionMenuOpen(false);
    });
  }

  document.addEventListener('click', (event) => {
    if (!actionMenuOpen || !actionMenu) return;
    if (actionMenu.contains(event.target)) return;
    setActionMenuOpen(false);
  });

  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Escape' || !actionMenuOpen) {
        return;
    }

    event.preventDefault();

    setActionMenuOpen(false);

    if (actionMenuTrigger) {
        window.requestAnimationFrame(() => {
            actionMenuTrigger.focus({ preventScroll: true });
        });
    }
});

  if (collapseToggleBtn) {
    collapseToggleBtn.addEventListener('click', () => {
      expanded = !expanded;
      setPreference(PREF_KEY_PIN, expanded ? '1' : '0', 'sidebar-collapse-toggle');
      applyState();
    });
  }

  function beginSidebarResize(event) {
    if (!resizeHandle || isMobileViewport() || !expanded || event.button !== 0) return;
    resizePointerId = event.pointerId;
    root.classList.add('sidebar-resizing');
    try { resizeHandle.setPointerCapture(event.pointerId); } catch (_error) { }
    event.preventDefault();
  }

  function moveSidebarResize(event) {
    if (resizePointerId == null || event.pointerId !== resizePointerId) return;
    applySidebarWidth(event.clientX);
  }

  function endSidebarResize(event, persist) {
    if (resizePointerId == null || event.pointerId !== resizePointerId) return;
    try {
      if (resizeHandle && resizeHandle.hasPointerCapture(event.pointerId)) {
        resizeHandle.releasePointerCapture(event.pointerId);
      }
    } catch (_error) { }
    resizePointerId = null;
    root.classList.remove('sidebar-resizing');
    if (persist) applySidebarWidth(sidebarWidth, { persist: true, source: 'sidebar-width-drag' });
  }

  if (resizeHandle) {
    resizeHandle.addEventListener('pointerdown', beginSidebarResize);
    resizeHandle.addEventListener('pointermove', moveSidebarResize);
    resizeHandle.addEventListener('pointerup', (event) => endSidebarResize(event, true));
    resizeHandle.addEventListener('pointercancel', (event) => endSidebarResize(event, false));
    resizeHandle.addEventListener('keydown', (event) => {
      if (isMobileViewport() || !expanded) return;
      let nextWidth = null;
      if (event.key === 'ArrowLeft') nextWidth = sidebarWidth - SIDEBAR_WIDTH_KEYBOARD_STEP;
      if (event.key === 'ArrowRight') nextWidth = sidebarWidth + SIDEBAR_WIDTH_KEYBOARD_STEP;
      if (event.key === 'Home') nextWidth = SIDEBAR_WIDTH_DEFAULT;
      if (nextWidth == null) return;
      event.preventDefault();
      applySidebarWidth(nextWidth, { persist: true, source: 'sidebar-width-keyboard' });
    });
  }

  document.addEventListener('ui-preference:change', (event) => {
    const detail = event && event.detail ? event.detail : {};
    if (detail.name === PREF_KEY_PIN) {
      expanded = detail.value === '1';
      applyState();
      return;
    }
    if (detail.name === PREF_KEY_WIDTH) {
      applySidebarWidth(detail.value);
      return;
    }

  });

  const bellWrapper = document.getElementById('notify-bell-wrapper');
  const bellDropdown = document.getElementById('notify-dropdown');
  let notificationsOpen = false;
  let notificationPositionFrame = 0;
  let toastEl = null;
  let toastTimer = null;
  let lastUnreadCount = 0;
  let hasInitialUnread = false;
  const csrfToken = document.querySelector('meta[name="_csrf"]')?.getAttribute('content') || '';
  const csrfHeaderName = document.querySelector('meta[name="_csrf_header"]')?.getAttribute('content') || 'X-CSRF-TOKEN';
  const NOTIFICATION_EMPTY_LABEL = '\u041d\u043e\u0432\u044b\u0445 \u0443\u0432\u0435\u0434\u043e\u043c\u043b\u0435\u043d\u0438\u0439 \u043d\u0435\u0442';
  const NOTIFICATION_LOADING_LABEL = '\u0417\u0430\u0433\u0440\u0443\u0437\u043a\u0430...';
  const NOTIFICATION_LOAD_ERROR_LABEL = '\u041d\u0435 \u0443\u0434\u0430\u043b\u043e\u0441\u044c \u0437\u0430\u0433\u0440\u0443\u0437\u0438\u0442\u044c \u0443\u0432\u0435\u0434\u043e\u043c\u043b\u0435\u043d\u0438\u044f';
  const NOTIFICATION_UNREAD_LABEL = '\u041d\u0435\u043f\u0440\u043e\u0447\u0438\u0442\u0430\u043d\u043d\u044b\u0435';
  const NOTIFICATION_READ_LABEL = '\u041f\u0440\u043e\u0447\u0438\u0442\u0430\u043d\u043d\u044b\u0435';
  const NOTIFICATION_ITEM_FALLBACK = '\u0423\u0432\u0435\u0434\u043e\u043c\u043b\u0435\u043d\u0438\u0435';
  const NOTIFICATION_TOAST_ONE = '\u041d\u043e\u0432\u043e\u0435 \u043e\u043f\u043e\u0432\u0435\u0449\u0435\u043d\u0438\u0435';
  const NOTIFICATION_TOAST_MANY_PREFIX = '\u041d\u043e\u0432\u044b\u0445 \u043e\u043f\u043e\u0432\u0435\u0449\u0435\u043d\u0438\u0439: ';
  const NOTIFICATION_READ_ALL_LABEL = '\u041f\u0440\u043e\u0447\u0438\u0442\u0430\u0442\u044c \u0432\u0441\u0435';
  const NOTIFICATION_VISIBLE_READ_DELAY_MS = 2000;
  const NOTIFICATION_VISIBLE_READ_THRESHOLD = 0.6;
  const NOTIFICATION_PAGE_SIZE = 10;
  const NOTIFICATION_LOAD_MORE_THRESHOLD_PX = 48;
  let notificationItems = [];
  let notificationNextCursor = null;
  let notificationHasMore = false;
  let notificationPageLoading = false;
  let notificationListGeneration = 0;
  let notificationReloadQueued = false;
  let notificationRetryAfter = 0;
  let notificationListFailures = 0;
  let notificationSnapshot = null;
  let notificationSnapshotInstance = null;
  let notificationSnapshotSequence = 0;
  let notificationListReloadTimer = 0;
  let notificationVisibilityObserver = null;
  const notificationVisibleReadTimers = new Map();
  const notificationVisibleReadPending = new Set();

  moveDropdownToBody(bellDropdown);

  function positionNotificationsDropdown() {
    if (!bellBtn || !bellDropdown || bellDropdown.hidden) return;
    const viewportWidth = window.innerWidth || document.documentElement.clientWidth || 0;
    const viewportHeight = window.innerHeight || document.documentElement.clientHeight || 0;
    const margin = 16;
    const preferredWidth = Math.max(180, Math.min(360, viewportWidth - margin * 2));
    const triggerRect = bellBtn.getBoundingClientRect();
    const left = Math.max(
      margin,
      Math.min(triggerRect.right - preferredWidth, viewportWidth - preferredWidth - margin)
    );
    const top = Math.min(triggerRect.bottom + 10, Math.max(margin, viewportHeight - 220));
    const maxHeight = Math.max(0, viewportHeight - top - margin);
    bellDropdown.style.left = `${Math.round(left)}px`;
    bellDropdown.style.top = `${Math.round(top)}px`;
    bellDropdown.style.width = `${Math.round(preferredWidth)}px`;
    bellDropdown.style.maxHeight = `${Math.round(maxHeight)}px`;
    bellDropdown.style.right = 'auto';
  }

  function requestNotificationsDropdownPosition() {
    if (!notificationsOpen || !bellBtn || !bellDropdown || bellDropdown.hidden) {
      if (notificationPositionFrame) {
        window.cancelAnimationFrame(notificationPositionFrame);
        notificationPositionFrame = 0;
      }
      return;
    }
    if (notificationPositionFrame) {
      window.cancelAnimationFrame(notificationPositionFrame);
    }
    notificationPositionFrame = window.requestAnimationFrame(() => {
      notificationPositionFrame = 0;
      positionNotificationsDropdown();
    });
  }

  const HTML_ESCAPE_RE = /[&<>"']/g;
  const HTML_ESCAPE_MAP = {
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;',
  };

  function escapeHtml(value) {
    if (typeof value !== 'string') return '';
    return value.replace(HTML_ESCAPE_RE, (char) => HTML_ESCAPE_MAP[char] || char);
  }

  const NOTIFICATION_SOURCES = Object.freeze({
    dialogs: { label: 'Диалоги', icon: 'bi-chat-dots', color: 'primary' },
    incidents: { label: 'Инциденты', icon: 'bi-exclamation-triangle', color: 'danger' },
    tasks: { label: 'Задачи', icon: 'bi-check2-square', color: 'info' },
    projects: { label: 'Проекты', icon: 'bi-kanban', color: 'success' },
    monitoring: { label: 'Мониторинг', icon: 'bi-activity', color: 'warning' },
    knowledge: { label: 'База знаний', icon: 'bi-book', color: 'secondary' },
    settings: { label: 'Настройки', icon: 'bi-gear', color: 'secondary' },
    system: { label: 'Система', icon: 'bi-bell', color: 'secondary' },
  });

  function notificationSource(item) {
    const source = typeof item?.source === 'string' ? item.source : '';
    if (Object.hasOwn(NOTIFICATION_SOURCES, source)) return source;
    const url = typeof item?.url === 'string' ? item.url : '';
    const section = /^\/(dialogs|incidents|tasks|projects|analytics|monitoring|knowledge-base|knowledge|settings)(?:[/?#]|$)/.exec(url)?.[1];
    if (section === 'analytics') return 'monitoring';
    if (section === 'knowledge-base') return 'knowledge';
    return section || 'system';
  }

  function renderNotificationSource(item) {
    const source = notificationSource(item);
    const display = NOTIFICATION_SOURCES[source];
    return `<div class="mb-1" data-notification-source="${source}"><span class="badge rounded-pill text-bg-${display.color}"><i class="bi ${display.icon} me-1" aria-hidden="true"></i>${display.label}</span></div>`;
  }

  function normalizeNotificationItem(item) {
    if (!item || typeof item !== 'object') return null;
    const numericId = Number(item.id);
    const id = Number.isFinite(numericId) ? numericId : item.id;
    return {
      id,
      text: typeof item.text === 'string' ? item.text : '',
      source: notificationSource(item),
      url: typeof item.url === 'string' ? item.url : '',
      created_at: item.created_at || item.createdAt || '',
      is_read: item.is_read === true || item.is_read === 1 || item.read === true || item.read === 1,
    };
  }

  function normalizeNotificationPayload(data) {
    if (Array.isArray(data)) {
      const normalizedItems = data.map(normalizeNotificationItem).filter(Boolean);
      return {
        unread: normalizedItems.filter((item) => !item.is_read),
        read: normalizedItems.filter((item) => item.is_read),
      };
    }

    const container = data && typeof data === 'object'
      ? (typeof data.items === 'object' && data.items !== null ? data.items : data)
      : {};

    const unread = Array.isArray(container.unread)
      ? container.unread.map(normalizeNotificationItem).filter(Boolean)
      : [];
    const read = Array.isArray(container.read)
      ? container.read.map(normalizeNotificationItem).filter(Boolean)
      : [];

    return { unread, read };
  }

  function normalizeNotificationPage(data) {
    if (data && typeof data === 'object' && Array.isArray(data.items)) {
      return {
        items: data.items.map(normalizeNotificationItem).filter(Boolean),
        nextCursor: typeof data.nextCursor === 'string' && data.nextCursor ? data.nextCursor : null,
        hasMore: data.hasMore === true,
      };
    }
    const payload = normalizeNotificationPayload(data);
    return {
      items: combineNotificationItems(payload.unread, payload.read),
      nextCursor: null,
      hasMore: false,
    };
  }

  function mergeNotificationItems(primaryItems, secondaryItems) {
    const merged = new Map();
    [primaryItems, secondaryItems].forEach((items) => {
      (Array.isArray(items) ? items : []).forEach((item) => {
        if (!item) return;
        const key = String(item.id ?? '');
        if (!key || merged.has(key)) return;
        merged.set(key, item);
      });
    });
    return combineNotificationItems(Array.from(merged.values()), []);
  }

  function resetNotificationPageState() {
    notificationItems = [];
    notificationNextCursor = null;
    notificationHasMore = false;
  }

  function formatNotificationTime(value) {
    if (!value) return '';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return '';
    return date.toLocaleString('ru-RU');
  }

  function navigateNotification(url) {
    if (!url) return;
    const trimmed = url.trim();
    if (!trimmed) return;
    try {
      const absolute = new URL(trimmed, window.location.origin);
      const sameOrigin = absolute.origin === window.location.origin;
      if (sameOrigin && absolute.pathname === '/dialogs' && absolute.searchParams.has('ticketId')) {
        const ticketId = absolute.searchParams.get('ticketId');
        if (!ticketId || !ticketId.trim()) return;
        const dialogsTarget = `/dialogs?ticketId=${encodeURIComponent(ticketId)}`;
        const onDialogsPage = window.location.pathname === '/' || window.location.pathname === '/dialogs' || window.location.pathname.startsWith('/dialogs/');
        if (onDialogsPage && typeof window.openDialogDetailsByTicketId === 'function') {
          if (window.history?.pushState) {
            window.history.pushState({ ticketId }, '', dialogsTarget);
          }
          window.openDialogDetailsByTicketId(ticketId);
          return;
        }
        window.location.href = dialogsTarget;
        return;
      }
      const hash = absolute.hash || '';
      if (hash.startsWith('#open=ticket:')) {
        const ticketId = hash.slice('#open=ticket:'.length);
        const dialogsTarget = `/dialogs?ticketId=${encodeURIComponent(ticketId)}`;
        const onDialogsPage = window.location.pathname === '/' || window.location.pathname === '/dialogs' || window.location.pathname.startsWith('/dialogs/');
        if (onDialogsPage && typeof window.openDialogDetailsByTicketId === 'function') {
          if (window.history?.pushState) {
            window.history.pushState({ ticketId }, '', dialogsTarget);
          }
          window.openDialogDetailsByTicketId(ticketId);
        } else {
          window.location.href = dialogsTarget;
        }
        return;
      }
      if (sameOrigin) {
        window.location.href = `${absolute.pathname}${absolute.search}${hash}`;
      } else {
        window.open(absolute.href, '_blank', 'noopener');
      }
    } catch (error) {
      window.location.href = trimmed;
    }
  }

  function showNotificationToast(message) {
    if (!message) return;
    if (!toastEl) {
      toastEl = document.createElement('div');
      toastEl.className = 'notify-toast';
      toastEl.setAttribute('role', 'status');
      toastEl.setAttribute('aria-live', 'polite');
      document.body.appendChild(toastEl);
    }
    toastEl.textContent = message;
    toastEl.classList.add('show');
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      if (toastEl) {
        toastEl.classList.remove('show');
      }
    }, 3000);
  }

  function setBellCount(value) {
    if (!bellBadge) return;
    if (value > 0) {
      bellBadge.hidden = false;
      bellBadge.textContent = String(value);
    } else {
      bellBadge.hidden = true;
    }
  }

  function clearNotificationListReloadTimer() {
    if (!notificationListReloadTimer) return;
    window.clearTimeout(notificationListReloadTimer);
    notificationListReloadTimer = 0;
  }

  function clearNotificationVisibleReadTimers() {
    notificationVisibleReadTimers.forEach((timerId) => {
      window.clearTimeout(timerId);
    });
    notificationVisibleReadTimers.clear();
  }

  function disconnectNotificationVisibilityObserver() {
    if (!notificationVisibilityObserver) return;
    notificationVisibilityObserver.disconnect();
    notificationVisibilityObserver = null;
  }

  function resetNotificationVisibilityTracking() {
    clearNotificationVisibleReadTimers();
    disconnectNotificationVisibilityObserver();
  }

  function decrementUnreadCount(value = 1) {
    const nextCount = Math.max(0, Number(lastUnreadCount || 0) - Math.max(0, Number(value) || 0));
    lastUnreadCount = nextCount;
    setBellCount(nextCount);
    hasInitialUnread = true;
  }

  function renderNotificationToolbar(unreadCount) {
    if (!unreadCount) {
      return '';
    }
    return `
      <div class="notif-toolbar">
        <div class="notif-toolbar-title">Оповещения</div>
        <button type="button" class="notif-read-all-btn" data-notifications-read-all>
          ${NOTIFICATION_READ_ALL_LABEL}
        </button>
      </div>
    `;
  }

  function isNotificationItemVisibleInDropdown(itemEl) {
    if (!(itemEl instanceof HTMLElement) || !(bellDropdown instanceof HTMLElement) || bellDropdown.hidden) {
      return false;
    }
    const dropdownRect = bellDropdown.getBoundingClientRect();
    const itemRect = itemEl.getBoundingClientRect();
    const visibleHeight = Math.min(itemRect.bottom, dropdownRect.bottom) - Math.max(itemRect.top, dropdownRect.top);
    if (visibleHeight <= 0) {
      return false;
    }
    const visibleRatio = visibleHeight / Math.max(1, Math.min(itemRect.height || 0, dropdownRect.height || 0) || 1);
    return visibleRatio >= NOTIFICATION_VISIBLE_READ_THRESHOLD;
  }

  function cancelVisibleNotificationRead(itemEl) {
    const notificationId = itemEl?.dataset?.id;
    if (!notificationId || !notificationVisibleReadTimers.has(notificationId)) {
      return;
    }
    window.clearTimeout(notificationVisibleReadTimers.get(notificationId));
    notificationVisibleReadTimers.delete(notificationId);
  }

  function scheduleNotificationListReload() {
    if (!notificationsOpen) {
      return;
    }
    if (notificationListReloadTimer) {
      return;
    }
    notificationListReloadTimer = window.setTimeout(async () => {
      notificationListReloadTimer = 0;
      if (!notificationsOpen) {
        return;
      }
      await loadNotificationsSafe({ preserveLoaded: notificationItems.length > 0 });
    }, Math.max(180, notificationRetryAfter - Date.now()));
  }

  function applyNotificationReadState(itemEl, options = {}) {
    if (!(itemEl instanceof HTMLElement)) return;
    const wasUnread = itemEl.classList.contains('notif-item-unread');
    itemEl.classList.remove('notif-item-unread');
    itemEl.classList.add('notif-item-read');
    itemEl.dataset.read = 'true';
    const notificationId = String(itemEl.dataset.id || '');
    if (notificationId) {
      notificationItems = notificationItems.map((item) =>
        String(item?.id ?? '') === notificationId ? { ...item, is_read: true } : item
      );
    }
    cancelVisibleNotificationRead(itemEl);
    if (wasUnread && options.decrementCount !== false) {
      decrementUnreadCount(1);
    }
    updateNotificationToolbarState();
  }

  function scheduleVisibleNotificationRead(itemEl) {
    if (!(itemEl instanceof HTMLElement) || !notificationsOpen || !itemEl.classList.contains('notif-item-unread')) {
      return;
    }
    const notificationId = itemEl.dataset.id;
    if (!notificationId || notificationVisibleReadTimers.has(notificationId) || notificationVisibleReadPending.has(notificationId)) {
      return;
    }
    const timerId = window.setTimeout(async () => {
      notificationVisibleReadTimers.delete(notificationId);
      if (!notificationsOpen || !itemEl.classList.contains('notif-item-unread') || !isNotificationItemVisibleInDropdown(itemEl)) {
        return;
      }
      notificationVisibleReadPending.add(notificationId);
      try {
        const marked = await markNotificationAsRead(notificationId);
        if (marked) {
          applyNotificationReadState(itemEl);
          requestNotificationsDropdownPosition();
        }
      } catch (_error) {
        // ignore read marker errors
      } finally {
        notificationVisibleReadPending.delete(notificationId);
      }
    }, NOTIFICATION_VISIBLE_READ_DELAY_MS);
    notificationVisibleReadTimers.set(notificationId, timerId);
  }

  function initNotificationVisibilityTracking() {
    resetNotificationVisibilityTracking();
    if (!(bellDropdown instanceof HTMLElement) || bellDropdown.hidden || !notificationsOpen) {
      return;
    }
    const unreadItems = Array.from(bellDropdown.querySelectorAll('.notif-item-unread[data-id]'));
    if (!unreadItems.length) {
      return;
    }
    if (typeof IntersectionObserver !== 'function') {
      unreadItems.forEach((itemEl) => {
        if (isNotificationItemVisibleInDropdown(itemEl)) {
          scheduleVisibleNotificationRead(itemEl);
        }
      });
      return;
    }
    notificationVisibilityObserver = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        const itemEl = entry.target instanceof HTMLElement ? entry.target : null;
        if (!itemEl) {
          return;
        }
        if (entry.isIntersecting && entry.intersectionRatio >= NOTIFICATION_VISIBLE_READ_THRESHOLD) {
          scheduleVisibleNotificationRead(itemEl);
        } else {
          cancelVisibleNotificationRead(itemEl);
        }
      });
    }, {
      root: bellDropdown,
      threshold: [NOTIFICATION_VISIBLE_READ_THRESHOLD],
    });
    unreadItems.forEach((itemEl) => {
      notificationVisibilityObserver.observe(itemEl);
      if (isNotificationItemVisibleInDropdown(itemEl)) {
        scheduleVisibleNotificationRead(itemEl);
      }
    });
  }

  function renderNotifications(unreadItems, readItems) {
    if (!bellDropdown) return;
    const unread = Array.isArray(unreadItems) ? unreadItems.filter(Boolean) : [];
    const read = Array.isArray(readItems) ? readItems.filter(Boolean) : [];

    if (!unread.length && !read.length) {
      bellDropdown.innerHTML = '<div class="notif-item text-muted">Новых уведомлений нет</div>';
      return;
    }
    const renderSection = (items, title, unreadFlag) => {
      if (!items.length) return '';
      const sectionTitle = `<div class="notif-section-title">${escapeHtml(title)}</div>`;
      const markup = items.map((item) => {
        const text = escapeHtml(item.text || 'Уведомление');
        const url = (item.url || '').trim();
        const dateStr = formatNotificationTime(item.created_at);
        const linkStart = url ? `<a class="stretched-link" data-notification-link href="${escapeHtml(url)}" rel="noopener">` : '';
        const linkEnd = url ? '</a>' : '';
        const classes = ['notif-item', 'position-relative', unreadFlag ? 'notif-item-unread' : 'notif-item-read'];
        return `
          <div class="${classes.join(' ')}" data-id="${item.id ?? ''}">
            ${linkStart}<div class="notif-text">${text}</div>${linkEnd}
            ${dateStr ? `<div class="notif-time">${escapeHtml(dateStr)}</div>` : ''}
          </div>
        `;
      }).join('');
      return sectionTitle + markup;
    };

    const parts = [];
    parts.push(renderSection(unread, 'Непрочитанные', true));
    parts.push(renderSection(read, 'Прочитанные', false));
    bellDropdown.innerHTML = parts.filter(Boolean).join('');
  }

  async function loadNotifications() {
    return loadNotificationsSafe({ preserveLoaded: notificationItems.length > 0 });
  }

  function renderNotificationsSafe(unreadItems, readItems) {
    if (!bellDropdown) return;
    const unread = Array.isArray(unreadItems) ? unreadItems.filter(Boolean) : [];
    const read = Array.isArray(readItems) ? readItems.filter(Boolean) : [];

    if (!unread.length && !read.length) {
      bellDropdown.innerHTML = `<div class="notif-item text-muted">${NOTIFICATION_EMPTY_LABEL}</div>`;
      return;
    }

    const renderSection = (items, title, unreadFlag) => {
      if (!items.length) return '';
      const sectionTitle = `<div class="notif-section-title">${escapeHtml(title)}</div>`;
      const markup = items.map((item) => {
        const text = escapeHtml(item.text || NOTIFICATION_ITEM_FALLBACK);
        const url = (item.url || '').trim();
        const dateStr = formatNotificationTime(item.created_at);
        const linkStart = url ? `<a class="stretched-link" data-notification-link href="${escapeHtml(url)}" rel="noopener">` : '';
        const linkEnd = url ? '</a>' : '';
        const classes = ['notif-item', 'position-relative', unreadFlag ? 'notif-item-unread' : 'notif-item-read'];
        return `
          <div class="${classes.join(' ')}" data-id="${item.id ?? ''}">
            ${linkStart}<div class="notif-text">${text}</div>${linkEnd}
            ${dateStr ? `<div class="notif-time">${escapeHtml(dateStr)}</div>` : ''}
          </div>
        `;
      }).join('');
      return sectionTitle + markup;
    };

    const parts = [];
    parts.push(renderNotificationToolbar(unread.length));
    parts.push(renderSection(unread, NOTIFICATION_UNREAD_LABEL, true));
    parts.push(renderSection(read, NOTIFICATION_READ_LABEL, false));
    bellDropdown.innerHTML = parts.filter(Boolean).join('');
  }

  function renderNotificationToolbar(unreadCount) {
    const hasUnread = Number(unreadCount || 0) > 0;
    return `
      <div class="notif-toolbar">
        <div class="notif-toolbar-title">Оповещения</div>
        ${hasUnread
          ? `<button type="button" class="notif-read-all-btn" data-notifications-read-all>
              ${NOTIFICATION_READ_ALL_LABEL}
            </button>`
          : '<span class="notif-toolbar-spacer" aria-hidden="true"></span>'}
      </div>
    `;
  }

  function notificationTimestamp(value) {
    if (!value) return Number.NEGATIVE_INFINITY;
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? Number.NEGATIVE_INFINITY : date.getTime();
  }

  function combineNotificationItems(unreadItems, readItems) {
    const unread = Array.isArray(unreadItems) ? unreadItems.filter(Boolean) : [];
    const read = Array.isArray(readItems) ? readItems.filter(Boolean) : [];
    return unread.concat(read)
      .map((item, index) => ({ item, index }))
      .sort((left, right) => {
        const timeDiff = notificationTimestamp(right.item.created_at) - notificationTimestamp(left.item.created_at);
        if (timeDiff !== 0) {
          return timeDiff;
        }
        const leftId = Number(left.item.id);
        const rightId = Number(right.item.id);
        if (Number.isFinite(leftId) && Number.isFinite(rightId) && rightId !== leftId) {
          return rightId - leftId;
        }
        return left.index - right.index;
      })
      .map((entry) => entry.item);
  }

  function renderNotificationItems(items, emptyLabel = NOTIFICATION_EMPTY_LABEL) {
    if (!items.length) {
      return `<div class="notif-item text-muted">${emptyLabel}</div>`;
    }
    const unreadCount = items.reduce((count, item) => count + (item?.is_read ? 0 : 1), 0);
    const markup = items.map((item) => {
      const text = escapeHtml(item.text || NOTIFICATION_ITEM_FALLBACK);
      const url = (item.url || '').trim();
      const dateStr = formatNotificationTime(item.created_at);
      const linkStart = url ? `<a class="stretched-link" data-notification-link href="${escapeHtml(url)}" rel="noopener">` : '';
      const linkEnd = url ? '</a>' : '';
      const classes = ['notif-item', 'position-relative', item.is_read ? 'notif-item-read' : 'notif-item-unread'];
      return `
        <div class="${classes.join(' ')}" data-id="${item.id ?? ''}" data-read="${item.is_read ? 'true' : 'false'}">
          ${renderNotificationSource(item)}
          ${linkStart}<div class="notif-text">${text}</div>${linkEnd}
          ${dateStr ? `<div class="notif-time">${escapeHtml(dateStr)}</div>` : ''}
        </div>
      `;
    }).join('');
    return `${renderNotificationToolbar(unreadCount)}${markup}`;
  }

  function renderNotifications(unreadItems, readItems) {
    if (!bellDropdown) return;
    bellDropdown.innerHTML = renderNotificationItems(
      combineNotificationItems(unreadItems, readItems),
      'Новых уведомлений нет'
    );
  }

  function renderNotificationsSafe(unreadItems, readItems) {
    if (!bellDropdown) return;
    bellDropdown.innerHTML = renderNotificationItems(combineNotificationItems(unreadItems, readItems));
  }

  function renderNotificationToolbarContent(unreadCount) {
    const hasUnread = Number(unreadCount || 0) > 0;
    return `<div class="notif-toolbar-title">Оповещения</div>${hasUnread
      ? `<button type="button" class="notif-read-all-btn" data-notifications-read-all>
          ${NOTIFICATION_READ_ALL_LABEL}
        </button>`
      : '<span class="notif-toolbar-spacer" aria-hidden="true"></span>'}`;
  }

  function renderNotificationToolbar(unreadCount) {
    return `
      <div class="notif-toolbar">
        ${renderNotificationToolbarContent(unreadCount)}
      </div>
    `;
  }

  function renderNotificationItems(items, emptyLabel = NOTIFICATION_EMPTY_LABEL, toolbarUnreadCount = null) {
    if (!items.length) {
      return `${renderNotificationToolbar(toolbarUnreadCount == null ? 0 : toolbarUnreadCount)}<div class="notif-item text-muted">${emptyLabel}</div>`;
    }
    const loadedUnreadCount = items.reduce((count, item) => count + (item?.is_read ? 0 : 1), 0);
    const effectiveUnreadCount = toolbarUnreadCount == null
      ? loadedUnreadCount
      : Math.max(0, Number(toolbarUnreadCount) || 0);
    const markup = items.map((item) => {
      const text = escapeHtml(item.text || NOTIFICATION_ITEM_FALLBACK);
      const url = (item.url || '').trim();
      const dateStr = formatNotificationTime(item.created_at);
      const linkStart = url ? `<a class="stretched-link" data-notification-link href="${escapeHtml(url)}" rel="noopener">` : '';
      const linkEnd = url ? '</a>' : '';
      const classes = ['notif-item', 'position-relative', item.is_read ? 'notif-item-read' : 'notif-item-unread'];
      return `
        <div class="${classes.join(' ')}" data-id="${item.id ?? ''}" data-read="${item.is_read ? 'true' : 'false'}">
          ${renderNotificationSource(item)}
          ${linkStart}<div class="notif-text">${text}</div>${linkEnd}
          ${dateStr ? `<div class="notif-time">${escapeHtml(dateStr)}</div>` : ''}
        </div>
      `;
    }).join('');
    return `${renderNotificationToolbar(effectiveUnreadCount)}${markup}`;
  }

  function renderLoadedNotifications() {
    if (!bellDropdown) return;
    const toolbarUnreadCount = hasInitialUnread ? lastUnreadCount : null;
    bellDropdown.innerHTML = renderNotificationItems(notificationItems, NOTIFICATION_EMPTY_LABEL, toolbarUnreadCount);
  }

  function countRenderedUnreadNotifications() {
    if (!bellDropdown) return 0;
    return bellDropdown.querySelectorAll('.notif-item-unread[data-id]').length;
  }

  function updateNotificationToolbarState(unreadCount = null) {
    if (!bellDropdown) return;
    const toolbar = bellDropdown.querySelector('.notif-toolbar');
    if (!toolbar) return;
    const nextUnreadCount = unreadCount == null
      ? countRenderedUnreadNotifications()
      : Math.max(0, Number(unreadCount) || 0);
    toolbar.innerHTML = renderNotificationToolbarContent(nextUnreadCount);
  }

  function syncRenderedNotificationStates(items) {
    if (!bellDropdown) return false;
    const renderedItems = Array.from(bellDropdown.querySelectorAll('.notif-item[data-id]'));
    const normalizedItems = Array.isArray(items) ? items.filter(Boolean) : [];
    if (!renderedItems.length || renderedItems.length !== normalizedItems.length) {
      return false;
    }
    for (let index = 0; index < renderedItems.length; index += 1) {
      const renderedId = String(renderedItems[index].dataset.id || '');
      const nextId = String(normalizedItems[index]?.id ?? '');
      if (!renderedId || renderedId !== nextId) {
        return false;
      }
    }
    normalizedItems.forEach((item, index) => {
      const itemEl = renderedItems[index];
      if (!itemEl) return;
      itemEl.dataset.read = item.is_read ? 'true' : 'false';
      itemEl.classList.toggle('notif-item-unread', !item.is_read);
      itemEl.classList.toggle('notif-item-read', item.is_read);
    });
    updateNotificationToolbarState(normalizedItems.reduce((count, item) => count + (item?.is_read ? 0 : 1), 0));
    requestNotificationsDropdownPosition();
    return true;
  }

  async function fetchNotificationPage(cursor = null) {
    const params = new URLSearchParams();
    params.set('limit', String(NOTIFICATION_PAGE_SIZE));
    if (cursor) params.set('cursor', cursor);
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), 15000);
    try {
      const response = await fetch(`/api/notifications?${params.toString()}`, {
        credentials: 'same-origin', signal: controller.signal,
        headers: { Accept: 'application/json' },
      });
      if (!response.ok) throw new Error('Failed to load notifications');
      return normalizeNotificationPage(await response.json());
    } finally { window.clearTimeout(timeout); }
  }

  function applyNotificationCount(newCount) {
    const previousCount = lastUnreadCount;
    newCount = Math.max(0, Number(newCount) || 0);
    setBellCount(newCount);
    if (hasInitialUnread && newCount > previousCount) {
      const diff = newCount - previousCount;
      showNotificationToast(diff === 1 ? NOTIFICATION_TOAST_ONE : `${NOTIFICATION_TOAST_MANY_PREFIX}${diff}`);
    }
    lastUnreadCount = newCount; hasInitialUnread = true;
    window.dispatchEvent(new CustomEvent('iguana:notification-count', {
      detail: { count: newCount, initialized: true, previousCount },
    }));
    if (notificationsOpen) updateNotificationToolbarState(newCount);
    return previousCount;
  }

  function applyNotificationSnapshot(detail) {
    if (!detail || typeof detail.instance !== 'string' || !Number.isSafeInteger(detail.sequence)) return;
    if (notificationSnapshotInstance === detail.instance && detail.sequence <= notificationSnapshotSequence) return;
    notificationSnapshotInstance = detail.instance; notificationSnapshotSequence = detail.sequence;
    const page = normalizeNotificationPage(detail.page);
    notificationSnapshot = { page, at: Date.now() };
    notificationListGeneration += 1; // Old HTTP responses may not overwrite newer pushed state.
    notificationReloadQueued = false;
    window.dispatchEvent(new CustomEvent('iguana:notification-snapshot', { detail: { items: page.items } }));
    applyNotificationCount(detail.unread);
    if (!notificationsOpen) return;
    const previousScrollTop = bellDropdown.scrollTop;
    const hadItems = notificationItems.length > 0;
    notificationItems = mergeNotificationItems(page.items, notificationItems);
    if (!hadItems) { notificationNextCursor = page.nextCursor; notificationHasMore = page.hasMore; }
    renderLoadedNotifications();
    bellDropdown.scrollTop = previousScrollTop;
    initNotificationVisibilityTracking();
  }

  async function loadNotificationsSafe(options = {}) {
    if (!bellDropdown) return;
    bellDropdown.hidden = false; notificationsOpen = true;
    if (bellBtn) bellBtn.setAttribute('aria-expanded', 'true');
    positionNotificationsDropdown();
    if (notificationSnapshot && Date.now() - notificationSnapshot.at < 30000) {
      const page = notificationSnapshot.page;
      notificationItems = options.preserveLoaded ? mergeNotificationItems(page.items, notificationItems) : page.items;
      if (!options.preserveLoaded) { notificationNextCursor = page.nextCursor; notificationHasMore = page.hasMore; }
      renderLoadedNotifications(); initNotificationVisibilityTracking(); return;
    }
    if (notificationPageLoading) { notificationReloadQueued = true; return; }
    if (Date.now() < notificationRetryAfter) { scheduleNotificationListReload(); return; }
    const generation = notificationListGeneration;
    const preserveLoaded = options.preserveLoaded === true && notificationItems.length > 0;
    const previousItems = notificationItems;
    const previousNextCursor = notificationNextCursor;
    const previousHasMore = notificationHasMore;
    const previousScrollTop = preserveLoaded ? bellDropdown.scrollTop : 0;
    resetNotificationVisibilityTracking();
    if (!preserveLoaded) resetNotificationPageState();
    bellDropdown.hidden = false;
    if (!preserveLoaded) {
      bellDropdown.innerHTML = `<div class="notif-item text-muted">${NOTIFICATION_LOADING_LABEL}</div>`;
    }
    notificationsOpen = true;
    notificationPageLoading = true;
    if (bellBtn) bellBtn.setAttribute('aria-expanded', 'true');
    requestNotificationsDropdownPosition();
    try {
      const page = await fetchNotificationPage();
      if (!notificationsOpen || generation !== notificationListGeneration) return;
      notificationListFailures = 0; notificationRetryAfter = 0;
      notificationItems = preserveLoaded
        ? mergeNotificationItems(page.items, previousItems)
        : page.items;
      if (preserveLoaded) {
        notificationNextCursor = previousNextCursor;
        notificationHasMore = previousHasMore;
      } else {
        notificationNextCursor = page.nextCursor;
        notificationHasMore = page.hasMore;
      }
      renderLoadedNotifications();
      if (preserveLoaded) bellDropdown.scrollTop = previousScrollTop;
      initNotificationVisibilityTracking();
      requestNotificationsDropdownPosition();
    } catch (_error) {
      if (generation !== notificationListGeneration) return;
      notificationListFailures = Math.min(4, notificationListFailures + 1);
      notificationRetryAfter = Date.now() + Math.min(30000, 1000 * (2 ** notificationListFailures));
      if (!preserveLoaded) {
        bellDropdown.innerHTML = `<div class="notif-item text-danger">${NOTIFICATION_LOAD_ERROR_LABEL}</div>`;
        requestNotificationsDropdownPosition();
      }
    } finally {
      notificationPageLoading = false;
      if (notificationReloadQueued && notificationsOpen) {
        notificationReloadQueued = false; scheduleNotificationListReload();
      }
    }
  }

  async function loadMoreNotificationsSafe() {
    if (!bellDropdown || !notificationsOpen || notificationPageLoading || !notificationHasMore || !notificationNextCursor) {
      return;
    }
    const cursor = notificationNextCursor;
    if (Date.now() < notificationRetryAfter) return;
    const generation = notificationListGeneration;
    const previousScrollTop = bellDropdown.scrollTop;
    notificationPageLoading = true;
    try {
      const page = await fetchNotificationPage(cursor);
      if (!notificationsOpen || generation !== notificationListGeneration || cursor !== notificationNextCursor) return;
      notificationListFailures = 0; notificationRetryAfter = 0;
      notificationItems = mergeNotificationItems(notificationItems, page.items);
      notificationNextCursor = page.nextCursor;
      notificationHasMore = page.hasMore;
      renderLoadedNotifications();
      bellDropdown.scrollTop = previousScrollTop;
      initNotificationVisibilityTracking();
      requestNotificationsDropdownPosition();
    } catch (_error) {
      // keep the already loaded page set and allow another scroll retry
      notificationListFailures = Math.min(4, notificationListFailures + 1);
      notificationRetryAfter = Date.now() + Math.min(30000, 1000 * (2 ** notificationListFailures));
    } finally {
      notificationPageLoading = false;
      if (notificationReloadQueued && notificationsOpen) {
        notificationReloadQueued = false; scheduleNotificationListReload();
      }
    }
  }

  async function markNotificationAsRead(notificationId) {
    if (!notificationId) return false;
    const headers = {};
    if (csrfToken) {
      headers[csrfHeaderName] = csrfToken;
    }
    const response = await fetch(`/api/notifications/${notificationId}/read`, {
      method: 'POST',
      credentials: 'same-origin',
      headers,
      keepalive: true,
    });
    return response.ok;
  }

  async function markAllNotificationsAsRead() {
    const headers = {};
    if (csrfToken) {
      headers[csrfHeaderName] = csrfToken;
    }
    const response = await fetch('/api/notifications/read-all', {
      method: 'POST',
      credentials: 'same-origin',
      headers,
      keepalive: true,
    });
    if (!response.ok) {
      return null;
    }
    return response.json().catch(() => null);
  }

  if (bellDropdown) {
    bellDropdown.addEventListener('scroll', () => {
      if (!notificationsOpen || notificationPageLoading || !notificationHasMore) return;
      const remaining = bellDropdown.scrollHeight - bellDropdown.scrollTop - bellDropdown.clientHeight;
      if (remaining <= NOTIFICATION_LOAD_MORE_THRESHOLD_PX) {
        void loadMoreNotificationsSafe();
      }
    });
    bellDropdown.addEventListener('click', async (event) => {
      const readAllButton = event.target.closest('[data-notifications-read-all]');
      if (readAllButton) {
        event.preventDefault();
        if (readAllButton.disabled) {
          return;
        }
        readAllButton.disabled = true;
        try {
          const result = await markAllNotificationsAsRead();
          if (result && result.success) {
            resetNotificationVisibilityTracking();
            Array.from(bellDropdown.querySelectorAll('.notif-item-unread[data-id]')).forEach((itemEl) => {
              applyNotificationReadState(itemEl, { decrementCount: false });
            });
            lastUnreadCount = 0;
            setBellCount(0);
            updateNotificationToolbarState(0);
            requestNotificationsDropdownPosition();
            return;
          }
        } catch (_error) {
          // ignore bulk read errors
        }
        readAllButton.disabled = false;
        return;
      }
      const link = event.target.closest('a[data-notification-link]');
      if (!link) return;
      if (event.defaultPrevented) return;
      if (event.metaKey || event.ctrlKey || event.shiftKey || event.button === 1) {
        return;
      }
      event.preventDefault();
      const itemEl = link.closest('.notif-item');
      const notificationId = itemEl?.dataset?.id;
      if (notificationId) {
        try {
          const marked = await markNotificationAsRead(notificationId);
          if (marked) {
            applyNotificationReadState(itemEl);
          }
        } catch (_error) {
          // ignore read marker errors
        }
      }
      const href = link.getAttribute('href') || '';
      closeNotifications();
      navigateNotification(href);
    });
  }

  function closeNotifications() {
    if (!bellDropdown) return;
    clearNotificationListReloadTimer();
    resetNotificationVisibilityTracking();
    bellDropdown.hidden = true;
    notificationsOpen = false;
    notificationListGeneration += 1;
    notificationReloadQueued = false;
    resetNotificationPageState();
    if (bellBtn) bellBtn.setAttribute('aria-expanded', 'false');
    if (notificationPositionFrame) {
      window.cancelAnimationFrame(notificationPositionFrame);
      notificationPositionFrame = 0;
    }
  }

  async function updateNotificationCountSafe() {
    if (notificationCountRequest) return notificationCountRequest;
    const snapshotSequence = notificationSnapshotSequence;
    const snapshotInstance = notificationSnapshotInstance;
    notificationCountRequest = (async () => {
      try {
        const response = await fetch('/api/notifications/unread_count', {
          credentials: 'same-origin',
          headers: { Accept: 'application/json' },
        });
        if (!response.ok) return false;
        const data = await response.json();
        if (snapshotSequence !== notificationSnapshotSequence || snapshotInstance !== notificationSnapshotInstance) return true;
        const newCount = Number(data.unread ?? data.count ?? 0);
        const previousCount = applyNotificationCount(newCount);
        if (notificationsOpen && newCount > previousCount) {
          await loadNotificationsSafe({ preserveLoaded: notificationItems.length > 0 });
        } else if (notificationsOpen) {
          updateNotificationToolbarState(newCount);
        }
        return true;
      } catch (_error) {
        return false;
      } finally {
        notificationCountRequest = null;
      }
    })();
    return notificationCountRequest;
  }

  function requestNotificationRefresh() {
    if (panelEventsConnected && notificationSnapshot) return Promise.resolve(true);
    return updateNotificationCountSafe();
  }

  function startNotificationPolling() {
    if (panelEventsConnected || notificationsPollTimer) {
      return;
    }
    const poll = async () => {
      notificationsPollTimer = null;
      const succeeded = await updateNotificationCountSafe();
      notificationPollFailureCount = succeeded ? 0 : Math.min(notificationPollFailureCount + 1, 4);
      if (panelEventsConnected) return;
      const delay = Math.min(
        NOTIFICATIONS_POLL_INTERVAL_MS * (2 ** notificationPollFailureCount),
        NOTIFICATIONS_POLL_MAX_INTERVAL_MS,
      );
      notificationsPollTimer = window.setTimeout(poll, delay);
    };
    notificationsPollTimer = window.setTimeout(poll, NOTIFICATIONS_POLL_INTERVAL_MS);
  }

  if (bellBtn) {
    bellBtn.addEventListener('click', async (event) => {
      event.preventDefault();
      if (notificationsOpen) {
        closeNotifications();
      } else {
        await loadNotificationsSafe({ preserveLoaded: notificationItems.length > 0 });
      }
    });
  }

  document.addEventListener('click', (event) => {
    if (!notificationsOpen) return;
    if (bellWrapper && bellWrapper.contains(event.target)) return;
    if (bellDropdown && bellDropdown.contains(event.target)) return;
    closeNotifications();
  });

  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Escape' || event.defaultPrevented) {
        return;
    }

    if (notificationsOpen) {
        event.preventDefault();

        closeNotifications();

        if (bellBtn) {
            window.requestAnimationFrame(() => {
                bellBtn.focus({ preventScroll: true });
            });
        }

        return;
    }

    if (root.classList.contains('sidebar-mobile-open')) {
        event.preventDefault();
        setMobileOpen(false);
    }
});

  updateNotificationCountSafe();
  startNotificationPolling();
  window.refreshSidebarNotifications = requestNotificationRefresh;
  window.addEventListener('iguana:notifications-refresh', requestNotificationRefresh);
  window.addEventListener('focus', requestNotificationRefresh);
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') {
      requestNotificationRefresh();
    }
  });
  window.addEventListener('resize', requestNotificationsDropdownPosition);
  window.addEventListener('scroll', (event) => {
    if (event.target !== bellDropdown) requestNotificationsDropdownPosition();
  }, true);

  const unblockBadge = document.querySelector('[data-unblock-count]');

  function setUnblockCount(value) {
    if (!unblockBadge) return;
    const count = Number(value || 0);
    if (count > 0) {
      unblockBadge.hidden = false;
      unblockBadge.textContent = String(count);
    } else {
      unblockBadge.hidden = true;
      unblockBadge.textContent = '0';
    }
    window.dispatchEvent(new CustomEvent('iguana:unblock-count', {
      detail: { count },
    }));
  }

  async function updateUnblockRequestCount() {
    if (!unblockBadge) return;
    try {
      const response = await fetch('/api/unblock-requests/summary');
      if (!response.ok) return;
      const payload = await response.json();
      setUnblockCount(payload.count || 0);
    } catch (error) {
      /* ignore */
    }
  }

  function startUnblockPolling() {
    if (panelEventsConnected || unblockPollTimer || !unblockBadge) {
      return;
    }
    unblockPollTimer = setInterval(updateUnblockRequestCount, UNBLOCK_POLL_INTERVAL_MS);
  }

  updateUnblockRequestCount();
  startUnblockPolling();

  const botMiniIndicatorsEl = sidebar.querySelector('[data-sidebar-bot-mini-indicators]');
  const MAX_SIDEBAR_BOT_DOTS = 8;

  function normalizeSidebarChannelName(channel) {
    if (!channel || typeof channel !== 'object') return 'Бот';
    const name = channel.channel_name || channel.channelName || channel.name;
    if (typeof name === 'string' && name.trim()) {
      return name.trim();
    }
    const channelId = channel.id ?? channel.channel_id ?? '';
    return channelId ? `Бот #${channelId}` : 'Бот';
  }

  function createSidebarBotDot(statusCode, title) {
    const dot = document.createElement('span');
    dot.className = 'sidebar-bot-mini-dot';
    if (statusCode === 'running') {
      dot.classList.add('sidebar-bot-mini-dot--running');
    } else if (statusCode === 'stopped') {
      dot.classList.add('sidebar-bot-mini-dot--stopped');
    } else if (statusCode === 'inactive') {
      dot.classList.add('sidebar-bot-mini-dot--inactive');
    } else {
      dot.classList.add('sidebar-bot-mini-dot--error');
    }
    dot.dataset.uiTooltip = title || '';
    return dot;
  }

  function renderSidebarBotMiniIndicators(items, overflowCount) {
    if (!botMiniIndicatorsEl) return;
    botMiniIndicatorsEl.innerHTML = '';
    if (!Array.isArray(items) || !items.length) {
      botMiniIndicatorsEl.hidden = true;
      return;
    }
    items.forEach((item) => {
      botMiniIndicatorsEl.appendChild(createSidebarBotDot(item.code, item.title));
    });
    if (overflowCount > 0) {
      const more = document.createElement('span');
      more.className = 'sidebar-bot-mini-more';
      more.textContent = `+${overflowCount}`;
      more.dataset.uiTooltip = `Ещё ботов: ${overflowCount}`;
      botMiniIndicatorsEl.appendChild(more);
    }
    botMiniIndicatorsEl.hidden = false;
  }

  let botMiniRefresh = null, botMiniAgain = false, botMiniTimer = null, botMiniFailures = 0;
  function scheduleSidebarBotRefresh(delay) {
    if (!botMiniIndicatorsEl) return;
    if (botMiniTimer) window.clearTimeout(botMiniTimer);
    botMiniTimer = window.setTimeout(() => { botMiniTimer = null; void refreshSidebarBotMiniIndicators(); }, delay);
  }
  async function refreshSidebarBotMiniIndicators() {
    if (!botMiniIndicatorsEl) return;
    if (document.visibilityState === 'hidden') { scheduleSidebarBotRefresh(30000); return; }
    if (botMiniRefresh) { botMiniAgain = true; return botMiniRefresh; }
    if (botMiniTimer) { window.clearTimeout(botMiniTimer); botMiniTimer = null; }
    botMiniRefresh = (async () => {
      try {
        const response = await fetch('/api/bots/sidebar-status', { credentials: 'same-origin', cache: 'no-store', signal: AbortSignal.timeout(15000) });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        const payload = await response.json();
        if (!Array.isArray(payload?.items) || payload.items.length > MAX_SIDEBAR_BOT_DOTS
            || !Number.isSafeInteger(payload.overflowCount) || payload.overflowCount < 0) throw new Error('Invalid bot snapshot');
        const statuses = payload.items.map(channel => {
          const name = normalizeSidebarChannelName(channel);
          const status = String(channel.status || '').trim().toLowerCase();
          const code = ['running', 'stopped', 'inactive'].includes(status) ? status : 'error';
          const label = { running: 'процесс запущен', stopped: 'процесс остановлен', inactive: 'канал выключен' }[code]
            || (status === 'status_unavailable' ? 'ошибка проверки' : channel.status || 'неизвестный статус');
          return { code, title: `${name}: ${label}` };
        });
        renderSidebarBotMiniIndicators(statuses, payload.overflowCount);
        botMiniFailures = 0;
      } catch (_error) {
        botMiniFailures = Math.min(3, botMiniFailures + 1);
        renderSidebarBotMiniIndicators([], 0);
      }
    })();
    try { await botMiniRefresh; }
    finally {
      botMiniRefresh = null;
      if (botMiniAgain) { botMiniAgain = false; scheduleSidebarBotRefresh(100); }
      else scheduleSidebarBotRefresh(Math.min(120000, 30000 * (2 ** botMiniFailures)));
    }
  }

  function setPanelEventsConnected(connected) {
    const nextState = connected === true;
    if (panelEventsConnected === nextState) {
      return;
    }
    panelEventsConnected = nextState;
    if (panelEventsConnected) {
      stopNotificationPolling();
      stopUnblockPolling();
    } else {
      startNotificationPolling();
      startUnblockPolling();
    }
    dispatchPanelSseStatus(panelEventsConnected);
  }

  function schedulePanelEventsReconnect() {
    if (panelEventsReconnectTimer) {
      return;
    }
    panelEventsReconnectTimer = window.setTimeout(() => {
      panelEventsReconnectTimer = null;
      connectPanelEvents();
    }, 3000);
  }

  function connectPanelEvents() {
    if (panelEventsSource || typeof window.EventSource !== 'function') {
      return;
    }
    try {
      const source = new window.EventSource(PANEL_SSE_URL);
      panelEventsSource = source;
      source.addEventListener('session_revoked', () => {
        source.close();
        window.location.assign('/login?sessionExpired');
      });
      source.addEventListener('open', () => {
        setPanelEventsConnected(true);
      });
      source.addEventListener('connected', (event) => {
        notificationSnapshot = null;
        notificationSnapshotInstance = null; notificationSnapshotSequence = 0;
        panelSessionProbeAttempted = false;
        setPanelEventsConnected(true);
        dispatchPanelSseEvent('connected', parseSsePayload(event));
      });
      source.addEventListener('notifications_changed', (event) => {
        const detail = parseSsePayload(event);
        setPanelEventsConnected(true);
        if (detail?.snapshotExpected !== true) requestNotificationRefresh();
        dispatchPanelSseEvent('notifications_changed', detail);
      });
      source.addEventListener('notifications_snapshot', (event) => {
        setPanelEventsConnected(true);
        applyNotificationSnapshot(parseSsePayload(event));
      });
      source.addEventListener('notifications_refresh_required', () => {
        notificationSnapshot = null;
        void updateNotificationCountSafe();
        if (notificationsOpen) scheduleNotificationListReload();
      });
      source.addEventListener('sidebar_unblock_changed', (event) => {
        const detail = parseSsePayload(event);
        setPanelEventsConnected(true);
        void updateUnblockRequestCount();
        dispatchPanelSseEvent('sidebar_unblock_changed', detail);
      });
      source.addEventListener('attention_changed', (event) => {
        dispatchPanelSseEvent('attention_changed', parseSsePayload(event));
      });
      source.addEventListener('sidebar_bots_changed', (event) => {
        const detail = parseSsePayload(event);
        setPanelEventsConnected(true);
        void refreshSidebarBotMiniIndicators();
        dispatchPanelSseEvent('sidebar_bots_changed', detail);
      });
      source.addEventListener('dialogs_changed', (event) => {
        setPanelEventsConnected(true);
        dispatchPanelSseEvent('dialogs_changed', parseSsePayload(event));
      });
      source.addEventListener('dialog_internal_changed', (event) => {
        setPanelEventsConnected(true);
        dispatchPanelSseEvent('dialog_internal_changed', parseSsePayload(event));
      });
      source.addEventListener('dialog_history_changed', (event) => {
        setPanelEventsConnected(true);
        dispatchPanelSseEvent('dialog_history_changed', parseSsePayload(event));
      });
      source.addEventListener('ping', () => {
        setPanelEventsConnected(true);
        dispatchPanelSseEvent('ping', {});
      });
      source.onerror = () => {
        setPanelEventsConnected(false);
        if (!panelSessionProbeAttempted) {
          panelSessionProbeAttempted = true;
          fetch('/api/auth/ping', { credentials: 'same-origin', headers: { Accept: 'application/json' } })
            .then(response => { if (response.status === 401) { source.close(); window.location.assign('/login?sessionExpired'); } })
            .catch(() => { /* A network failure is not proof of session loss. */ });
        }
        if (source.readyState === window.EventSource.CLOSED) {
          panelEventsSource = null;
          try {
            source.close();
          } catch (_error) {
            // ignore close errors
          }
          schedulePanelEventsReconnect();
        }
      };
    } catch (_error) {
      setPanelEventsConnected(false);
      schedulePanelEventsReconnect();
    }
  }

  refreshSidebarBotMiniIndicators();
  document.addEventListener('visibilitychange', () => { if (document.visibilityState !== 'hidden') void refreshSidebarBotMiniIndicators(); });
  connectPanelEvents();
})();

// Авто-активация пункта меню по текущему пути
(function markActiveNav(){
  const path = location.pathname.replace(/\/+$/, '');     // без хвостового слеша
  const nav = document.querySelector('.sidebar .sidebar-nav');
  let activeLink = null;
  document.querySelectorAll('.sidebar .nav-link[href]').forEach(a=>{
    const href = (a.getAttribute('href') || '').replace(/\/+$/, '');
    if (!href) return;
    // точное совпадение или «раздел» (например, /tickets и /tickets/123)
    if (path === href || (href && path.startsWith(href + '/'))) {
      a.classList.add('active');
      if (!activeLink) {
        activeLink = a;
      }
    }
  });
  if (!nav || !activeLink) return;
  requestAnimationFrame(() => {
    const navRect = nav.getBoundingClientRect();
    const linkRect = activeLink.getBoundingClientRect();
    if (linkRect.top < navRect.top + 12 || linkRect.bottom > navRect.bottom - 12) {
      activeLink.scrollIntoView({ block: 'nearest' });
    }
  });
})();
