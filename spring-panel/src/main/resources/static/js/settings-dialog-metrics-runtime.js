(function () {
  if (window.SettingsDialogMetricsRuntime) {
    return;
  }

  function createRuntime(options = {}) {
    const elements = {
      dialogStatusBadgesList: document.getElementById('dialogStatusBadgesList'),
      dialogStatusBadgeAddBtn: document.querySelector('[data-dialog-status-badge-add]'),
    };

    let statusBadgeAddBound = false, badgeSerial = 0;
    const savedRows = new WeakMap();

    function getDialogConfig() {
      const value = typeof options.getDialogConfig === 'function' ? options.getDialogConfig() : null;
      return value && typeof value === 'object' ? value : {};
    }

    function getDefaultDialogTimeMetrics() {
      const value = typeof options.getDefaultDialogTimeMetrics === 'function'
        ? options.getDefaultDialogTimeMetrics()
        : null;
      return value && typeof value === 'object'
        ? value
        : {
            good_limit: 30,
            warning_limit: 60,
            colors: {
              good: '#d1f7d1',
              warning: '#fff4d6',
              danger: '#f8d7da',
            },
          };
    }

    function getDefaultSummaryBadges() {
      const value = typeof options.getDefaultSummaryBadges === 'function'
        ? options.getDefaultSummaryBadges()
        : null;
      return value && typeof value === 'object'
        ? value
        : {
            default: {
              background: '#f1f3f5',
              text: '#1f2937',
            },
          };
    }

    function sanitizeHexColor(value, fallback) {
      const raw = typeof value === 'string' ? value.trim() : '';
      if (/^#([0-9a-f]{3}|[0-9a-f]{6})$/i.test(raw)) {
        return raw;
      }
      return fallback;
    }

    function isValidHexColor(value) {
      if (typeof value !== 'string') {
        return false;
      }
      return /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.test(value.trim());
    }

    function normalizeDialogTimeMetrics(raw) {
      const defaults = getDefaultDialogTimeMetrics();
      const base = {
        good_limit: defaults.good_limit,
        warning_limit: defaults.warning_limit,
        colors: {
          ...(defaults.colors || {}),
        },
      };

      if (raw && typeof raw === 'object') {
        const good = Number.parseInt(raw.good_limit, 10);
        const warning = Number.parseInt(raw.warning_limit, 10);
        if (Number.isFinite(good) && good > 0) {
          base.good_limit = good;
        }
        if (Number.isFinite(warning) && warning > 0) {
          base.warning_limit = warning;
        }
        if (raw.colors && typeof raw.colors === 'object') {
          base.colors.good = sanitizeHexColor(raw.colors.good, base.colors.good);
          base.colors.warning = sanitizeHexColor(raw.colors.warning, base.colors.warning);
          base.colors.danger = sanitizeHexColor(raw.colors.danger, base.colors.danger);
        }
      }

      if (!Number.isFinite(base.good_limit) || base.good_limit <= 0) {
        base.good_limit = defaults.good_limit;
      }
      if (!Number.isFinite(base.warning_limit) || base.warning_limit <= base.good_limit) {
        base.warning_limit = Math.max(base.good_limit + 1, defaults.warning_limit);
      }

      return base;
    }

    function normalizeSummaryBadgeStyle(value) {
      if (!value) {
        return {};
      }
      if (typeof value === 'string') {
        return { background: sanitizeHexColor(value, ''), text: '' };
      }
      if (typeof value === 'object') {
        return {
          background: sanitizeHexColor(value.background || value.bg || value.fill || '', ''),
          text: sanitizeHexColor(value.text || value.color || value.foreground || '', ''),
        };
      }
      return {};
    }

    function normalizeSummaryBadgeSettings(raw) {
      const defaults = getDefaultSummaryBadges();
      const fallback = normalizeSummaryBadgeStyle(raw?.default) || {};
      const base = {
        default: {
          background: fallback.background || defaults.default.background,
          text: fallback.text || defaults.default.text,
        },
        status: {},
      };
      const status = raw?.status && typeof raw.status === 'object' ? raw.status : {};
      Object.entries(status).forEach(([key, value]) => {
        if (!key) {
          return;
        }
        base.status[key.toLowerCase()] = normalizeSummaryBadgeStyle(value);
      });
      return base;
    }

    function getTimeMetricsInputs() {
      return {
        good: document.getElementById('timeMetricGoodLimit'),
        warning: document.getElementById('timeMetricWarningLimit'),
        goodColor: document.getElementById('timeMetricColorGood'),
        warningColor: document.getElementById('timeMetricColorWarning'),
        dangerColor: document.getElementById('timeMetricColorDanger'),
        preview: document.getElementById('timeMetricPreview'),
      };
    }

    function updateTimeMetricsPreview(metrics) {
      const inputs = getTimeMetricsInputs();
      if (!inputs.preview) {
        return;
      }
      const normalized = normalizeDialogTimeMetrics(metrics);
      const segments = [
        { label: `Менее ${normalized.good_limit} мин`, color: normalized.colors.good },
        { label: `От ${normalized.good_limit} до ${normalized.warning_limit} мин`, color: normalized.colors.warning },
        { label: `От ${normalized.warning_limit} мин и более`, color: normalized.colors.danger },
      ];
      inputs.preview.innerHTML = segments
        .map(
          (segment) => `
            <div class="dialog-time-metrics-preview__chip" style="background-color: ${segment.color};">
              ${segment.label}
            </div>
          `,
        )
        .join('');
    }

    function initTimeMetricsControls() {
      const inputs = getTimeMetricsInputs();
      if (!inputs.good || !inputs.warning || !inputs.goodColor || !inputs.warningColor || !inputs.dangerColor) {
        return;
      }
      const metrics = normalizeDialogTimeMetrics(getDialogConfig().time_metrics);
      inputs.good.value = metrics.good_limit;
      inputs.warning.value = metrics.warning_limit;
      inputs.goodColor.value = metrics.colors.good;
      inputs.warningColor.value = metrics.colors.warning;
      inputs.dangerColor.value = metrics.colors.danger;
      updateTimeMetricsPreview(metrics);

      [inputs.good, inputs.warning, inputs.goodColor, inputs.warningColor, inputs.dangerColor].forEach((input) => {
        if (!input) {
          return;
        }
        input.addEventListener('input', () => {
          if (input.classList.contains('is-invalid')) {
            input.classList.remove('is-invalid');
          }
          updateTimeMetricsPreview({
            good_limit: Number(inputs.good.value),
            warning_limit: Number(inputs.warning.value),
            colors: {
              good: inputs.goodColor.value,
              warning: inputs.warningColor.value,
              danger: inputs.dangerColor.value,
            },
          });
        });
      });
    }

    function collectTimeMetricsConfig() {
      const inputs = getTimeMetricsInputs();
      const defaults = getDefaultDialogTimeMetrics();
      const errors = [];

      let goodLimit = Math.round(Number(inputs.good?.value));
      if (!Number.isFinite(goodLimit) || goodLimit <= 0) {
        errors.push('Укажите положительное значение зелёной зоны (минуты).');
        if (inputs.good) {
          inputs.good.classList.add('is-invalid');
        }
        goodLimit = defaults.good_limit;
      } else if (inputs.good) {
        inputs.good.classList.remove('is-invalid');
        inputs.good.value = goodLimit;
      }

      let warningLimit = Math.round(Number(inputs.warning?.value));
      let warningValid = true;
      if (!Number.isFinite(warningLimit) || warningLimit <= 0) {
        errors.push('Укажите корректное значение жёлтой зоны (минуты).');
        warningValid = false;
      } else if (warningLimit <= goodLimit) {
        errors.push('Жёлтая зона должна быть больше зелёной.');
        warningValid = false;
      }

      if (!warningValid) {
        warningLimit = Math.max(goodLimit + 1, defaults.warning_limit);
        if (inputs.warning) {
          inputs.warning.classList.add('is-invalid');
        }
      } else if (inputs.warning) {
        inputs.warning.classList.remove('is-invalid');
        inputs.warning.value = warningLimit;
      }

      const config = normalizeDialogTimeMetrics({
        good_limit: goodLimit,
        warning_limit: warningLimit,
        colors: {
          good: inputs.goodColor?.value,
          warning: inputs.warningColor?.value,
          danger: inputs.dangerColor?.value,
        },
      });

      updateTimeMetricsPreview(config);
      return { config, errors };
    }

    function updateDialogStatusBadgePreview(row) {
      if (!row) {
        return;
      }
      const nameInput = row.querySelector('[data-dialog-status-label]');
      const bgInput = row.querySelector('[data-dialog-status-bg]');
      const textInput = row.querySelector('[data-dialog-status-text]');
      const preview = row.querySelector('[data-dialog-status-preview]');
      if (!preview) {
        return;
      }
      const normalized = normalizeSummaryBadgeSettings(getDialogConfig().summary_badges);
      const base = normalized.default || getDefaultSummaryBadges().default;
      const label = nameInput?.value?.trim() || 'Статус';
      const background = sanitizeHexColor(bgInput?.value, base.background || '');
      const text = sanitizeHexColor(textInput?.value, base.text || '');
      const presentation = window.DialogsPresentationRuntime.createRuntime();
      preview.innerHTML = ['new', 'closed'].map(key => presentation.renderStatusIcon(key, label, { background, text })).join(' ');
    }

    function buildDialogStatusBadgeRow(entry) {
      const row = document.createElement('div');
      row.className = 'dialog-status-badge-row';
      row.dataset.dialogStatusBadge = 'true';
      const id = `dialog-status-${++badgeSerial}`;
      row.innerHTML = `
        <div class="dialog-status-badge-row__actions" data-ui-tooltip-dismiss-on-click>
          <button class="btn btn-sm btn-outline-danger ui-icon-button" type="button" data-dialog-status-remove aria-label="Удалить статус" data-ui-tooltip="Удалить статус"><i class="bi bi-trash3" aria-hidden="true"></i></button>
          <button class="btn btn-sm btn-primary ui-icon-button" type="button" data-dialog-status-apply aria-label="Применить изменения строки" data-ui-tooltip="Применить изменения строки" hidden><i class="bi bi-check-lg" aria-hidden="true"></i></button>
        </div>
        <div><label class="form-label" for="${id}-label">Статус</label><input id="${id}-label" type="text" class="form-control form-control-sm" data-dialog-status-label maxlength="200" placeholder="Например, Новый"></div>
        <div><label class="form-label" for="${id}-bg">Фон</label><input id="${id}-bg" type="text" class="form-control form-control-sm" data-dialog-status-bg placeholder="#e7f1ff"><div class="invalid-feedback">Укажите HEX-цвет.</div></div>
        <div><label class="form-label" for="${id}-text">Текст</label><input id="${id}-text" type="text" class="form-control form-control-sm" data-dialog-status-text placeholder="#0d6efd"><div class="invalid-feedback">Укажите HEX-цвет.</div></div>
        <figure class="settings-preview"><figcaption>Предпросмотр</figcaption><div class="settings-preview__body"><div data-dialog-status-preview></div></div></figure>
        <div class="small text-danger d-none dialog-status-badge-row__error" role="status" data-dialog-status-error></div>
      `;

      if (entry) {
        const nameInput = row.querySelector('[data-dialog-status-label]');
        const bgInput = row.querySelector('[data-dialog-status-bg]');
        const textInput = row.querySelector('[data-dialog-status-text]');
        if (nameInput) nameInput.value = entry.label || '';
        if (bgInput) bgInput.value = entry.background || '';
        if (textInput) textInput.value = entry.text || '';
      }

      row.querySelectorAll('input').forEach((input) => {
        input.addEventListener('input', () => {
          if (input.classList.contains('is-invalid')) {
            input.classList.remove('is-invalid');
          }
          updateDialogStatusBadgePreview(row);
          syncBadgeRow(row);
        });
      });

      savedRows.set(row, entry ? readBadgeRow(row) : null);
      row.querySelector('[data-dialog-status-apply]').addEventListener('click', () => saveBadgeRow(row));
      row.querySelector('[data-dialog-status-remove]').addEventListener('click', async () => {
        if (!savedRows.get(row)) { row.remove(); return; }
        if (await window.PanelDialogs.confirm('Удалить оформление этого статуса?')) await saveBadgeRow(row, true);
      });
      syncBadgeRow(row);
      updateDialogStatusBadgePreview(row);
      return row;
    }

    function readBadgeRow(row) {
      return { label: row.querySelector('[data-dialog-status-label]').value.trim(), background: row.querySelector('[data-dialog-status-bg]').value.trim(), text: row.querySelector('[data-dialog-status-text]').value.trim() };
    }
    function syncBadgeRow(row) {
      const current = readBadgeRow(row), saved = savedRows.get(row);
      row.querySelector('[data-dialog-status-apply]').hidden = JSON.stringify(current) === JSON.stringify(saved) || (!saved && !current.label && !current.background && !current.text);
    }
    async function saveBadgeRow(row, remove = false) {
      if (row.hasAttribute('aria-busy')) return;
      const value = readBadgeRow(row), previous = savedRows.get(row), error = row.querySelector('[data-dialog-status-error]');
      error.classList.add('d-none');
      if (!remove && (!value.label || [value.background, value.text].some(color => color && !isValidHexColor(color)))) {
        error.textContent = 'Укажите название и корректные HEX-цвета.'; error.classList.remove('d-none'); return;
      }
      const button = row.querySelector(remove ? '[data-dialog-status-remove]' : '[data-dialog-status-apply]'), icon = button.innerHTML;
      row.setAttribute('aria-busy', 'true'); row.querySelectorAll('input,button').forEach(input => { input.disabled = true; });
      button.innerHTML = '<span class="spinner-border spinner-border-sm" aria-hidden="true"></span>';
      try {
        const response = await fetch('/settings', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ dialog_summary_badge_row: { previous: previous?.label || null, expected: previous ? { background: previous.background, text: previous.text } : null, value: remove ? null : value } }) });
        const data = await response.json(); if (!response.ok || data.success !== true) throw new Error(data.error || `Ошибка сохранения (${response.status})`);
        const config = getDialogConfig(); config.summary_badges ||= {}; config.summary_badges.status ||= {};
        if (previous) delete config.summary_badges.status[previous.label.toLowerCase()];
        if (remove) row.remove();
        else { config.summary_badges.status[value.label.toLowerCase()] = { background: value.background, text: value.text }; savedRows.set(row, value); syncBadgeRow(row); }
      } catch (failure) { error.textContent = failure.message || 'Не удалось сохранить статус.'; error.classList.remove('d-none'); }
      finally { row.removeAttribute('aria-busy'); button.innerHTML = icon; row.querySelectorAll('input,button').forEach(input => { input.disabled = window.SettingsPermissions?.canEdit('dialogs') === false; }); }
    }
    function markBadgesSaved(statuses) {
      elements.dialogStatusBadgesList?.querySelectorAll('[data-dialog-status-badge]').forEach(row => {
        const value = readBadgeRow(row), style = statuses[value.label.toLowerCase()];
        if (style && style.background === value.background && style.text === value.text) { savedRows.set(row, value); syncBadgeRow(row); }
      });
    }

    function addDialogStatusBadgeRow(entry) {
      if (!elements.dialogStatusBadgesList) {
        return;
      }
      elements.dialogStatusBadgesList.appendChild(buildDialogStatusBadgeRow(entry));
    }

    function initDialogStatusBadges() {
      if (!elements.dialogStatusBadgesList) {
        return;
      }
      elements.dialogStatusBadgesList.innerHTML = '';
      const normalized = normalizeSummaryBadgeSettings(getDialogConfig().summary_badges);
      const entries = Object.entries(normalized.status || {});
      if (entries.length) {
        entries.forEach(([label, style]) => {
          addDialogStatusBadgeRow({
            label,
            background: style.background || '',
            text: style.text || '',
          });
        });
      } else {
        addDialogStatusBadgeRow();
      }

      if (elements.dialogStatusBadgeAddBtn && !statusBadgeAddBound) {
        elements.dialogStatusBadgeAddBtn.addEventListener('click', () => addDialogStatusBadgeRow());
        statusBadgeAddBound = true;
      }
    }

    function collectDialogSummaryBadges() {
      const errors = [];
      const status = {};
      if (!elements.dialogStatusBadgesList) {
        return { status, errors };
      }
      elements.dialogStatusBadgesList.querySelectorAll('[data-dialog-status-badge]').forEach((row) => {
        const labelInput = row.querySelector('[data-dialog-status-label]');
        const bgInput = row.querySelector('[data-dialog-status-bg]');
        const textInput = row.querySelector('[data-dialog-status-text]');
        const label = labelInput?.value?.trim() || '';
        const bgRaw = bgInput?.value?.trim() || '';
        const textRaw = textInput?.value?.trim() || '';
        if (!label) {
          return;
        }
        let hasError = false;
        if (bgRaw && !isValidHexColor(bgRaw)) {
          bgInput?.classList.add('is-invalid');
          errors.push(`Некорректный цвет фона для статуса «${label}».`);
          hasError = true;
        }
        if (textRaw && !isValidHexColor(textRaw)) {
          textInput?.classList.add('is-invalid');
          errors.push(`Некорректный цвет текста для статуса «${label}».`);
          hasError = true;
        }
        if (hasError) {
          return;
        }
        status[label.toLowerCase()] = {
          background: bgRaw,
          text: textRaw,
        };
      });
      return { status, errors };
    }

    function initialize() {
      initTimeMetricsControls();
      initDialogStatusBadges();
    }

    return {
      collectDialogSummaryBadges,
      markBadgesSaved,
      collectTimeMetricsConfig,
      initialize,
    };
  }

  const api = {
    mount(options = {}) {
      if (window.__settingsDialogMetricsRuntime) {
        return window.__settingsDialogMetricsRuntime;
      }
      const runtime = createRuntime(options);
      runtime.initialize();
      window.__settingsDialogMetricsRuntime = runtime;
      return runtime;
    },
  };

  window.SettingsDialogMetricsRuntime = Object.freeze(api);
}());
