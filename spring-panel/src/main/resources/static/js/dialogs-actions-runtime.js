(function () {
  if (window.DialogsActionsRuntime) {
    return;
  }

  function createRuntime(options = {}) {
    const elements = options.elements || {};
    let pendingDetailsReply = null;

    function captureActionView(kind = 'details', ticketId) {
      const workspace = kind === 'workspace';
      const active = workspace ? getActiveWorkspaceState() : getActiveDialogState();
      return { workspace, ticketId: exactLegacyTicketId(ticketId ?? active.ticketId), row: active.row || getActiveDialogState().row,
        token: workspace ? options.captureWorkspaceView?.() : options.captureDetailsView?.() };
    }

    function isActionViewCurrent(view) {
      const active = view.workspace ? getActiveWorkspaceState() : getActiveDialogState();
      if (!view.ticketId || exactLegacyTicketId(active.ticketId) !== view.ticketId) return false;
      if (view.token === undefined) return true;
      return (view.workspace ? options.isWorkspaceViewCurrent?.(view.token) : options.isDetailsViewCurrent?.(view.token)) === true;
    }

    function mayUpdateButton(button, view) {
      return !Object.values(elements).includes(button) || isActionViewCurrent(view);
    }

    async function refreshDetails(view) {
      if (isActionViewCurrent(view)) await options.openDialogDetails?.(view.ticketId, view.row,
        { expectedView: view.token, preserveComposer: true });
    }

    async function refreshWorkspace(view, successMessage) {
      if (isActionViewCurrent(view)) await options.refreshActiveWorkspaceContract?.({ expectedView: view.token, successMessage });
      else notify(successMessage, 'success', view);
    }

    function resetDetailsReplyState() {
      if (!pendingDetailsReply || isActionViewCurrent(pendingDetailsReply.view)) return;
      pendingDetailsReply = null;
      if (!elements.detailsReplySend) return;
      delete elements.detailsReplySend.dataset.replyInFlight;
      elements.detailsReplySend.disabled = options.canRunAction?.('can_reply') === false || elements.detailsReplyText?.disabled === true;
      updateDetailsReplySendLabel();
    }

    function exactLegacyTicketId(value) {
      const raw = value == null ? '' : String(value);
      return raw.trim() ? raw : '';
    }

    function getActiveDialogState() {
      const activeState = typeof options.getActiveDialogState === 'function'
        ? options.getActiveDialogState()
        : null;
      return activeState && typeof activeState === 'object'
        ? activeState
        : { ticketId: '', row: null };
    }

    function getActiveWorkspaceState() {
      const activeState = typeof options.getActiveWorkspaceState === 'function'
        ? options.getActiveWorkspaceState()
        : null;
      return activeState && typeof activeState === 'object'
        ? activeState
        : { ticketId: '', payload: null, readonlyMode: false };
    }

    function getSelectedCategories() {
      const categories = typeof options.getSelectedCategories === 'function'
        ? options.getSelectedCategories()
        : null;
      return categories instanceof Set ? categories : new Set();
    }

    function notify(message, type = 'info', view = null) {
      if (view && !isActionViewCurrent(view)) {
        const number = view.row?.dataset?.requestNumber;
        message = (number ? 'Диалог №' + number : 'Исходный диалог') + ': ' + message;
      }
      if (typeof options.showNotification === 'function') {
        options.showNotification(message, type);
      }
    }

    function setDetailsIconButtonVisual(button, iconClass, label, visualOptions = {}) {
      if (!(button instanceof HTMLElement)) {
        return;
      }

      const safeLabel = String(label || '').trim() || 'Действие';
      const safeIconClass = String(iconClass || '').trim() || 'bi-circle';

      button.innerHTML = visualOptions.spinning === true
        ? '<span class="spinner-border spinner-border-sm" aria-hidden="true"></span>'
        : `<i class="bi ${safeIconClass}" aria-hidden="true"></i>`;
      button.setAttribute('aria-label', safeLabel);
      button.setAttribute('title', safeLabel);
      button.dataset.dialogTooltip = safeLabel;
    }

    function updateDetailsReplySendLabel() {
      if (!elements.detailsReplySend) {
        return;
      }

      const message = String(elements.detailsReplyText?.value || '').trim();
      const pendingCount = options.getPendingMediaFiles?.(elements.detailsReplyMedia)?.length || 0;
      const label = pendingCount > 0
        ? (message
          ? `Отправить сообщение и вложения (${pendingCount})`
          : `Отправить вложения (${pendingCount})`)
        : 'Отправить';

      setDetailsIconButtonVisual(elements.detailsReplySend, 'bi-send-fill', label);
    }

    function resolveSnoozeLabel(minutes) {
      return typeof options.formatSnoozeActionLabel === 'function'
        ? options.formatSnoozeActionLabel(minutes)
        : `Отложить на ${minutes}м`;
    }

    function resolveSnoozeSuccessSuffix(minutes) {
      return resolveSnoozeLabel(minutes).replace('Отложить ', '');
    }

    function parseRowCategories(row) {
      const categoriesValue = String(row?.dataset?.categories || '').trim();
      if (!categoriesValue || categoriesValue === '—') {
        return [];
      }
      return categoriesValue.split(',').map((item) => item.trim()).filter(Boolean);
    }

    function resolveLegacyOpenPolicy(rollout) {
      const policy = rollout?.legacy_manual_open_policy && typeof rollout.legacy_manual_open_policy === 'object'
        ? rollout.legacy_manual_open_policy
        : {};
      return {
        enabled: policy.enabled === true,
        reasonRequired: policy.reason_required === true,
        blocked: policy.blocked === true,
        blockReason: String(policy.block_reason || '').trim(),
        reviewedBy: String(policy.reviewed_by || '').trim(),
        reviewedAtUtc: String(policy.reviewed_at_utc || '').trim(),
        decision: String(policy.decision || '').trim(),
      };
    }

    function formatLegacyOpenBlockReason(reason) {
      switch (String(reason || '').trim()) {
        case 'review_decision_hold':
          return 'policy decision = HOLD';
        case 'stale_review':
          return 'policy review is stale';
        case 'invalid_review_timestamp':
          return 'policy review timestamp is invalid UTC';
        default:
          return 'legacy manual-open policy is blocking';
      }
    }

    function updateRowResponsible(row, responsible, runtimeOptions = {}) {
      if (!row) return;
      const activeDialogState = getActiveDialogState();
      const value = String(runtimeOptions.displayResponsible ?? responsible ?? '').trim();
      const rawValue = String(Object.hasOwn(runtimeOptions, 'rawResponsible') ? runtimeOptions.rawResponsible ?? '' : responsible ?? '').trim();
      const fallbackAvatar = options.isOwnedByCurrentOperator?.(rawValue || value)
        ? String(options.operatorAvatarUrl || '').trim()
        : String(row.dataset.responsibleAvatarUrl || '').trim();
      const avatarUrl = String(runtimeOptions.avatarUrl || fallbackAvatar || '').trim();
      row.dataset.responsible = value;
      row.dataset.responsibleRaw = rawValue;
      row.dataset.responsibleRawKnown = 'true';
      row.dataset.responsibleAvatarUrl = avatarUrl;
      const responsibleIndex = typeof options.getResponsibleColumnIndex === 'function'
        ? options.getResponsibleColumnIndex()
        : -1;
      const rowCells = row.children;
      if (responsibleIndex >= 0 && rowCells[responsibleIndex]) {
        rowCells[responsibleIndex].innerHTML = options.renderResponsibleCell?.(value || '—', avatarUrl, rawValue) || (value || '—');
      }
      const takeBtn = row.querySelector('.dialog-take-btn');
      if (takeBtn) {
        takeBtn.classList.toggle('d-none', !options.canTakeDialogOwnership?.(rawValue, options.isResolvedRow?.(row) === true));
      }
      if ((!runtimeOptions.actionView || isActionViewCurrent(runtimeOptions.actionView))
          && (row === activeDialogState.row || exactLegacyTicketId(row.dataset.ticketId) === exactLegacyTicketId(activeDialogState.ticketId))) {
        options.updateDetailsResponsible?.(value || '—', { rawResponsible: rawValue, avatarUrl });
      }
      options.syncMyDialogsStateFromTable?.();
      options.renderMyDialogsPanel?.();
    }

    function updateRowStatus(row, statusRaw, statusLabel, statusKey, unreadCount = 0) {
      if (!row) return;
      row.dataset.status = statusLabel;
      row.dataset.statusRaw = statusRaw;
      if (statusKey) {
        row.dataset.statusKey = statusKey;
      }
      const badge = row.querySelector('.dialog-status-badge');
      if (badge) {
        if (options.updateStatusIcon) options.updateStatusIcon(badge, statusKey, statusLabel);
        else {
          badge.textContent = statusLabel;
          badge.className = `badge rounded-pill ${options.statusClassByKey?.(statusKey) || ''}`.trim();
        }
      }
      options.setRowUnreadCount?.(row, unreadCount);
      updateRowQuickActions(row);
      options.syncMyDialogsStateFromTable?.();
      options.renderMyDialogsPanel?.();
    }

    function updateRowQuickActions(row) {
      if (!row) return;
      if (row.dataset.scopeKind === 'BUSINESS') {
        row.querySelectorAll('.dialog-take-btn, .dialog-snooze-btn, .dialog-close-btn').forEach((button) => {
          button.classList.add('d-none');
        });
        return;
      }
      const isClosed = options.isResolvedRow?.(row) === true;
      const closeBtn = row.querySelector('.dialog-close-btn');
      const snoozeBtn = row.querySelector('.dialog-snooze-btn');
      const takeBtn = row.querySelector('.dialog-take-btn');
      const responsible = typeof options.resolveRowResponsibleRaw === 'function'
        ? options.resolveRowResponsibleRaw(row)
        : '';
      if (takeBtn) {
        takeBtn.classList.toggle('d-none', !options.canTakeDialogOwnership?.(responsible, isClosed));
      }
      if (closeBtn) {
        closeBtn.classList.toggle('d-none', isClosed || !options.canRunAction?.('can_close'));
      }
      if (snoozeBtn) {
        snoozeBtn.classList.toggle('d-none', isClosed || !options.canRunAction?.('can_snooze'));
        const ticketId = row.dataset.ticketId;
        const until = options.getSnoozeUntil?.(ticketId);
        snoozeBtn.textContent = until
          ? `Отложен до ${options.formatUtcDate?.(new Date(until), { includeTime: true })}`
          : resolveSnoozeLabel(options.quickSnoozeMinutes);
      }
    }

    function setDialogActionsMenuOpen(menu, isOpen) {
      if (!menu) return;
      menu.classList.toggle('is-open', Boolean(isOpen));
      const toggle = menu.querySelector('[data-dialog-actions-toggle]');
      if (toggle) {
        toggle.setAttribute('aria-expanded', isOpen ? 'true' : 'false');
      }
    }

    function closeDialogActionsMenus(exceptMenu = null) {
      const table = elements.table;
      if (!table) return;
      table.querySelectorAll('.dialog-actions-dropdown.is-open').forEach((menu) => {
        if (menu !== exceptMenu) {
          setDialogActionsMenuOpen(menu, false);
        }
      });
    }

    async function closeDialogQuick(ticketId, row, triggerButton) {
      if (!ticketId) return;
      const categories = parseRowCategories(row);
      if (!categories.length) {
        throw new Error('Для быстрого закрытия укажите категорию в карточке диалога.');
      }
      const btn = triggerButton || null;
      if (btn) btn.disabled = true;
      const resp = await fetch(`/api/dialog-ticket/resolve?ticketId=${encodeURIComponent(ticketId)}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ categories }),
      });
      const data = await resp.json();
      if (!resp.ok || !data?.success) {
        throw new Error(data?.error || `Ошибка ${resp.status}`);
      }
      updateRowStatus(row, 'resolved', 'Закрыт', 'closed', 0);
      options.emitWorkspaceTelemetry?.('triage_quick_close', { ticketId });
      options.updateRowSlaBadge?.(row);
      updateRowQuickActions(row);
      options.applyFilters?.();
      return data;
    }

    async function takeDialog(ticketId, row, triggerButton) {
      if (!ticketId) return null;
      const view = captureActionView(triggerButton && triggerButton === elements.workspaceAssignBtn ? 'workspace' : 'details', ticketId);
      const activeDialogState = getActiveDialogState();
      const targetRow = row
        || (exactLegacyTicketId(activeDialogState.ticketId) === exactLegacyTicketId(ticketId)
          ? activeDialogState.row
          : null);
      if (targetRow && options.isResolvedRow?.(targetRow) === true) {
        const error = new Error('Взять в работу можно только открытый диалог');
        notify(error.message, 'error');
        throw error;
      }
      const btn = triggerButton || null;
      const finishProgress = window.DialogRequestProgress?.begin(btn, () => mayUpdateButton(btn, view));
      if (finishProgress === null) return null;
      if (btn) btn.disabled = true;
      try {
        let data;
        if (targetRow?.dataset?.scopeKind === 'BUSINESS') {
          data = await window.DialogOperatorActions.take(targetRow);
        } else {
        const resp = await fetch(`/api/dialog-ticket/take?ticketId=${encodeURIComponent(ticketId)}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
        });
        data = await resp.json();
        if (!resp.ok || !data?.success) {
          throw new Error(data?.error || `Ошибка ${resp.status}`);
        }
        }
        updateRowResponsible(row || targetRow, data.responsible || '', { actionView: view });
        if (isActionViewCurrent(view) && exactLegacyTicketId(getActiveDialogState().ticketId) === exactLegacyTicketId(ticketId)
            && typeof options.loadDialogParticipants === 'function') {
          options.loadDialogParticipants().catch(() => {});
        }
        options.emitWorkspaceTelemetry?.('triage_quick_assign', { ticketId });
        options.applyFilters?.();
        notify('Диалог назначен на вас', 'success', view);
        return data;
      } catch (error) {
        if (btn && mayUpdateButton(btn, view)) btn.disabled = false;
        notify(error.message || 'Не удалось взять диалог', 'error', view);
        throw error;
      } finally {
        finishProgress?.();
      }
    }

    async function snoozeDialog(ticketId, minutes, triggerButton) {
      if (!ticketId) return null;
      const view = captureActionView(triggerButton && triggerButton === elements.workspaceSnoozeBtn ? 'workspace' : 'details', ticketId);
      const btn = triggerButton || null;
      if (btn) btn.disabled = true;
      try {
        const resp = await fetch(`/api/dialog-ticket/snooze?ticketId=${encodeURIComponent(ticketId)}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ minutes }),
        });
        const data = await resp.json();
        if (!resp.ok || !data?.success) {
          throw new Error(data?.error || `Ошибка ${resp.status}`);
        }
        options.emitWorkspaceTelemetry?.('triage_quick_snooze', { ticketId, reason: `minutes:${minutes}` });
        return data;
      } finally {
        if (btn && mayUpdateButton(btn, view)) btn.disabled = false;
      }
    }

    function resolveDetailsTicketId() {
      const activeDialogState = getActiveDialogState();
      const direct = exactLegacyTicketId(activeDialogState.ticketId);
      if (direct) {
        return direct;
      }
      const metaText = String(elements.detailsMeta?.textContent || '');
      const match = metaText.match(/#([A-Za-z0-9._:-]+)/);
      if (!match?.[1]) {
        return null;
      }
      options.setActiveDialogTicketId?.(match[1]);
      return match[1];
    }

    function updateResolveButton(statusRaw) {
      if (!elements.detailsResolve) return;
      const activeDialogState = getActiveDialogState();
      const currentStatus = String(statusRaw || activeDialogState.row?.dataset?.statusRaw || activeDialogState.row?.dataset?.status || '').trim();
      const currentStatusKey = String(activeDialogState.row?.dataset?.statusKey || '').trim();
      const resolved = options.isResolvedStatus?.(currentStatus, currentStatusKey, '') === true;
      const ticketId = exactLegacyTicketId(activeDialogState.ticketId);
      const canResolve = options.isWorkspaceActionEnabled?.(
        'resolve',
        options.canRunAction?.('can_close') && !resolved,
        ticketId
      ) === true;
      elements.detailsResolve.disabled = !canResolve;
      setDetailsIconButtonVisual(
        elements.detailsResolve,
        resolved ? 'bi-check-circle-fill' : 'bi-check-circle',
        resolved ? 'Обращение закрыто' : 'Закрыть обращение'
      );
      if (elements.detailsSpam) {
        const clientUserId = String(elements.detailsSpam.dataset.userId || '').trim();
        const canMarkSpam = options.isWorkspaceActionEnabled?.(
          'spam',
          options.canRunAction?.('can_close') && !resolved,
          ticketId
        ) === true;
        elements.detailsSpam.disabled = !canMarkSpam || !clientUserId;
        elements.detailsSpam.classList.toggle('d-none', !canMarkSpam);
      }
      if (elements.detailsReopen) {
        const canReopen = options.isWorkspaceActionEnabled?.(
          'reopen',
          options.canRunAction?.('can_close') && resolved,
          ticketId
        ) === true;
        elements.detailsReopen.disabled = !canReopen;
        elements.detailsReopen.classList.toggle('d-none', !canReopen);
      }
      if (elements.detailsCategoriesBtn) {
        const canEditCategories = options.isWorkspaceActionEnabled?.(
          'categories',
          options.canRunAction?.('can_close'),
          ticketId
        ) === true;
        elements.detailsCategoriesBtn.disabled = !canEditCategories;
        elements.detailsCategoriesBtn.classList.toggle('d-none', !canEditCategories);
      }
    }

    function updateWorkspaceActionButtons(conversation, permissions, payload = null) {
      const activeWorkspaceState = getActiveWorkspaceState();
      const statusRaw = conversation?.status || '';
      const statusKey = conversation?.statusKey || '';
      const statusLabel = conversation?.statusLabel || '';
      const resolved = options.isResolvedStatus?.(statusRaw, statusKey, statusLabel) === true;
      const responsible = String(conversation?.responsible || '').trim();
      const ticketId = conversation?.ticketId || activeWorkspaceState.ticketId;
      const takeEnabled = options.isWorkspaceActionEnabled?.(
        'take',
        options.canTakeDialogOwnership?.(responsible, resolved),
        ticketId
      ) === true;
      const canAssign = permissions?.can_assign === true && !activeWorkspaceState.readonlyMode;
      const canClose = permissions?.can_close === true && !activeWorkspaceState.readonlyMode;
      const canSnooze = options.isWorkspaceActionEnabled?.(
        'snooze',
        permissions?.can_snooze === true && !activeWorkspaceState.readonlyMode && !resolved,
        ticketId
      ) === true;
      const canResolve = options.isWorkspaceActionEnabled?.(
        'resolve',
        canClose && !resolved,
        ticketId
      ) === true;
      const canReopen = options.isWorkspaceActionEnabled?.(
        'reopen',
        canClose && resolved,
        ticketId
      ) === true;

      if (elements.workspaceAssignBtn) {
        elements.workspaceAssignBtn.disabled = !canAssign || !takeEnabled;
        elements.workspaceAssignBtn.classList.toggle('d-none', !canAssign || !takeEnabled);
      }
      if (elements.workspaceSnoozeBtn) {
        elements.workspaceSnoozeBtn.disabled = !canSnooze;
        elements.workspaceSnoozeBtn.classList.toggle('d-none', !canSnooze);
        elements.workspaceSnoozeBtn.textContent = resolveSnoozeLabel(options.quickSnoozeMinutes);
      }
      if (elements.workspaceResolveBtn) {
        elements.workspaceResolveBtn.disabled = !canResolve;
        elements.workspaceResolveBtn.classList.toggle('d-none', !canResolve);
      }
      if (elements.workspaceReopenBtn) {
        elements.workspaceReopenBtn.disabled = !canReopen;
        elements.workspaceReopenBtn.classList.toggle('d-none', !canReopen);
      }
      const safePayload = payload && typeof payload === 'object'
        ? payload
        : activeWorkspaceState.payload;
      const rollout = safePayload?.meta?.rollout || {};
      options.renderWorkspaceRolloutBanner?.(rollout);
      if (elements.workspaceLegacyBtn) {
        const fallbackAvailable = !options.workspaceSingleMode
          && (rollout?.legacy_fallback_available === true || (!safePayload?.meta?.rollout && !options.workspaceDisableLegacyFallback));
        elements.workspaceLegacyBtn.disabled = !fallbackAvailable;
        elements.workspaceLegacyBtn.classList.toggle('d-none', !fallbackAvailable);
      }
      if (elements.workspaceCreateTaskBtn) {
        elements.workspaceCreateTaskBtn.classList.remove('disabled');
      }
    }

    function bindDocumentQuickActions() {
      document.addEventListener('click', (event) => {
        const target = event.target instanceof Element ? event.target : null;
        if (target?.closest('.dialog-actions-dropdown')) return;
        closeDialogActionsMenus();
      });
    }

    function bindTableQuickActions() {
      if (!elements.table) return;
      elements.table.addEventListener('click', (event) => {
        const target = event.target instanceof Element ? event.target : event.target?.parentElement;
        if (!target) return;

        const actionToggle = target.closest('[data-dialog-actions-toggle]');
        if (actionToggle) {
          event.preventDefault();
          event.stopPropagation();
          const menu = actionToggle.closest('.dialog-actions-dropdown');
          if (!menu) return;
          const nextState = !menu.classList.contains('is-open');
          closeDialogActionsMenus(menu);
          setDialogActionsMenuOpen(menu, nextState);
          return;
        }

        const takeBtn = target.closest('.dialog-take-btn');
        if (takeBtn) {
          event.preventDefault();
          const actionMenu = takeBtn.closest('.dialog-actions-dropdown');
          if (actionMenu) setDialogActionsMenuOpen(actionMenu, false);
          if (!options.canRunAction?.('can_assign')) {
            options.notifyPermissionDenied?.('Назначить мне');
            return;
          }
          const ticketId = takeBtn.dataset.ticketId;
          const row = takeBtn.closest('tr');
          options.setActiveDialogRow?.(row, { ensureVisible: true });
          takeDialog(ticketId, row, takeBtn).catch(() => {});
          return;
        }

        const snoozeBtn = target.closest('.dialog-snooze-btn');
        if (snoozeBtn) {
          event.preventDefault();
          const actionMenu = snoozeBtn.closest('.dialog-actions-dropdown');
          if (actionMenu) setDialogActionsMenuOpen(actionMenu, false);
          if (!options.canRunAction?.('can_snooze')) {
            options.notifyPermissionDenied?.(resolveSnoozeLabel(options.quickSnoozeMinutes));
            return;
          }
          const ticketId = snoozeBtn.dataset.ticketId;
          const row = snoozeBtn.closest('tr');
          options.setActiveDialogRow?.(row, { ensureVisible: true });
          snoozeDialog(ticketId, options.quickSnoozeMinutes, snoozeBtn)
            .then(() => {
              options.setSnooze?.(ticketId, options.quickSnoozeMinutes);
              updateRowQuickActions(row);
              options.applyFilters?.();
              notify(`Диалог отложен на ${resolveSnoozeSuccessSuffix(options.quickSnoozeMinutes)}`, 'success');
            })
            .catch((error) => {
              notify(error.message || 'Не удалось отложить диалог', 'error');
            });
          return;
        }

        const closeBtn = target.closest('.dialog-close-btn');
        if (closeBtn) {
          event.preventDefault();
          const actionMenu = closeBtn.closest('.dialog-actions-dropdown');
          if (actionMenu) setDialogActionsMenuOpen(actionMenu, false);
          if (!options.canRunAction?.('can_close')) {
            options.notifyPermissionDenied?.('Закрыть');
            return;
          }
          const ticketId = closeBtn.dataset.ticketId;
          const row = closeBtn.closest('tr');
          options.setActiveDialogRow?.(row, { ensureVisible: true });
          closeBtn.disabled = true;
          closeDialogQuick(ticketId, row, closeBtn)
            .then(() => {
              options.clearSnooze?.(ticketId);
              notify('Диалог закрыт', 'success');
            })
            .catch((error) => {
              notify(error.message || 'Не удалось закрыть диалог', 'error');
              closeBtn.disabled = false;
            });
        }
      });
    }

    function bindDetailsQuickActions() {
      if (elements.detailsSpam) {
        elements.detailsSpam.addEventListener('click', async () => {
          const ticketId = resolveDetailsTicketId();
          const view = captureActionView();
          const activeDialogState = getActiveDialogState();
          const userId = String(elements.detailsSpam.dataset.userId || '').trim();
          if (!ticketId || !userId) {
            notify('Не удалось определить клиента для блокировки', 'error', view);
            return;
          }
          const defaultReason = `Спам в диалоге ${ticketId}`;
          const reasonInput = (await window.PanelDialogs.prompt('Причина блокировки клиента как спам:', defaultReason));
          if (reasonInput === null) {
            return;
          }
          if (!isActionViewCurrent(view)) return;
          const reason = String(reasonInput || '').trim() || defaultReason;
          elements.detailsSpam.disabled = true;
          try {
            const resp = await fetch(`/api/dialog-ticket/spam?ticketId=${encodeURIComponent(ticketId)}`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ reason }),
            });
            const data = await resp.json();
            if (!resp.ok || !data?.success) {
              throw new Error(data?.error || `Ошибка ${resp.status}`);
            }
            await refreshDetails(view);
            notify('Клиент заблокирован как спам', 'success', view);
          } catch (error) {
            notify(error.message || 'Не удалось заблокировать клиента', 'error', view);
          } finally {
            if (isActionViewCurrent(view)) updateResolveButton(String(getActiveDialogState().row?.dataset?.statusRaw || getActiveDialogState().row?.dataset?.status || ''));
          }
        });
      }

      if (elements.detailsTakeBtn) {
        elements.detailsTakeBtn.addEventListener('click', async () => {
          const view = captureActionView();
          const activeDialogState = getActiveDialogState();
          if (!activeDialogState.ticketId || !activeDialogState.row) return;
          try {
            const data = await takeDialog(activeDialogState.ticketId, activeDialogState.row, elements.detailsTakeBtn);
            if (isActionViewCurrent(view)) options.updateDetailsResponsible?.(data?.responsible || activeDialogState.row.dataset.responsible || '');
          } catch (_error) {
            // Notification is already shown inside takeDialog.
          }
        });
      }

      if (elements.detailsResolve) {
        elements.detailsResolve.addEventListener('click', async () => {
          const ticketId = resolveDetailsTicketId();
          const view = captureActionView();
          const activeDialogState = getActiveDialogState();
          if (!ticketId) return;
          elements.detailsResolve.disabled = true;
          try {
            const categories = Array.from(getSelectedCategories());
            if (!categories.length) {
              options.openCategoryPanel?.();
              throw new Error('Укажите хотя бы одну категорию обращения перед закрытием.');
            }
            const resp = await fetch(`/api/dialog-ticket/resolve?ticketId=${encodeURIComponent(ticketId)}`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ categories }),
            });
            const data = await resp.json();
            if (!resp.ok || !data?.success) {
              throw new Error(data?.error || `Ошибка ${resp.status}`);
            }
            await refreshDetails(view);
            notify('Диалог закрыт', 'success', view);
          } catch (error) {
            notify(error.message || 'Не удалось закрыть диалог', 'error', view);
            if (isActionViewCurrent(view)) updateResolveButton();
          }
        });
      }

      if (elements.detailsReopen) {
        elements.detailsReopen.addEventListener('click', async () => {
          const ticketId = resolveDetailsTicketId();
          const view = captureActionView();
          const activeDialogState = getActiveDialogState();
          if (!ticketId) return;
          if (!(await window.PanelDialogs.confirm('Переоткрыть закрытое обращение?'))) {
            return;
          }
          if (!isActionViewCurrent(view)) return;
          elements.detailsReopen.disabled = true;
          try {
            const resp = await fetch(`/api/dialog-ticket/reopen?ticketId=${encodeURIComponent(ticketId)}`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
            });
            const data = await resp.json();
            if (!resp.ok || !data?.success) {
              throw new Error(data?.error || `Ошибка ${resp.status}`);
            }
            await refreshDetails(view);
            notify('Диалог переоткрыт', 'success', view);
          } catch (error) {
            notify(error.message || 'Не удалось переоткрыть диалог', 'error', view);
          } finally {
            if (isActionViewCurrent(view)) updateResolveButton();
          }
        });
      }
    }

    function bindWorkspaceQuickActions() {
      if (elements.workspaceLegacyBtn) {
        elements.workspaceLegacyBtn.addEventListener('click', async () => {
          const activeDialogState = getActiveDialogState();
          const view = captureActionView('workspace');
          const activeWorkspaceState = getActiveWorkspaceState();
          if (options.workspaceSingleMode) return;
          if (!activeWorkspaceState.ticketId || !activeDialogState.row || elements.workspaceLegacyBtn.disabled) return;
          const policy = resolveLegacyOpenPolicy(activeWorkspaceState.payload?.meta?.rollout);
          if (policy.enabled && policy.blocked) {
            const blockReason = policy.blockReason || 'policy_blocked';
            const humanReason = formatLegacyOpenBlockReason(blockReason);
            const reviewMeta = [policy.reviewedBy, policy.reviewedAtUtc].filter(Boolean).join(' @ ');
            notify(`Открытие старой карточки заблокировано: ${humanReason}${reviewMeta ? ` (${reviewMeta})` : ''}.`, 'warning');
            await options.emitWorkspaceTelemetry?.('workspace_open_legacy_blocked', {
              ticketId: activeWorkspaceState.ticketId,
              reason: blockReason,
              decision: policy.decision || null,
              reviewedBy: policy.reviewedBy || null,
              reviewedAtUtc: policy.reviewedAtUtc || null,
              contractVersion: activeWorkspaceState.payload?.contract_version || null,
            });
            return;
          }
          let legacyOpenReason = 'manual_rollback';
          if (policy.enabled && policy.reasonRequired) {
            const answer = (await window.PanelDialogs.prompt('Укажите причину ручного открытия старой карточки (UTC policy checkpoint):', 'manual_rollback'));
            legacyOpenReason = String(answer || '').trim();
            if (!legacyOpenReason) {
              notify('Старая карточка не открыта: требуется указать причину ручного открытия.', 'warning');
              return;
            }
          }
          await options.emitWorkspaceTelemetry?.('workspace_open_legacy_manual', {
            ticketId: activeWorkspaceState.ticketId,
            reason: legacyOpenReason,
            contractVersion: activeWorkspaceState.payload?.contract_version || null,
          });
          if (isActionViewCurrent(view)) options.openDialogDetails?.(activeWorkspaceState.ticketId, activeDialogState.row);
        });
      }

      if (elements.workspaceAssignBtn) {
        elements.workspaceAssignBtn.addEventListener('click', async () => {
          const activeDialogState = getActiveDialogState();
          const view = captureActionView('workspace');
          const activeWorkspaceState = getActiveWorkspaceState();
          if (!activeWorkspaceState.ticketId || !activeDialogState.row) return;
          try {
            await takeDialog(activeWorkspaceState.ticketId, activeDialogState.row, elements.workspaceAssignBtn);
            await refreshWorkspace(view, 'Диалог назначен на вас.');
          } catch (_error) {
            // Notification is already shown inside takeDialog.
          }
        });
      }

      if (elements.workspaceSnoozeBtn) {
        elements.workspaceSnoozeBtn.addEventListener('click', async () => {
          const activeDialogState = getActiveDialogState();
          const view = captureActionView('workspace');
          const activeWorkspaceState = getActiveWorkspaceState();
          if (!activeWorkspaceState.ticketId) return;
          try {
            await snoozeDialog(activeWorkspaceState.ticketId, options.quickSnoozeMinutes, elements.workspaceSnoozeBtn);
            options.setSnooze?.(activeWorkspaceState.ticketId, options.quickSnoozeMinutes);
            if (activeDialogState.row) {
              updateRowQuickActions(activeDialogState.row);
            }
            notify(`Диалог отложен на ${options.formatSnoozeDurationLabel?.(options.quickSnoozeMinutes)}.`, 'success', view);
          } catch (error) {
            notify(error.message || 'Не удалось отложить диалог', 'error', view);
          }
        });
      }

      if (elements.workspaceResolveBtn) {
        elements.workspaceResolveBtn.addEventListener('click', async () => {
          const view = captureActionView('workspace');
          const activeWorkspaceState = getActiveWorkspaceState();
          if (!activeWorkspaceState.ticketId) return;
          elements.workspaceResolveBtn.disabled = true;
          try {
            const categories = Array.from(getSelectedCategories());
            if (!categories.length) {
              options.renderWorkspaceCategories?.();
              throw new Error('Выберите хотя бы одну категорию перед закрытием диалога.');
            }
            const response = await fetch(`/api/dialog-ticket/resolve?ticketId=${encodeURIComponent(activeWorkspaceState.ticketId)}`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ categories }),
            });
            const payload = await response.json();
            if (!response.ok || !payload?.success) {
              throw new Error(payload?.error || `Ошибка ${response.status}`);
            }
            await refreshWorkspace(view, 'Диалог закрыт.');
          } catch (error) {
            if (isActionViewCurrent(view)) elements.workspaceResolveBtn.disabled = false;
            notify(error.message || 'Не удалось закрыть диалог', 'error', view);
          }
        });
      }

      if (elements.workspaceReopenBtn) {
        elements.workspaceReopenBtn.addEventListener('click', async () => {
          const view = captureActionView('workspace');
          const activeWorkspaceState = getActiveWorkspaceState();
          if (!activeWorkspaceState.ticketId) return;
          if (!(await window.PanelDialogs.confirm('Переоткрыть закрытое обращение?'))) {
            return;
          }
          if (!isActionViewCurrent(view)) return;
          elements.workspaceReopenBtn.disabled = true;
          try {
            const response = await fetch(`/api/dialog-ticket/reopen?ticketId=${encodeURIComponent(activeWorkspaceState.ticketId)}`, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
            });
            const payload = await response.json();
            if (!response.ok || !payload?.success) {
              throw new Error(payload?.error || `Ошибка ${response.status}`);
            }
            await refreshWorkspace(view, 'Диалог переоткрыт.');
          } catch (error) {
            notify(error.message || 'Не удалось переоткрыть диалог', 'error', view);
          } finally {
            if (isActionViewCurrent(view)) elements.workspaceReopenBtn.disabled = false;
          }
        });
      }
    }

    function bindDetailsReplyActions() {
      if (!elements.detailsReplySend || !elements.detailsReplyText) return;
      const sendReply = async () => {
        const view = captureActionView();
        const activeDialogState = getActiveDialogState();
        const originalText = elements.detailsReplyText.value;
        const message = elements.detailsReplyText.value.trim();
        const pendingMediaFiles = options.getPendingMediaFiles?.(elements.detailsReplyMedia) || [];
        const ticketId = resolveDetailsTicketId();
        const replyToTelegramId = options.getActiveReplyToTelegramId?.() ?? null;
        if ((!message && !pendingMediaFiles.length) || !ticketId) return;
        if (pendingDetailsReply && isActionViewCurrent(pendingDetailsReply.view)) return;
        const request = { view };
        pendingDetailsReply = request;
        elements.detailsReplySend.dataset.replyInFlight = '1';
        elements.detailsReplySend.disabled = true;
        setDetailsIconButtonVisual(
          elements.detailsReplySend,
          'bi-send-fill',
          'Отправка...',
          { spinning: true }
        );
        if (pendingMediaFiles.length) {
          try {
            await options.sendMediaFiles?.(pendingMediaFiles, {
              ticketId,
              isCurrent: () => isActionViewCurrent(view),
              caption: message,
              sendButton: elements.detailsReplySend,
              mediaInput: elements.detailsReplyMedia,
              replyToTelegramId,
              afterSuccess: () => {
                if (!isActionViewCurrent(view)) return;
                if (elements.detailsReplyText.value === originalText) elements.detailsReplyText.value = '';
                if (options.getActiveReplyToTelegramId?.() === replyToTelegramId) options.resetReplyTarget?.();
              },
            });
          } finally {
            if (pendingDetailsReply === request) {
              pendingDetailsReply = null;
              delete elements.detailsReplySend.dataset.replyInFlight;
              if (isActionViewCurrent(view)) { elements.detailsReplySend.disabled = options.canRunAction?.('can_reply') === false || elements.detailsReplyText.disabled === true; updateDetailsReplySendLabel(); }
            }
          }
          return;
        }
        try {
          const response = await fetch(`/api/dialog-ticket/reply?ticketId=${encodeURIComponent(ticketId)}`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
              message,
              replyToTelegramId,
            }),
          });
          const payload = await (window.PanelErrors ? window.PanelErrors.read(response, { sending: true }) : response.json());
          if (!response.ok || !payload?.success) {
            throw new Error(payload?.error || `Ошибка ${response.status}`);
          }
          if (isActionViewCurrent(view)) {
            if (elements.detailsReplyText.value === originalText) elements.detailsReplyText.value = '';
            if (options.getActiveReplyToTelegramId?.() === replyToTelegramId) options.resetReplyTarget?.();
          }
          if (isActionViewCurrent(view)) options.updateDetailsResponsible?.(payload.responsible || options.getActiveDialogContext?.().operatorName);
          if (isActionViewCurrent(view)) options.appendHistoryMessage?.({
            sender: options.operatorDisplayName || payload.responsible || 'Оператор',
            message,
            timestamp: payload.timestamp || new Date().toISOString(),
            messageType: 'operator_message',
          });
          if (activeDialogState.row) {
            updateRowStatus(activeDialogState.row, 'pending', 'ожидает ответа клиента', 'waiting_client', 0);
            updateRowResponsible(activeDialogState.row, payload.responsible || activeDialogState.row.dataset.responsible || '', { actionView: view });
            options.applyFilters?.();
          }
          if (isActionViewCurrent(view)) options.updateDetailsStatusSummary?.('ожидает ответа клиента', 'waiting_client');
        } catch (error) {
          notify((error?.isPanelError ? error : window.PanelErrors?.network(error, { sending: true }) || error)?.message || 'Не удалось отправить сообщение', 'error', view);
        } finally {
          if (pendingDetailsReply === request) {
              pendingDetailsReply = null;
              delete elements.detailsReplySend.dataset.replyInFlight;
              if (isActionViewCurrent(view)) { elements.detailsReplySend.disabled = options.canRunAction?.('can_reply') === false || elements.detailsReplyText.disabled === true; updateDetailsReplySendLabel(); }
            }
        }
      };

      elements.detailsReplySend.addEventListener('click', sendReply);
      elements.detailsReplyText.addEventListener('input', () => {
        updateDetailsReplySendLabel();
      });
      elements.detailsReplyText.addEventListener('keydown', (event) => {
        if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
          sendReply();
        }
      });
      elements.detailsReplyText.addEventListener('paste', (event) => {
        const files = options.extractClipboardImageFiles?.(event) || [];
        if (!files.length) return;
        event.preventDefault();
        const totalFiles = options.stageMediaFilesInInput?.(elements.detailsReplyMedia, files) || 0;
        if (!totalFiles) {
          notify('Не удалось прикрепить скриншот автоматически. Используйте кнопку прикрепления медиа.', 'warning');
          return;
        }
        updateDetailsReplySendLabel();
      });
      const detailsDropTarget = elements.detailsReplyText.closest('.dialog-details-composer') || elements.detailsReplyText;
      if (detailsDropTarget instanceof HTMLElement && elements.detailsReplyMedia) {
        let fileDragDepth = 0;
        const dragHasFiles = (event) => {
          const dataTransfer = event?.dataTransfer;
          if (!dataTransfer) return false;
          const types = Array.from(dataTransfer.types || []);
          if (types.includes('Files')) return true;
          return Array.from(dataTransfer.items || []).some((item) => item?.kind === 'file');
        };
        const setDropActive = (active) => {
          detailsDropTarget.classList.toggle('is-dragover', Boolean(active));
        };

        detailsDropTarget.addEventListener('dragenter', (event) => {
          if (!dragHasFiles(event)) return;
          event.preventDefault();
          fileDragDepth += 1;
          setDropActive(true);
        });
        detailsDropTarget.addEventListener('dragover', (event) => {
          if (!dragHasFiles(event)) return;
          event.preventDefault();
          if (event.dataTransfer) {
            event.dataTransfer.dropEffect = 'copy';
          }
          setDropActive(true);
        });
        detailsDropTarget.addEventListener('dragleave', (event) => {
          if (!dragHasFiles(event)) return;
          fileDragDepth = Math.max(0, fileDragDepth - 1);
          if (fileDragDepth === 0) {
            setDropActive(false);
          }
        });
        detailsDropTarget.addEventListener('drop', (event) => {
          if (!dragHasFiles(event)) return;
          event.preventDefault();
          fileDragDepth = 0;
          setDropActive(false);

          const files = Array.from(event.dataTransfer?.files || []);
          if (!files.length) return;
          const beforeCount = options.getPendingMediaFiles?.(elements.detailsReplyMedia)?.length || 0;
          const totalFiles = options.stageMediaFilesInInput?.(elements.detailsReplyMedia, files) || 0;
          if (totalFiles <= beforeCount) {
            notify('Не удалось добавить перетащенные файлы. Используйте кнопку прикрепления медиа.', 'warning');
            return;
          }
          updateDetailsReplySendLabel();
        });
      }
      elements.detailsReplyMedia?.addEventListener('dialogs:pending-media-files-changed', () => {
        updateDetailsReplySendLabel();
      });
      updateDetailsReplySendLabel();
    }

    return {
      resetDetailsReplyState,
      updateRowResponsible,
      updateRowStatus,
      updateRowQuickActions,
      setDialogActionsMenuOpen,
      closeDialogActionsMenus,
      closeDialogQuick,
      takeDialog,
      snoozeDialog,
      resolveDetailsTicketId,
      updateResolveButton,
      updateWorkspaceActionButtons,
      bindDocumentQuickActions,
      bindTableQuickActions,
      bindDetailsQuickActions,
      bindDetailsReplyActions,
      bindWorkspaceQuickActions,
    };
  }

  window.DialogsActionsRuntime = {
    createRuntime,
  };
})();
