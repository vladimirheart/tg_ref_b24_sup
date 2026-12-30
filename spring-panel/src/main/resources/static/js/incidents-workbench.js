(function () {
  const listNode = document.getElementById('incidentWorkbenchList');
  if (!listNode) {
    return;
  }

  const detailNode = document.getElementById('incidentWorkbenchDetail');
  const detailReasonNode = document.getElementById('incidentWorkbenchDetailReason');
  const errorNode = document.getElementById('incidentWorkbenchError');
  const successNode = document.getElementById('incidentWorkbenchSuccess');
  const listMetaNode = document.getElementById('incidentWorkbenchListMeta');
  const previousPageNode = document.getElementById('incidentWorkbenchPreviousPage');
  const nextPageNode = document.getElementById('incidentWorkbenchNextPage');
  const pageInfoNode = document.getElementById('incidentWorkbenchPageInfo');
  const opsNodes = {
    root: document.getElementById('incidentOpsSummary'),
    meta: document.getElementById('incidentOpsSummaryMeta'),
    active: document.getElementById('incidentOpsActive'),
    critical: document.getElementById('incidentOpsCritical'),
    criticalCard: document.getElementById('incidentOpsCriticalCard'),
    aged: document.getElementById('incidentOpsAged'),
    agedCard: document.getElementById('incidentOpsAgedCard'),
    failedRoutes: document.getElementById('incidentOpsFailedRoutes'),
    failedRoutesCard: document.getElementById('incidentOpsFailedRoutesCard'),
    created24h: document.getElementById('incidentOpsCreated24h'),
    resolved24h: document.getElementById('incidentOpsResolved24h'),
    mtta: document.getElementById('incidentOpsMtta'),
    mttr: document.getElementById('incidentOpsMttr')
  };
  const requestedIncidentId = new URLSearchParams(window.location.search).get('incidentId');
  let pendingInitialIncidentId = /^[1-9]\d{0,18}$/.test(requestedIncidentId || '') ? requestedIncidentId : null;
  const payloadModalElement = document.getElementById('incidentWorkbenchPayloadModal');
  const payloadContentNode = document.getElementById('incidentWorkbenchPayloadContent');
  const payloadModal = payloadModalElement && window.bootstrap ? new window.bootstrap.Modal(payloadModalElement) : null;

  const state = {
    incidents: [],
    page: 1,
    totalPages: 1,
    totalItems: 0,
    listLoading: false,
    listFilters: null,
    selectedIncidentId: null,
    selectedIncident: null,
    transportOverview: null,
    transportOverviewLoadedAt: null,
    transportOverviewFailed: false,

    listRequestSerial: 0,
    detailRequestSerial: 0,
    transportRequestSerial: 0,
    payloadRequestSerial: 0,
    ticketDebugRequestSerial: 0,
    incidentOpsSummaryRequestSerial: 0,

    successHideTimer: null,

	incidentDetailDirty: false,
	incidentDetailDrafts: new Map()
};

  const INCIDENT_STATUS_OPTIONS = Object.freeze([
    { value: 'open', label: 'Открыт' },
    { value: 'acknowledged', label: 'Принят' },
    { value: 'investigating', label: 'В работе' },
    { value: 'resolved', label: 'Решён' },
    { value: 'closed', label: 'Закрыт' }
  ]);

  function incidentStatusLabel(value) {
    const normalized = String(value || '').trim();
    return INCIDENT_STATUS_OPTIONS.find((item) => item.value === normalized)?.label || normalized || '—';
  }
  function parseIncidentPayload(rawValue) {
    if (!rawValue) {
      return null;
    }

    if (typeof rawValue === 'object' && !Array.isArray(rawValue)) {
      return rawValue;
    }

    try {
      const value = JSON.parse(String(rawValue));
      return value && typeof value === 'object' && !Array.isArray(value)
        ? value
        : null;
    } catch (error) {
      return null;
    }
  }

  function latestIncidentPayload(incident, predicate = null) {
    const events = Array.isArray(incident?.events)
      ? incident.events
      : [];

    for (let index = events.length - 1; index >= 0; index -= 1) {
      const payload = parseIncidentPayload(events[index]?.payload_json);
      if (!payload) {
        continue;
      }
      if (!predicate || predicate(payload, events[index])) {
        return payload;
      }
    }

    return null;
  }

  function normalizedIncidentSignalContext(incident) {
    const context = incident?.signal_context;
    return context && typeof context === 'object' && !Array.isArray(context)
      ? context
      : {};
  }

  function credentialRotationSignalContext(incident) {
    const signalType = String(incident?.signal_type || '').trim().toLowerCase();
    if (signalType !== 'credential_rotation') {
      return {};
    }

    const context = normalizedIncidentSignalContext(incident);
    if (Object.keys(context).length) {
      return context;
    }

    const legacyPayload = latestIncidentPayload(
      incident,
      (item) => (
        String(item?.signal_family || '').trim().toLowerCase() === 'credential_rotation' ||
        Object.prototype.hasOwnProperty.call(item, 'incident_reason') ||
        Object.prototype.hasOwnProperty.call(item, 'incident_severity_reason')
      )
    ) || {};

    return {
      family: 'credential_rotation',
      reason: legacyPayload.incident_reason || incident?.summary || '',
      status_label: legacyPayload.incident_status_label || '',
      severity_policy: legacyPayload.incident_severity_policy || '',
      severity_reason: legacyPayload.incident_severity_reason || '',
      next_action: legacyPayload.incident_next_action || '',
      warning_handling: legacyPayload.incident_warning_handling || '',
      escalates_to_workbench: legacyPayload.incident_escalates_to_workbench
    };
  }

  function numericIncidentValue(value) {
    const number = Number(value);
    return Number.isFinite(number) ? number : 0;
  }

  function parseTransportSummary(summary) {
    const result = {};

    String(summary || '')
      .split(',')
      .map((part) => part.trim())
      .filter(Boolean)
      .forEach((part) => {
        const separator = part.indexOf('=');
        if (separator <= 0) {
          return;
        }

        const key = part.slice(0, separator).trim();
        const rawValue = part.slice(separator + 1).trim();

        if (!key) {
          return;
        }

        const number = Number(rawValue);
        result[key] = Number.isFinite(number) ? number : rawValue;
      });

    return result;
  }

  function russianCount(value, one, few, many) {
    const number = Math.abs(Math.trunc(numericIncidentValue(value)));
    const mod100 = number % 100;
    const mod10 = number % 10;

    if (mod100 >= 11 && mod100 <= 14) {
      return `${number} ${many}`;
    }
    if (mod10 === 1) {
      return `${number} ${one}`;
    }
    if (mod10 >= 2 && mod10 <= 4) {
      return `${number} ${few}`;
    }
    return `${number} ${many}`;
  }

  function transportProblemParts(counters) {
    const parts = [];

    const inboundFailed = numericIncidentValue(counters?.inbound_failed);
    const inboundStale = numericIncidentValue(counters?.inbound_stale);
    const outboundFailed = numericIncidentValue(counters?.outbound_failed);
    const outboundBacklog = numericIncidentValue(counters?.outbound_backlog);
    const outboundStale = numericIncidentValue(counters?.outbound_stale);
    const staleCheckpoints = numericIncidentValue(counters?.stale_checkpoints);
    const laggingCheckpoints = numericIncidentValue(counters?.lagging_checkpoints);

    if (inboundFailed > 0) {
      parts.push(
        `${russianCount(inboundFailed, '\u0432\u0445\u043e\u0434\u044f\u0449\u0435\u0435 \u0441\u043e\u0431\u044b\u0442\u0438\u0435', '\u0432\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u044f', '\u0432\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u0439')} \u0437\u0430\u0432\u0435\u0440\u0448\u0438\u043b\u0438\u0441\u044c \u043e\u0448\u0438\u0431\u043a\u043e\u0439`
      );
    }

    if (inboundStale > 0) {
      parts.push(
        `${russianCount(inboundStale, '\u0432\u0445\u043e\u0434\u044f\u0449\u0435\u0435 \u0441\u043e\u0431\u044b\u0442\u0438\u0435', '\u0432\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u044f', '\u0432\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u0439')} \u0437\u0430\u0432\u0438\u0441\u043b\u0438 \u0432 processing \u0431\u043e\u043b\u0435\u0435 15 \u043c\u0438\u043d`
      );
    }

    if (outboundFailed > 0) {
      parts.push(
        `${russianCount(outboundFailed, '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0435\u0435 \u0441\u043e\u0431\u044b\u0442\u0438\u0435', '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u044f', '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u0439')} \u0437\u0430\u0432\u0435\u0440\u0448\u0438\u043b\u0438\u0441\u044c \u043e\u0448\u0438\u0431\u043a\u043e\u0439`
      );
    }

    if (outboundStale > 0) {
      parts.push(
        `${russianCount(outboundStale, '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0435\u0435 \u0441\u043e\u0431\u044b\u0442\u0438\u0435', '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u044f', '\u0438\u0441\u0445\u043e\u0434\u044f\u0449\u0438\u0445 \u0441\u043e\u0431\u044b\u0442\u0438\u0439')} \u0437\u0430\u0432\u0438\u0441\u043b\u0438 \u0432 processing \u0431\u043e\u043b\u0435\u0435 5 \u043c\u0438\u043d`
      );
    }

    if (outboundBacklog >= 100) {
      parts.push(
        `\u043e\u0447\u0435\u0440\u0435\u0434\u044c \u043d\u0430 \u043e\u0442\u043f\u0440\u0430\u0432\u043a\u0443 \u2014 ${russianCount(outboundBacklog, '\u0441\u043e\u0431\u044b\u0442\u0438\u0435', '\u0441\u043e\u0431\u044b\u0442\u0438\u044f', '\u0441\u043e\u0431\u044b\u0442\u0438\u0439')}`
      );
    }

    if (staleCheckpoints > 0) {
      parts.push(
        `${russianCount(staleCheckpoints, 'checkpoint', 'checkpoint', 'checkpoint')} \u0444\u043e\u043d\u043e\u0432\u044b\u0445 \u043e\u0431\u0440\u0430\u0431\u043e\u0442\u0447\u0438\u043a\u043e\u0432 \u043f\u0440\u043e\u0441\u0440\u043e\u0447\u0435\u043d\u044b`
      );
    }

    if (laggingCheckpoints > 0) {
      parts.push(
        `${russianCount(laggingCheckpoints, 'worker', 'worker', 'worker')} \u043e\u0442\u0441\u0442\u0430\u044e\u0442 \u043e\u0442 source cursor`
      );
    }

    return parts;
  }

  function joinIncidentProblems(parts) {
    const clean = Array.isArray(parts)
      ? parts.map((item) => String(item || '').trim()).filter(Boolean)
      : [];

    if (!clean.length) {
      return '';
    }

    return `${clean.join('; ')}.`;
  }

  function transportIncidentCause(incident) {
    const signalKey = String(incident?.signal_key || '').trim().toLowerCase();
    const summaryCounters = parseTransportSummary(incident?.summary);

    if (signalKey === 'panel-rabbitmq-bridge') {
      const problems = transportProblemParts(summaryCounters);
      if (problems.length) {
        return joinIncidentProblems(problems);
      }
    }

    if (signalKey === 'panel-transport-sustained-pressure') {
      const payload = latestIncidentPayload(
        incident,
        (item) => (
          Object.prototype.hasOwnProperty.call(item, 'latest_summary') ||
          Object.prototype.hasOwnProperty.call(item, 'unhealthy_streak') ||
          Object.prototype.hasOwnProperty.call(item, 'critical_streak')
        )
      ) || {};

      const counters = parseTransportSummary(payload.latest_summary);
      const problems = transportProblemParts(counters);
      const unhealthyStreak = numericIncidentValue(payload.unhealthy_streak);
      const criticalStreak = numericIncidentValue(payload.critical_streak);

      let prefix = '';
      if (unhealthyStreak >= 3) {
        prefix = `${russianCount(unhealthyStreak, '\u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0430', '\u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0438', '\u043f\u0440\u043e\u0432\u0435\u0440\u043e\u043a')} \u043f\u043e\u0434\u0440\u044f\u0434 \u0441\u0438\u0441\u0442\u0435\u043c\u0430 \u0444\u0438\u043a\u0441\u0438\u0440\u0443\u0435\u0442 \u043f\u0440\u043e\u0431\u043b\u0435\u043c\u0443`;
      } else if (criticalStreak >= 2) {
        prefix = `${russianCount(criticalStreak, '\u043a\u0440\u0438\u0442\u0438\u0447\u0435\u0441\u043a\u0430\u044f \u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0430', '\u043a\u0440\u0438\u0442\u0438\u0447\u0435\u0441\u043a\u0438\u0435 \u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0438', '\u043a\u0440\u0438\u0442\u0438\u0447\u0435\u0441\u043a\u0438\u0445 \u043f\u0440\u043e\u0432\u0435\u0440\u043e\u043a')} \u043f\u043e\u0434\u0440\u044f\u0434`;
      }

      if (problems.length && prefix) {
        return `${prefix}: ${joinIncidentProblems(problems)}`;
      }
      if (problems.length) {
        return joinIncidentProblems(problems);
      }
      if (prefix) {
        return `${prefix}.`;
      }
    }

    if (signalKey === 'panel-runtime-checkpoints') {
      const payload = latestIncidentPayload(incident) || {};
      const staleCount = numericIncidentValue(payload.stale_checkpoint_count);
      const laggingCount = numericIncidentValue(payload.lagging_checkpoint_count);
      const parts = [];

      if (staleCount > 0) {
        parts.push(
          `${russianCount(staleCount, 'checkpoint', 'checkpoint', 'checkpoint')} \u0444\u043e\u043d\u043e\u0432\u044b\u0445 \u043e\u0431\u0440\u0430\u0431\u043e\u0442\u0447\u0438\u043a\u043e\u0432 \u043d\u0435 \u043e\u0431\u043d\u043e\u0432\u043b\u044f\u044e\u0442\u0441\u044f \u0432\u043e\u0432\u0440\u0435\u043c\u044f`
        );
      }
      if (laggingCount > 0) {
        parts.push(
          `${russianCount(laggingCount, 'worker', 'worker', 'worker')} \u043e\u0442\u0441\u0442\u0430\u044e\u0442 \u043e\u0442 \u0432\u0445\u043e\u0434\u044f\u0449\u0435\u0433\u043e \u043f\u043e\u0442\u043e\u043a\u0430`
        );
      }
      if (parts.length) {
        return joinIncidentProblems(parts);
      }
    }

    if (signalKey.startsWith('panel-runtime-checkpoints/')) {
      const payload = latestIncidentPayload(
        incident,
        (item) => (
          Object.prototype.hasOwnProperty.call(item, 'worker_key') ||
          Object.prototype.hasOwnProperty.call(item, 'worker_label')
        )
      ) || {};

      const workerLabel = String(
        payload.worker_label ||
        payload.worker_key ||
        signalKey.slice('panel-runtime-checkpoints/'.length)
      ).trim();

      const ageMinutes = numericIncidentValue(payload.age_minutes);
      const staleThreshold = numericIncidentValue(payload.stale_threshold_minutes);
      const cursorLag = numericIncidentValue(payload.cursor_lag);
      const lagThreshold = numericIncidentValue(payload.lag_alert_threshold);
      const unhealthyStreak = numericIncidentValue(payload.unhealthy_streak);
      const parts = [];

      if (ageMinutes > 0 && staleThreshold > 0 && ageMinutes > staleThreshold) {
        parts.push(
          `checkpoint \u043d\u0435 \u043e\u0431\u043d\u043e\u0432\u043b\u044f\u043b\u0441\u044f ${russianCount(ageMinutes, '\u043c\u0438\u043d\u0443\u0442\u0443', '\u043c\u0438\u043d\u0443\u0442\u044b', '\u043c\u0438\u043d\u0443\u0442')} \u043f\u0440\u0438 \u043f\u043e\u0440\u043e\u0433\u0435 ${staleThreshold} \u043c\u0438\u043d`
        );
      }

      if (cursorLag > 0) {
        parts.push(
          `\u043e\u0442\u0441\u0442\u0430\u0432\u0430\u043d\u0438\u0435 \u043e\u0442 source cursor \u2014 ${cursorLag}${lagThreshold > 0 ? `, \u043f\u043e\u0440\u043e\u0433 ${lagThreshold}` : ''}`
        );
      }

      if (unhealthyStreak >= 3) {
        parts.push(
          `\u043f\u0440\u043e\u0431\u043b\u0435\u043c\u0430 \u0434\u0435\u0440\u0436\u0438\u0442\u0441\u044f ${russianCount(unhealthyStreak, '\u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0443', '\u043f\u0440\u043e\u0432\u0435\u0440\u043a\u0438', '\u043f\u0440\u043e\u0432\u0435\u0440\u043e\u043a')} \u043f\u043e\u0434\u0440\u044f\u0434`
        );
      }

      if (parts.length) {
        return `${workerLabel}: ${joinIncidentProblems(parts)}`;
      }
    }

    return '';
  }

  function incidentCauseText(incident) {
    if (!incident || typeof incident !== 'object') {
      return '';
    }
    if (window.IncidentDescriptions) return window.IncidentDescriptions.describe(incident).title;

    const signalType = String(incident.signal_type || '').trim().toLowerCase();
    const summary = String(incident.summary || '').trim();
    const description = String(incident.description || '').trim();
    const title = String(incident.title || '').trim();

    if (signalType === 'credential_rotation') {
      const credentialContext = credentialRotationSignalContext(incident);
      const credentialCause = String(credentialContext.reason || credentialContext.status_label || '').trim();
      if (credentialCause) {
        return credentialCause;
      }
    }
    if (signalType === 'integration_transport') {
      const factualCause = transportIncidentCause(incident);
      if (factualCause) {
        return factualCause;
      }
    }

    if (summary) {
      return summary;
    }

    if (description) {
      const firstLine = description
        .split(/\r?\n/)
        .map((line) => line.trim())
        .find(Boolean);

      if (firstLine) {
        return firstLine;
      }
    }

    return title;
  }

  function renderIncidentHeaderReason(incident) {
    if (!detailReasonNode) return;

    const cause = incidentCauseText(incident);
    if (!cause) {
      detailReasonNode.textContent = '';
      detailReasonNode.classList.add('d-none');
      detailReasonNode.removeAttribute('title');
      return;
    }

    detailReasonNode.textContent = `\u041f\u0440\u0438\u0447\u0438\u043d\u0430: ${cause}`;
    detailReasonNode.setAttribute('title', cause);
    detailReasonNode.classList.remove('d-none');
  }
  function renderIncidentStatusOptions(currentStatus) {
    return INCIDENT_STATUS_OPTIONS.map((item) => `
      <option value="${escapeHtml(item.value)}" ${item.value === currentStatus ? 'selected' : ''}>${escapeHtml(item.label)}</option>
    `).join('');
  }

  const filterNodes = {
    query: document.getElementById('incidentWorkbenchQuery'),
    status: document.getElementById('incidentWorkbenchStatusFilter'),
    severity: document.getElementById('incidentWorkbenchSeverityFilter'),
    signalType: document.getElementById('incidentWorkbenchSignalTypeFilter'),
    limit: document.getElementById('incidentWorkbenchLimitFilter')
  };

  const createNodes = {
    title: document.getElementById('incidentCreateTitle'),
    summary: document.getElementById('incidentCreateSummary'),
    severity: document.getElementById('incidentCreateSeverity'),
    status: document.getElementById('incidentCreateStatus'),
    owner: document.getElementById('incidentCreateOwner'),
    source: document.getElementById('incidentCreateSource'),
    relationType: document.getElementById('incidentCreateRelationType'),
    relationKey: document.getElementById('incidentCreateRelationKey'),
    watchers: document.getElementById('incidentCreateWatchers')
  };

  // Hidden scalar values preserve CR/LF; their value attribute changes on selection.
  // Keep the create form's initial default for native reset and successful submit.
  const createOwnerDefault = createNodes.owner?.defaultValue || '';
  document.getElementById('incidentCreateForm')?.addEventListener('reset', () => {
    if (createNodes.owner) createNodes.owner.value = createOwnerDefault;
  });

  const transportNodes = {
		pane:
			document.getElementById(
				'incidentWorkbenchTransportPane'
			),

		status:
			document.getElementById(
				'transportWorkbenchStatus'
			),

		inboundList:
			document.getElementById(
				'transportWorkbenchInboundList'
			),
    outboundList: document.getElementById('transportWorkbenchOutboundList'),
    checkpointList: document.getElementById('transportWorkbenchCheckpointList'),
    incidentList: document.getElementById('transportWorkbenchIncidentList'),
    alertList: document.getElementById('transportWorkbenchAlertList'),
    operationList: document.getElementById('transportWorkbenchOperationList'),
    ticketDebug: document.getElementById('transportWorkbenchTicketDebug'),
    ticketId: document.getElementById('transportWorkbenchTicketId'),
    inboundFailed: document.getElementById('transportMetricInboundFailed'),
    inboundStale: document.getElementById('transportMetricInboundStale'),
    outboundFailed: document.getElementById('transportMetricOutboundFailed'),
    outboundBacklog: document.getElementById('transportMetricOutboundBacklog'),
    checkpointStale: document.getElementById('transportMetricCheckpointStale'),
    recentOps: document.getElementById('transportMetricRecentOps'),
    incidentCount: document.getElementById('transportMetricIncidentCount')
  };

  function csrfHeaders() {
    const token = document.querySelector('meta[name="_csrf"]')?.getAttribute('content') || '';
    const headerName = document.querySelector('meta[name="_csrf_header"]')?.getAttribute('content') || 'X-CSRF-TOKEN';
    return token ? { [headerName]: token } : {};
  }

  async function requestJson(url, options = {}) {
    const {
        headers: optionHeaders = {},
        ...requestOptions
    } = options || {};

    const response = await fetch(url, {
        ...requestOptions,

        credentials: 'same-origin',

        headers: {
            'Accept': 'application/json',
            ...csrfHeaders(),
            ...optionHeaders
        }
    }).catch(error => { throw window.PanelErrors?.network(error, { mutating: String(requestOptions.method || 'GET').toUpperCase() !== 'GET' }) || error; });

    if (window.PanelErrors) return window.PanelErrors.read(response, { mutating: String(requestOptions.method || 'GET').toUpperCase() !== 'GET' });
    if (!response.ok) {
        let message =
			`Ошибка запроса: HTTP ${response.status}`;

        try {
            const payload = await response.json();

            message =
                payload?.message ||
                payload?.error ||
                message;
        } catch (error) {
            // Оставляем fallback message.
        }

        throw new Error(message);
    }

    return response.json();
}

  function clearSuccessHideTimer() {
		if (!state.successHideTimer) {
			return;
		}

		window.clearTimeout(
			state.successHideTimer
		);

		state.successHideTimer = null;
	}

	function showError(message) {
		if (!errorNode) {
			return;
		}

		clearSuccessHideTimer();

		errorNode.textContent =
			String(message || 'Неизвестная ошибка');

		errorNode.classList.remove('d-none');

		successNode?.classList.add('d-none');
	}

	function showSuccess(message) {
		if (!successNode) {
			return;
		}

		clearSuccessHideTimer();

		successNode.textContent =
			String(message || 'Готово');

		successNode.classList.remove('d-none');

		errorNode?.classList.add('d-none');

		state.successHideTimer =
			window.setTimeout(() => {
				successNode.classList.add(
					'd-none'
				);

				state.successHideTimer = null;
			}, 3500);
	}
	async function runButtonAction(
		button,
		action
	) {
		if (
			!(button instanceof HTMLButtonElement) ||
			button.dataset.actionPending === 'true'
		) {
			return;
		}

		button.dataset.actionPending = 'true';

		button.setAttribute(
			'aria-disabled',
			'true'
		);

		button.setAttribute(
			'aria-busy',
			'true'
		);

		button.classList.add('disabled');

		try {
			await action();
		} finally {
			// Dynamic controls могут уже исчезнуть
			// после renderIncidentDetail /
			// renderTransportOverview.
			if (button.isConnected) {
				delete button.dataset.actionPending;

				button.removeAttribute(
					'aria-disabled'
				);

				button.removeAttribute(
					'aria-busy'
				);

				button.classList.remove(
					'disabled'
				);
			}
		}
	}
  function clearFeedback() {
    errorNode?.classList.add('d-none');
  }

  function exactIncidentIdentity(value) {
    const raw = value == null ? '' : String(value);
    return raw.trim() ? raw : '';
  }

  function exactLegacyTicketId(value) {
    const raw = value == null ? '' : String(value);
    return raw.trim() ? raw : '';
  }

  function escapeHtml(value) {
    return String(value ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function badgeClass(status) {
    switch (String(status || '').toLowerCase()) {
      case 'critical':
      case 'failed':
      case 'stale':
      case 'closed':
        return 'text-bg-danger';
      case 'high':
      case 'warning':
      case 'investigating':
      case 'processing':
        return 'text-bg-warning';
      case 'resolved':
      case 'published':
      case 'delivered':
      case 'healthy':
      case 'ok':
      case 'success':
        return 'text-bg-success';
      case 'acknowledged':
      case 'queued':
        return 'text-bg-info';
      default:
        return 'text-bg-secondary';
    }
  }

  function splitCommaList(value) {
    return String(value || '')
      .split(/[,\n;]+/)
      .map((item) => item.trim())
      .filter(Boolean);
  }

  function formatDate(value) {
    if (!value) {
        return '—';
    }

    const date =
        new Date(value);

    if (
        Number.isNaN(
            date.getTime()
        )
    ) {
        return String(value);
    }

    return date.toLocaleString('ru-RU');
}

  function selectedIncident() {
    return state.incidents.find((item) => Number(item.id) === Number(state.selectedIncidentId)) || null;
  }

function isIncidentStillSelected(incidentId) {
    const normalizedIncidentId =
        String(incidentId || '').trim();

    if (!normalizedIncidentId) {
        return false;
    }

    return (
        String(state.selectedIncidentId || '') ===
        normalizedIncidentId
    );
}

async function refreshIncidentIfStillSelected(
    incidentId
) {
    if (!isIncidentStillSelected(incidentId)) {
        return;
    }

    await loadIncidentDetail(incidentId);
}

const INCIDENT_DETAIL_FIELD_IDS = [
    'incidentDetailTitle',
    'incidentDetailSummary',
    'incidentDetailSeverity',
    'incidentDetailOwner',
    'incidentDetailSource',
    'incidentDetailDescription'
];

function isIncidentDetailField(element) {
    return (
        element instanceof Element &&
        INCIDENT_DETAIL_FIELD_IDS.includes(
            element.id
        )
    );
}

function captureIncidentDetailDraft(
    incidentId
) {
    if (!state.incidentDetailDirty) {
        return null;
    }

    const normalizedIncidentId =
        String(incidentId || '').trim();

    if (
        !normalizedIncidentId ||
        String(state.selectedIncidentId || '') !==
            normalizedIncidentId
    ) {
        return null;
    }

    const values = {};

    INCIDENT_DETAIL_FIELD_IDS.forEach(
        (fieldId) => {
            const field =
                document.getElementById(fieldId);

            if (
                field instanceof HTMLInputElement ||
                field instanceof HTMLTextAreaElement ||
                field instanceof HTMLSelectElement
            ) {
                values[fieldId] =
                    field.value;
            }
        }
    );

    return {
        incidentId: normalizedIncidentId,
        values
    };
}

function restoreIncidentDetailDraft(draft) {
    if (
        !draft ||
        String(state.selectedIncidentId || '') !==
            String(draft.incidentId || '')
    ) {
        return;
    }

    Object.entries(
        draft.values || {}
    ).forEach(([fieldId, value]) => {
        const field =
            document.getElementById(fieldId);

        if (
            field instanceof HTMLInputElement ||
            field instanceof HTMLTextAreaElement ||
            field instanceof HTMLSelectElement
        ) {
            field.value =
                String(value ?? '');
        }
    });

    state.incidentDetailDirty = true;
}

function rememberCurrentIncidentDetailDraft() {
    const incidentId =
        String(
            state.selectedIncidentId || ''
        ).trim();

    if (!incidentId) {
        return;
    }

    const draft =
        captureIncidentDetailDraft(
            incidentId
        );

    if (!draft) {
        return;
    }

    state.incidentDetailDrafts.set(
        incidentId,
        draft
    );
}

function storedIncidentDetailDraft(
    incidentId
) {
    const normalizedIncidentId =
        String(incidentId || '').trim();

    if (!normalizedIncidentId) {
        return null;
    }

    return (
        state.incidentDetailDrafts.get(
            normalizedIncidentId
        ) || null
    );
}

function clearStoredIncidentDetailDraft(
    incidentId
) {
    const normalizedIncidentId =
        String(incidentId || '').trim();

    if (!normalizedIncidentId) {
        return;
    }

    state.incidentDetailDrafts.delete(
        normalizedIncidentId
    );
}

function getIncidentDetailFocusKey(
    element
) {
    if (
        !(element instanceof Element) ||
        !detailNode.contains(element)
    ) {
        return '';
    }

    if (element.id) {
        return `id:${element.id}`;
    }

    const employeeSource = element.closest('.employee-picker')?.querySelector('[data-employee-source]');
    if (employeeSource?.id) {
        return `id:${employeeSource.id}`;
    }

    const removeWatcherButton =
        element.closest(
            '[data-incident-remove-watcher]'
        );

    if (removeWatcherButton) {
        return (
            'watcher-remove:' +
            (
                removeWatcherButton.getAttribute(
                    'data-incident-remove-watcher'
                ) || ''
            )
        );
    }

    const redeliverRouteButton =
        element.closest(
            '[data-incident-redeliver-route]'
        );

    if (redeliverRouteButton) {
        return (
            'route-redeliver:' +
            (
                redeliverRouteButton.getAttribute(
                    'data-incident-redeliver-route'
                ) || ''
            )
        );
    }

    return '';
}

function restoreIncidentDetailFocus(
    focusKey
) {
    if (!focusKey) {
        return;
    }

    window.requestAnimationFrame(() => {
        let target = null;

        if (focusKey.startsWith('id:')) {
            target =
                document.getElementById(
                    focusKey.slice(3)
                );
        }

        if (
            !target &&
            focusKey.startsWith(
                'watcher-remove:'
            )
        ) {
            const watcherIdentity =
                focusKey.slice(
                    'watcher-remove:'.length
                );

            target = Array.from(
                detailNode.querySelectorAll(
                    '[data-incident-remove-watcher]'
                )
            ).find(
                (item) =>
                    item.getAttribute(
                        'data-incident-remove-watcher'
                    ) === watcherIdentity
            ) || null;

            // После удаления конкретной кнопки
            // уже нет — возвращаем пользователя
            // к полю добавления watcher.
            if (!target) {
                target =
                    document.getElementById(
                        'incidentWatcherInput'
                    );
            }
        }

        if (
            !target &&
            focusKey.startsWith(
                'route-redeliver:'
            )
        ) {
            const routeId =
                focusKey.slice(
                    'route-redeliver:'.length
                );

            target = Array.from(
                detailNode.querySelectorAll(
                    '[data-incident-redeliver-route]'
                )
            ).find(
                (item) =>
                    item.getAttribute(
                        'data-incident-redeliver-route'
                    ) === routeId
            ) || null;

            if (!target) {
                target =
                    document.getElementById(
                        'incidentRouteTarget'
                    );
            }
        }

        if (
            target instanceof HTMLElement &&
            detailNode.contains(target)
        ) {
            const focusTarget = target.matches('[data-employee-source]')
                ? target.closest('.employee-picker')?.querySelector('.employee-picker__trigger')
                : target;
            focusTarget?.focus({
                preventScroll: true
            });
        }
    });
}

  function formatMetricNumber(value) {
    const number = Number(value);
    return Number.isFinite(number) ? String(number) : '—';
  }

  function formatMetricMinutes(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) {
      return '—';
    }
    if (number < 60) {
      return `${number.toLocaleString('ru-RU', { maximumFractionDigits: 1 })} мин`;
    }
    const hours = number / 60;
    return `${hours.toLocaleString('ru-RU', { maximumFractionDigits: 1 })} ч`;
  }

  function toggleOpsAlert(card, active) {
    card?.classList.toggle('is-active', Boolean(active));
  }

  function renderIncidentOpsSummary(payload) {
    if (!opsNodes.root) {
      return;
    }

    const active = Number(payload?.active_count || 0);
    const critical = Number(payload?.critical_active_count || 0);
    const aged = Number(payload?.aged_open_count || 0);
    const failedRoutes = Number(payload?.failed_route_count || 0);

    if (opsNodes.active) opsNodes.active.textContent = formatMetricNumber(active);
    if (opsNodes.critical) opsNodes.critical.textContent = formatMetricNumber(critical);
    if (opsNodes.aged) opsNodes.aged.textContent = formatMetricNumber(aged);
    if (opsNodes.failedRoutes) opsNodes.failedRoutes.textContent = formatMetricNumber(failedRoutes);
    if (opsNodes.created24h) opsNodes.created24h.textContent = formatMetricNumber(payload?.created_24h_count);
    if (opsNodes.resolved24h) opsNodes.resolved24h.textContent = formatMetricNumber(payload?.resolved_24h_count);
    if (opsNodes.mtta) opsNodes.mtta.textContent = formatMetricMinutes(payload?.avg_ack_minutes_7d);
    if (opsNodes.mttr) opsNodes.mttr.textContent = formatMetricMinutes(payload?.avg_resolve_minutes_7d);

    toggleOpsAlert(opsNodes.criticalCard, critical > 0);
    toggleOpsAlert(opsNodes.agedCard, aged > 0);
    toggleOpsAlert(opsNodes.failedRoutesCard, failedRoutes > 0);

    if (opsNodes.meta) {
      const days = Number(payload?.duration_window_days || 7);
      const ackSamples = Number(payload?.ack_sample_count_7d || 0);
      const resolveSamples = Number(payload?.resolve_sample_count_7d || 0);
      opsNodes.meta.textContent = `Обновлено ${formatDate(payload?.generated_at)} · средние за ${days} дн. · выборка ${ackSamples}/${resolveSamples}`;
    }
  }

  async function loadIncidentOpsSummary() {
    if (!opsNodes.root) {
      return;
    }

    const requestSerial = ++state.incidentOpsSummaryRequestSerial;
    opsNodes.root.setAttribute('aria-busy', 'true');
    try {
      const payload = await requestJson('/api/incidents/ops-summary');
      if (requestSerial !== state.incidentOpsSummaryRequestSerial) {
        return;
      }
      renderIncidentOpsSummary(payload);
    } catch (error) {
      if (requestSerial !== state.incidentOpsSummaryRequestSerial) {
        return;
      }
      if (opsNodes.meta) {
        opsNodes.meta.textContent = `Сводка временно недоступна: ${error.message}`;
      }
    } finally {
      if (requestSerial === state.incidentOpsSummaryRequestSerial) {
        opsNodes.root.removeAttribute('aria-busy');
      }
    }
  }

  function renderIncidentPaging() {
    if (previousPageNode) previousPageNode.disabled = state.listLoading || state.page <= 1;
    if (nextPageNode) nextPageNode.disabled = state.listLoading || state.page >= state.totalPages;
    if (pageInfoNode) pageInfoNode.textContent = `${state.page} / ${state.totalPages}`;
  }

  async function loadIncidents({ page = state.page, applyFilters = false, refreshOps = true, refreshDetail = true } = {}) {
    if (refreshOps) void loadIncidentOpsSummary();
    const requestSerial = ++state.listRequestSerial;
    if (applyFilters || !state.listFilters) {
      const filters = new URLSearchParams();
      for (const [key, node] of [['query', filterNodes.query], ['status', filterNodes.status], ['severity', filterNodes.severity], ['signal_type', filterNodes.signalType]]) {
        if (node?.value.trim()) filters.set(key, node.value.trim());
      }
      filters.set('page_size', filterNodes.limit?.value || '20');
      state.listFilters = filters.toString();
      page = 1;
    }
    const params = new URLSearchParams(state.listFilters);
    params.set('page', String(page));
    clearFeedback();
    state.listLoading = true;
    listNode.setAttribute('aria-busy', 'true');
    listMetaNode.textContent = 'Загрузка...';
    renderIncidentPaging();
    let selectionChanged = false;
    try {
      const payload = await requestJson(`/api/incidents?${params.toString()}`);
      if (requestSerial !== state.listRequestSerial) return;
      state.incidents = Array.isArray(payload?.items) ? payload.items : [];
      const paging = payload?.pagination || {};
      state.page = Math.max(1, Number(paging.page) || Number(page) || 1);
      state.totalPages = Math.max(1, Number(paging.total_pages) || 1);
      state.totalItems = Math.max(0, Number(payload?.total) || state.incidents.length);
      const previousSelection = state.selectedIncidentId;
      if (pendingInitialIncidentId) {
        state.selectedIncidentId = pendingInitialIncidentId;
        pendingInitialIncidentId = null;
      } else if (!state.selectedIncidentId) {
        state.selectedIncidentId = state.incidents[0]?.id || null;
      }
      selectionChanged = String(previousSelection) !== String(state.selectedIncidentId);
      renderIncidentList();
      const size = Number(paging.page_size) || Number(params.get('page_size')) || 20;
      const first = state.totalItems ? (state.page - 1) * size + 1 : 0;
      const last = first ? first + state.incidents.length - 1 : 0;
      listMetaNode.textContent = `Показано ${first}–${last} из ${state.totalItems}`;
    } catch (error) {
      if (requestSerial !== state.listRequestSerial) return;
      listMetaNode.textContent = 'Не удалось загрузить список инцидентов';
      throw error;
    } finally {
      if (requestSerial === state.listRequestSerial) {
        state.listLoading = false;
        listNode.setAttribute('aria-busy', 'false');
        renderIncidentPaging();
      }
    }
    if (requestSerial !== state.listRequestSerial) return;
    if (state.selectedIncidentId && (selectionChanged || refreshDetail)) {
      await loadIncidentDetail(state.selectedIncidentId);
    } else if (!state.selectedIncidentId) {
      state.selectedIncident = null;
      renderIncidentDetail();
    }
  }

  function renderIncidentList() {
    const focusedTrigger =
        document.activeElement instanceof Element
            ? document.activeElement.closest(
                '.incident-list-row-button'
            )
            : null;

    const focusedIncidentId =
        focusedTrigger
            ?.closest('[data-incident-id]')
            ?.getAttribute('data-incident-id') || '';

    if (!state.incidents.length) {
        listNode.innerHTML =
            '<tr><td colspan="4" class="text-center text-muted py-4">Incidents не найдены</td></tr>';
        return;
    }

    listNode.innerHTML = state.incidents.map((item) => {
      const explanation = window.IncidentDescriptions?.describe(item) || item;
      return `
      <tr class="incident-list-row ${Number(item.id) === Number(state.selectedIncidentId) ? 'is-active' : ''}" data-incident-id="${escapeHtml(item.id)}">
        <td>
			<button
				type="button"
				class="incident-list-row-button"
				aria-label="Открыть инцидент ${escapeHtml(item.incident_key || '')}: ${escapeHtml(explanation.title || '')}"
				aria-current="${
					Number(item.id) === Number(state.selectedIncidentId)
						? 'true'
						: 'false'
				}"
			>
			<span class="d-block fw-semibold">
			  ${escapeHtml(item.incident_key || '—')}
			</span>
			<span class="d-block">
			  ${escapeHtml(explanation.title || '')}
			</span>
			<span class="d-block small text-muted">
			  ${escapeHtml(explanation.listSummary || explanation.summary || '')}
			</span>
		  </button>
		</td>
        <td><span class="badge ${badgeClass(item.severity)}">${escapeHtml(incidentSeverityLabel(item.severity))}</span></td>
        <td><span class="badge ${badgeClass(item.status)}">${escapeHtml(incidentStatusLabel(item.status))}</span></td>
        <td class="small text-muted">${window.iguanaUiTime?.renderDateTime(item.updated_at, { fallback: formatDate(item.updated_at) }) || escapeHtml(formatDate(item.updated_at))}</td>
      </tr>
    `;
    }).join('');
		if (focusedIncidentId) {
		window.requestAnimationFrame(() => {
			const nextRow = Array.from(
				listNode.querySelectorAll('[data-incident-id]')
			).find(
				(row) =>
					row.getAttribute('data-incident-id') ===
					focusedIncidentId
			);

			const nextTrigger =
				nextRow?.querySelector(
					'.incident-list-row-button'
				);

			if (nextTrigger) {
				nextTrigger.focus({
					preventScroll: true
				});
			}
		});
	}
  }

  async function loadIncidentDetail(incidentId) {
    const normalizedIncidentId =
        String(incidentId || '').trim();

    if (!normalizedIncidentId) {
        return;
    }

    const requestSerial =
    ++state.detailRequestSerial;

	// Сначала сохраняем draft того incident,
	// который открыт прямо сейчас.
	rememberCurrentIncidentDetailDraft();

	state.incidentDetailDirty = false;

	// Теперь берём draft того incident,
	// который собираемся открыть.
	const detailDraft =
		storedIncidentDetailDraft(
			normalizedIncidentId
		);

	const detailFocusKey =
		getIncidentDetailFocusKey(
			document.activeElement
		);

	state.selectedIncidentId =
		normalizedIncidentId;

	detailNode.dataset.incidentId =
		normalizedIncidentId;

	// Старый detail больше нельзя использовать для действий,
	// пока загружается новый incident.
	state.selectedIncident = null;
    renderIncidentHeaderReason(null);

    renderIncidentList();

    detailNode.setAttribute(
        'aria-busy',
        'true'
    );

    // Во время запроса короткий loading placeholder не должен обрезать scrollHeight страницы.
    detailNode.style.minHeight = `${Math.ceil(detailNode.getBoundingClientRect().height)}px`;
    detailNode.innerHTML =
        '<div class="text-muted" role="status">Загрузка incident...</div>';

    try {
        const payload = await requestJson(
            `/api/incidents/${encodeURIComponent(normalizedIncidentId)}`
        );

        const isCurrentRequest =
            requestSerial === state.detailRequestSerial &&
            String(state.selectedIncidentId) ===
                normalizedIncidentId;

        if (!isCurrentRequest) {
            return;
        }

        state.selectedIncident =
			payload?.incident || null;

		renderIncidentDetail();

		restoreIncidentDetailDraft(
			detailDraft
		);

		restoreIncidentDetailFocus(
			detailFocusKey
		);
    } catch (error) {
        const isCurrentRequest =
            requestSerial === state.detailRequestSerial &&
            String(state.selectedIncidentId) ===
                normalizedIncidentId;

        // Ошибка старого запроса уже не относится
        // к текущему выбранному incident.
        if (!isCurrentRequest) {
            return;
        }

        state.selectedIncident = null;

        detailNode.innerHTML =
            '<div class="text-danger">Не удалось загрузить incident.</div>';

        throw error;
    } finally {
        const isCurrentRequest =
            requestSerial === state.detailRequestSerial &&
            String(state.selectedIncidentId) ===
                normalizedIncidentId;

        if (isCurrentRequest) {
            detailNode.setAttribute(
                'aria-busy',
                'false'
            );
            window.requestAnimationFrame(() => {
                if (requestSerial === state.detailRequestSerial) detailNode.style.minHeight = '';
            });
        }
    }
}

  function renderKeyValue(label, value) {
    return `<div class="incident-surface-item"><div class="small text-muted mb-1">${escapeHtml(label)}</div><div>${escapeHtml(value || '—')}</div></div>`;
  }

  function actorMarkup(actor, userId) {
    return (actor || userId) && window.EmployeeProfiles ? window.EmployeeProfiles.actor({ userId, username: actor }) : escapeHtml(actor || 'system');
  }

  function renderMetadataRow(label, value, employee = false) {
    return `
      <div class="incident-metadata-row">
        <div class="incident-metadata-label">${escapeHtml(label)}</div>
        <div class="incident-metadata-value">${employee ? actorMarkup(value) : escapeHtml(value || '\u2014')}</div>
      </div>
    `;
  }
  function renderCredentialRotationSignalContext(incident) {
    if (String(incident?.signal_type || '').trim().toLowerCase() !== 'credential_rotation') {
      return '';
    }

    const context = credentialRotationSignalContext(incident);
    const reason = String(context.reason || context.status_label || incident?.summary || '').trim();
    const severityReason = String(context.severity_reason || '').trim();
    const severityPolicy = String(context.severity_policy || '').trim();
    const nextAction = String(context.next_action || '').trim();
    const warningHandling = String(context.warning_handling || '').trim();

    const policyText = [severityPolicy, warningHandling]
      .filter(Boolean)
      .filter((value, index, values) => values.indexOf(value) === index)
      .join(' ');

    return `
      <section class="card incident-signal-context-card mb-3" data-incident-signal-context="credential_rotation">
        <div class="card-header d-flex flex-wrap justify-content-between align-items-center gap-2">
          <strong>Почему появился инцидент</strong>
          <span class="badge text-bg-danger">Ротация секрета</span>
        </div>
        <div class="card-body">
          <div class="incident-signal-context-grid">
            <div class="incident-signal-context-item">
              <div class="incident-signal-context-label">Причина</div>
              <div class="incident-signal-context-value">${escapeHtml(reason || 'Причина не определена')}</div>
            </div>
            <div class="incident-signal-context-item">
              <div class="incident-signal-context-label">Сохранённая оценка мониторинга (не ручной приоритет)</div>
              <div class="incident-signal-context-value">${escapeHtml(severityReason || 'Критичность определена реестром ротации секретов.')}</div>
            </div>
            <div class="incident-signal-context-item">
              <div class="incident-signal-context-label">Что сделать</div>
              <div class="incident-signal-context-value">${escapeHtml(nextAction || 'Откройте аналитику ротации секретов и проверьте источник, срок действия и владельца секрета.')}</div>
            </div>
          </div>
          ${policyText ? `
            <div class="incident-signal-context-policy">
              <strong>Политика критичности:</strong>
              ${escapeHtml(policyText)}
            </div>
          ` : ''}
        </div>
      </section>
    `;
  }

  function incidentSeverityLabel(value) {
    return ({ critical: 'Критический', high: 'Высокий', medium: 'Средний', low: 'Низкий' })[value] || value || '—';
  }

  function renderIncidentExplanation(incident) {
    const info = window.IncidentDescriptions?.describe(incident);
    if (!info) return '';
    const compactCounters = transportNodes.pane && incident.signal_type === 'integration_transport'
      && ['panel-rabbitmq-bridge', 'panel-transport-sustained-pressure', 'panel-runtime-checkpoints'].includes(incident.signal_key) && !info.historical;
    return `<section class="card mb-3 incident-explanation" aria-label="Понятное описание проблемы">
      <div class="card-header"><strong>${escapeHtml(info.title)}</strong></div>
      <div class="card-body">
        <p class="small text-muted">${info.historical ? 'Инцидент закрыт или решён. Ниже описана зафиксированная проблема, а не текущее состояние системы.' : incident.signal_type ? 'Результат сохранённой проверки.' : 'Описание, сохранённое автором инцидента.'}</p>
        ${compactCounters ? '<details class="ui-disclosure-native incident-saved-counters"><summary>Сохранённые счётчики и условия срабатывания</summary>' : ''}
        <p class="incident-explanation-summary incident-multiline">${escapeHtml(info.summary)}</p>
        ${info.meaning?.length ? `<ul class="ps-3">${info.meaning.map(item => `<li class="mb-2">${escapeHtml(item)}</li>`).join('')}</ul>` : ''}
        ${info.impact ? `<div class="mb-3"><strong class="d-block mb-1">На что влияет</strong><p class="mb-0">${escapeHtml(info.impact)}</p></div>` : ''}
        ${info.action ? `<div class="mb-3"><strong class="d-block mb-1">Что проверить</strong><p class="mb-0">${escapeHtml(info.action)}</p></div>` : ''}
        ${info.facts.length ? `<dl class="row mb-0">${info.facts.map(fact => `<dt class="col-sm-7 fw-normal text-muted">${escapeHtml(fact.label)}</dt><dd class="col-sm-5 text-break">${escapeHtml(fact.value)}</dd>`).join('')}</dl>` : ''}
        ${compactCounters ? '</details>' : ''}
        <details class="ui-disclosure-native mt-3 incident-original-diagnostics"><summary>Технические подробности — исходный текст</summary>
          <dl class="mt-2 mb-0"><dt>Название источника</dt><dd class="text-break incident-multiline">${escapeHtml(incident.title || '—')}</dd>
          <dt>Исходная причина</dt><dd class="text-break incident-multiline">${escapeHtml(incident.summary || '—')}</dd>
          <dt>Описание источника</dt><dd class="text-break incident-multiline">${escapeHtml(incident.description || '—')}</dd></dl>
        </details>
      </div>
    </section>`;
  }

  function renderCurrentIncidentProblems() {
    const node = document.getElementById('incidentCurrentProblems');
    if (!node || !transportNodes.pane || state.selectedIncident?.signal_type !== 'integration_transport') return;
    const signalKey = String(state.selectedIncident.signal_key || '');
    const workerKey = signalKey.startsWith('panel-runtime-checkpoints/') ? signalKey.slice('panel-runtime-checkpoints/'.length) : '';
    if (!workerKey && !['panel-rabbitmq-bridge', 'panel-transport-sustained-pressure', 'panel-runtime-checkpoints'].includes(signalKey)) return;
    const tasksOnly = !!workerKey || signalKey === 'panel-runtime-checkpoints';
    if (['closed', 'resolved'].includes(state.selectedIncident.status)) { node.replaceChildren(); return; }
    const data = window.IncidentDescriptions?.transportDetails?.(state.transportOverview, { workerKey });
    if (!state.transportOverview || !data) { node.innerHTML = '<p class="small text-muted">Подробности текущих ошибок пока не загружены. Сохранённые результаты проверки показаны выше.</p>'; return; }
    const button = (target, label) => `<button type="button" class="btn btn-sm btn-outline-secondary mt-2" data-incident-diagnostics-target="${target}" ${workerKey ? `data-incident-worker-key="${escapeHtml(workerKey)}"` : ''}>${label}</button>`;
    const counters = [
      ['Зависших операций приёма', data.inboundStale], ['Зависших операций отправки', data.outboundStale], ['Ожидают отправки', data.outboundBacklog]
    ].filter(([, value]) => value > 0);
    node.innerHTML = `<section class="card mb-3"><div class="card-header"><strong>${workerKey ? 'Данные конкретной задачи' : 'Состояние очереди и фоновых задач'}</strong></div><div class="card-body">
      <p class="small text-muted">${state.transportOverviewFailed ? 'Обновить данные не удалось; ниже — последняя успешная загрузка. ' : ''}Данные загружены: ${escapeHtml(formatDate(state.transportOverviewLoadedAt))}. Это отдельная текущая выборка, а не состав сохранённой проверки выше.</p>
      ${!tasksOnly && counters.length ? `<dl class="row">${counters.map(([label, value]) => `<dt class="col-sm-8">${label}</dt><dd class="col-sm-4">${escapeHtml(value)}</dd>`).join('')}</dl>` : ''}
      ${data.tasks.length ? `<section><h4 class="fs-6">Уведомления и обновление экрана</h4>${data.tasks.map(task => `<div class="border rounded p-3 mb-2"><strong>${escapeHtml(task.title)}</strong><div class="small text-muted text-break">${escapeHtml(task.component)} · ${escapeHtml(task.workerKey)}</div><p class="my-2">${escapeHtml(task.explanation)}</p><div class="small text-muted">Последнее продвижение по данным: ${escapeHtml(formatDate(task.updatedAt))}${task.limitMinutes == null ? '' : `. Порог возраста позиции: ${escapeHtml(task.limitMinutes)} мин`}.</div></div>`).join('')}${button('tasks', workerKey ? 'Открыть диагностику этой задачи' : 'Открыть диагностику этих задач')}</section>` : ''}
      ${workerKey && !data.tasks.length ? `<p>В текущей выборке нет задачи <span class="text-break">${escapeHtml(workerKey)}</span>. Её состояние сейчас неизвестно; другие задачи не подставляются вместо неё.</p>` : !data.tasks.length && (tasksOnly || !counters.length) ? '<p>В этой выборке нет системных условий транспортного инцидента. Ошибки отдельных записей не являются такими условиями.</p>' : ''}
      ${tasksOnly ? '' : button('inbound', 'Открыть диагностику транспорта')}
    </div></section>`;
  }

  function renderIncidentDetail() {
    const incident = state.selectedIncident;

    renderIncidentHeaderReason(incident);

    if (!incident) {
        state.incidentDetailDirty = false;
        delete detailNode.dataset.incidentId;

        detailNode.innerHTML =
            '<div class="text-muted">Выберите incident слева, чтобы открыть workbench.</div>';

        return;
    }
    const relations = Array.isArray(incident.relations) ? incident.relations : [];
    const watchers = Array.isArray(incident.watchers) ? incident.watchers : [];
    const routes = Array.isArray(incident.routes) ? incident.routes : [];
    const events = Array.isArray(incident.events) ? incident.events : [];
    detailNode.innerHTML = `
      <div class="incident-kpi-grid mb-3">
        <div class="incident-kpi-card"><div class="incident-kpi-label">Номер</div><div class="incident-kpi-value">${escapeHtml(incident.incident_key || '—')}</div></div>
        <div class="incident-kpi-card incident-kpi-card--status">
          <label class="incident-kpi-label" for="incidentQuickStatus">Статус</label>
          <div class="incident-kpi-value incident-kpi-value--control">
            <select class="form-select form-select-sm incident-status-quick-select" id="incidentQuickStatus" aria-label="Статус incident ${escapeHtml(incident.incident_key || '')}">
              ${renderIncidentStatusOptions(incident.status)}
            </select>
          </div>
        </div>
        <div class="incident-kpi-card incident-kpi-card--status">
          <label class="incident-kpi-label" for="incidentQuickSeverity">Приоритет</label>
          <div class="incident-kpi-value incident-kpi-value--control">
            <select class="form-select form-select-sm incident-status-quick-select" id="incidentQuickSeverity" aria-label="Приоритет инцидента ${escapeHtml(incident.incident_key || '')}" aria-describedby="incidentQuickSeverityHint">
              ${['critical', 'high', 'medium', 'low'].map(value => `<option value="${value}" ${value === incident.severity ? 'selected' : ''}>${escapeHtml(incidentSeverityLabel(value))}</option>`).join('')}
            </select>
          </div>
          <div class="small text-muted mt-1" id="incidentQuickSeverityHint">${incident.severity_mode === 'manual' ? 'Назначен вручную; проверки не меняют' : incident.signal_type ? 'Оценка мониторинга; можно изменить' : 'Можно изменить'}</div>
        </div>
        <div class="incident-kpi-card"><div class="incident-kpi-label">Ошибки доставки</div><div class="incident-kpi-value">${escapeHtml(incident.failed_route_count || 0)}</div></div>
      </div>
      <div id="incidentCurrentProblems"></div>
      ${renderIncidentExplanation(incident)}
      ${renderCredentialRotationSignalContext(incident)}
      <div class="incident-detail-columns">
        <div class="d-grid gap-3">
          <section class="card">
            <div class="card-header"><strong>Редактирование инцидента</strong></div>
            <div class="card-body">
              <div class="incident-create-grid mb-3">
                <input type="text"
					   class="form-control form-control-sm"
					   id="incidentDetailTitle"
					   value="${escapeHtml(incident.title || '')}"
					   placeholder="Название"
					   aria-label="Название incident">

				<input type="text"
					   class="form-control form-control-sm"
					   id="incidentDetailSummary"
					   value="${escapeHtml(incident.summary || '')}"
					   placeholder="Краткое описание"
					   aria-label="Краткое описание incident">

				<select class="form-select form-select-sm"
						id="incidentDetailSeverity"
						aria-label="Severity incident">
                  ${['critical', 'high', 'medium', 'low'].map((value) => `<option value="${value}" ${value === incident.severity ? 'selected' : ''}>${escapeHtml(incidentSeverityLabel(value))}</option>`).join('')}
                </select>
                <input type="hidden"
					   class="form-control form-control-sm"
					   id="incidentDetailOwner"
					   placeholder="Ответственный"
					   aria-label="Ответственный за incident">

				<input type="text"
					   class="form-control form-control-sm"
					   id="incidentDetailSource"
					   value="${escapeHtml(incident.source || '')}"
					   placeholder="Источник"
					   aria-label="Источник incident">
              </div>
              <textarea class="form-control form-control-sm"
					  id="incidentDetailDescription"
					  rows="4"
					  placeholder="Описание и ход решения"
					  aria-label="Полное описание incident">${escapeHtml(incident.description || '')}</textarea>
            </div>
          </section>
          <section class="card">
            <div class="card-header"><strong>Связи</strong></div>
            <div class="card-body incident-meta-list">
              ${relations.length ? relations.map((relation) => renderKeyValue(({ ticket: 'Диалог', task: 'Задача', object_passport: 'Паспорт объекта', external_object: 'Внешний объект' })[relation.relation_type] || 'Объект', `${relation.relation_label || relation.relation_key}${relation.primary ? ' · основная связь' : ''}`)).join('') : '<div class="text-muted">Связи ещё не добавлены.</div>'}
            </div>
          </section>
          <details class="ui-disclosure-native card incident-timeline">
            <summary>Хронология (${events.length})</summary>
            <div class="px-3"><button type="button" class="btn btn-sm btn-outline-secondary ui-icon-button" id="incidentAddEventButton" aria-label="Добавить комментарий" data-ui-tooltip="Добавить комментарий"><i class="bi bi-plus-lg" aria-hidden="true"></i><span class="visually-hidden">Добавить комментарий</span></button></div>
            <div class="card-body">
              <div class="incident-create-grid mb-3">
                <input type="text"
					   class="form-control form-control-sm"
					   id="incidentEventType"
					   value="comment"
					   placeholder="event_type"
					   aria-label="Тип события incident">

				<textarea rows="5"
					   class="form-control form-control-sm incident-comment-editor"
					   id="incidentEventText"
					   placeholder="Комментарий или инструкция — можно вставить несколько строк"
					   aria-label="Комментарий к инциденту"></textarea>
              </div>
              <div class="incident-event-list">
                ${events.length ? events.slice().reverse().map((event) => `
                  <div class="incident-surface-item">
                    <div class="d-flex flex-wrap justify-content-between gap-2 mb-1">
                      <strong>${escapeHtml(event.event_type || 'event')}</strong>
                      <span class="small text-muted">${escapeHtml(formatDate(event.created_at))}</span>
                    </div>
                    <div class="incident-event-text incident-multiline mb-1">${escapeHtml(event.event_text || '')}</div>
                    <div class="small text-muted">actor: ${actorMarkup(event.actor, event.actor_user_id)}</div>
                  </div>
                `).join('') : '<div class="text-muted">История incident пока пуста.</div>'}
              </div>
            </div>
          </details>
        </div>
        <div class="d-grid gap-3">
          <section class="card incident-metadata-card">
            <div class="card-header"><strong>Сведения об источнике</strong></div>
            <div class="card-body incident-metadata-list">
              ${renderMetadataRow('Тип технического сигнала', incident.signal_type || '\u2014')}
              ${renderMetadataRow('Ключ технического сигнала', incident.signal_key || '\u2014')}
              ${renderMetadataRow('\u0421\u043e\u0437\u0434\u0430\u043b', incident.created_by, true)}
              ${renderMetadataRow('\u041e\u0431\u043d\u043e\u0432\u043b\u0451\u043d', formatDate(incident.updated_at))}
            </div>
          </section>
          <section class="card">
            <div class="card-header"><strong>Наблюдатели</strong></div>
            <div class="card-body">
              <div class="input-group input-group-sm mb-3">
                <input type="hidden"
					   class="form-control"
					   id="incidentWatcherInput"
					   placeholder="username"
					   aria-label="Username нового наблюдателя">
                <button type="button" class="btn btn-outline-secondary ui-icon-button" id="incidentAddWatcherButton" aria-label="Добавить" data-ui-tooltip="Добавить"><i class="bi bi-plus-lg" aria-hidden="true"></i><span class="visually-hidden">Добавить</span></button>
              </div>
              <div class="incident-watcher-list">
                ${watchers.length ? watchers.map((watcher) => `
                  <div class="incident-surface-item d-flex justify-content-between align-items-center gap-2">
                    <div>
                      <div class="fw-semibold">${escapeHtml(watcher.watcher_identity || '')}</div>
                      <div class="small text-muted">${escapeHtml(formatDate(watcher.added_at))}</div>
                    </div>
                    <button type="button" class="btn btn-sm btn-outline-danger ui-icon-button" data-incident-remove-watcher="" aria-label="Удалить" data-ui-tooltip="Удалить"><i class="bi bi-trash" aria-hidden="true"></i><span class="visually-hidden">Удалить</span></button>
                  </div>
                `).join('') : '<div class="text-muted">Наблюдателей пока нет.</div>'}
              </div>
            </div>
          </section>
          <section class="card">
            <div class="card-header"><strong>Маршруты доставки</strong></div>
            <div class="card-body">
              <div class="incident-route-grid mb-3">
                <select class="form-select form-select-sm"
						id="incidentRouteType"
						aria-label="Тип маршрута incident">
                  <option value="webhook">webhook</option>
                  <option value="user">user</option>
                  <option value="users">users</option>
                  <option value="department">department</option>
                  <option value="all_operators">all_operators</option>
                </select>
                <input type="text"
					   class="form-control form-control-sm"
					   id="incidentRouteTarget"
					   placeholder="target / usernames / URL / department"
					   aria-label="Получатель или target маршрута incident">

				<input type="text"
					   class="form-control form-control-sm"
					   id="incidentRouteNote"
					   placeholder="note"
					   aria-label="Комментарий к маршруту incident">
                <button type="button" class="btn btn-sm btn-outline-secondary ui-icon-button" id="incidentAddRouteButton" aria-label="Добавить route" data-ui-tooltip="Добавить route"><i class="bi bi-plus-lg" aria-hidden="true"></i><span class="visually-hidden">Добавить route</span></button>
              </div>
              <div class="incident-route-list">
                ${routes.length ? routes.map((route) => `
                  <div class="incident-surface-item">
                    <div class="d-flex flex-wrap justify-content-between gap-2 mb-2">
                      <div>
                        <div class="fw-semibold">${escapeHtml(route.route_type || '')}</div>
                        <div class="small text-muted">${escapeHtml(route.route_target || '')}</div>
                      </div>
                      <div class="d-flex gap-2 align-items-center">
                        <span class="badge ${badgeClass(route.route_status || route.delivery?.status)}">${escapeHtml(route.route_status || route.delivery?.status || 'pending')}</span>
                        <button type="button" class="btn btn-sm btn-outline-secondary" data-incident-redeliver-route="${escapeHtml(route.id)}">Redeliver</button>
                      </div>
                    </div>
                    <div class="small text-muted mb-2">${escapeHtml(route.note || '')}</div>
                    <div class="small text-muted">delivery: ${escapeHtml(route.delivery?.status || '—')} · attempts=${escapeHtml(route.delivery?.attempt_count ?? 0)} · updated=${escapeHtml(formatDate(route.delivery?.updated_at))}</div>
                    ${route.delivery?.last_error ? `<pre class="incident-code mt-2 text-danger">${escapeHtml(route.delivery.last_error)}</pre>` : ''}
                  </div>
                `).join('') : '<div class="text-muted">Маршруты ещё не заданы.</div>'}
              </div>
            </div>
          </section>
        </div>
      </div>
    `;
    // Assign opaque keys through the DOM: HTML parsing normalizes CR/LF in attributes.
    document.getElementById('incidentDetailOwner').value = incident.owner || '';
    detailNode.querySelectorAll('[data-incident-remove-watcher]').forEach((button, index) => {
      button.setAttribute('data-incident-remove-watcher', watchers[index].watcher_identity || '');
    });
	state.incidentDetailDirty = false;
    renderCurrentIncidentProblems();
  }

  async function saveIncident() {
    const incident = state.selectedIncident;
    if (!incident) return;
    const payload = {
      title: document.getElementById('incidentDetailTitle')?.value?.trim() || '',
      summary: document.getElementById('incidentDetailSummary')?.value?.trim() || '',
      owner: exactIncidentIdentity(document.getElementById('incidentDetailOwner')?.value),
      source: document.getElementById('incidentDetailSource')?.value?.trim() || '',
      description: document.getElementById('incidentDetailDescription')?.value?.trim() || ''
    };
    const editedSeverity = document.getElementById('incidentDetailSeverity')?.value;
    if (editedSeverity && editedSeverity !== incident.severity) payload.severity = editedSeverity;
    await requestJson(
		`/api/incidents/${encodeURIComponent(incident.id)}`,
		{
			method: 'PATCH',
			headers: {
				'Content-Type':
					'application/json'
			},
			body: JSON.stringify(payload)
		}
	);

	state.incidentDetailDirty = false;

	clearStoredIncidentDetailDraft(
		incident.id
	);

	showSuccess(`${incident.incident_key || incident.id}: изменения сохранены`);

	await loadIncidents();
  }

  async function updateIncidentPriority(value) {
    const incident = state.selectedIncident;
    if (!incident || value === incident.severity) return;
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}`, {
      method: 'PATCH', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ severity: value })
    });
    incident.severity = value;
    incident.severity_mode = 'manual';
    const listItem = state.incidents.find(item => String(item.id) === String(incident.id));
    if (listItem) { listItem.severity = value; listItem.severity_mode = 'manual'; }
    // Keep unsaved description/owner drafts while synchronising the persisted priority.
    if (isIncidentStillSelected(incident.id)) {
      const field = document.getElementById('incidentDetailSeverity');
      if (field) field.value = value;
    }
    renderIncidentList();
    showSuccess(`${incident.incident_key || incident.id}: приоритет «${incidentSeverityLabel(value)}» сохранён`);
    await refreshIncidentIfStillSelected(incident.id);
  }

  async function updateIncidentStatus(nextStatus) {
    const incident = state.selectedIncident;
    if (!incident) {
      return;
    }

    const normalizedStatus = String(nextStatus || '').trim();
    let resolutionComment = null;
    if (['resolved', 'closed'].includes(normalizedStatus) && normalizedStatus !== incident.status) {
      resolutionComment = await window.IncidentWorkbenchUi.requestResolution(incident, normalizedStatus);
      if (resolutionComment == null) {
        const select = document.getElementById('incidentQuickStatus');
        if (String(state.selectedIncidentId) === String(incident.id) && select) select.value = incident.status;
        return;
      }
    }
    if (!INCIDENT_STATUS_OPTIONS.some((item) => item.value === normalizedStatus)) {
      throw new Error('Неизвестный статус incident.');
    }
    if (normalizedStatus === incident.status) {
      return;
    }

    await requestJson(
      `/api/incidents/${encodeURIComponent(incident.id)}`,
      {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: normalizedStatus, ...(resolutionComment != null ? { resolution_comment: resolutionComment } : {}) })
      }
    );

    incident.status = normalizedStatus;
    const listItem = state.incidents.find((item) => Number(item.id) === Number(incident.id));
    if (listItem) {
      listItem.status = normalizedStatus;
    }
    renderIncidentList();
    showSuccess(`${incident.incident_key || incident.id}: ${incidentStatusLabel(normalizedStatus)}`);
    await refreshIncidentIfStillSelected(incident.id);
  }

  async function createIncident() {
    if (!document.getElementById('incidentCreateForm')?.reportValidity()) return;
    const title = createNodes.title?.value.trim();
    const relationType = createNodes.relationType?.value || 'ticket';
    const relationKey = relationType === 'ticket'
      ? exactLegacyTicketId(createNodes.relationKey?.value)
      : createNodes.relationKey?.value.trim();
    if (!title || !relationKey) {
      throw new Error('Укажите название инцидента и выберите связанный объект из поиска.');
    }
    const owner = createNodes.owner?.value || '';
    let watchers;
    if (createNodes.watchers?.dataset?.employeeValueFormat === 'username-json') {
      try {
        watchers = JSON.parse(createNodes.watchers.value || '[]');
      } catch (_) {
        throw new Error('Не удалось прочитать выбор наблюдателей. Выберите сотрудников заново.');
      }
      if (!Array.isArray(watchers) || watchers.some(value => typeof value !== 'string' || !value.trim())) {
        throw new Error('Не удалось прочитать выбор наблюдателей. Выберите сотрудников заново.');
      }
    } else {
      watchers = splitCommaList(createNodes.watchers?.value || '');
    }
    const payload = {
      title,
      summary: createNodes.summary?.value.trim() || '',
      severity: createNodes.severity?.value || 'high',
      status: createNodes.status?.value || 'open',
      owner: owner.trim() ? owner : '',
      source: createNodes.source?.value.trim() || '',
      relations: [{
        relation_type: relationType,
        relation_key: relationKey,
        primary: true
      }],
      watchers
    };
    const response = await requestJson('/api/incidents', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    bootstrap.Modal.getOrCreateInstance(document.getElementById('incidentCreateModal')).hide();
    document.getElementById('incidentCreateForm').reset();

	// До переключения на только что созданный
	// incident сохраняем несохранённые поля
	// текущего.
	rememberCurrentIncidentDetailDraft();

	state.incidentDetailDirty = false;

	state.selectedIncidentId =
		response?.incident?.id || null;

	await loadIncidents();
    showSuccess(`Создан инцидент ${response?.incident?.incident_key || response?.incident?.id}`);
  }

  async function addIncidentEvent() {
    const incident = state.selectedIncident;
    if (!incident) return;
    const eventType = document.getElementById('incidentEventType')?.value?.trim() || 'comment';
    const eventText = document.getElementById('incidentEventText')?.value?.trim() || '';
    if (!eventText) {
      throw new Error('Введите текст runbook note.');
    }
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/events`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ event_type: eventType, event_text: eventText })
    });
    showSuccess('Событие добавлено');

	await loadIncidents();
  }

  async function addWatcher() {
    const incident = state.selectedIncident;
    const watcher = exactIncidentIdentity(document.getElementById('incidentWatcherInput')?.value);
    if (!incident || !watcher) return;
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/watchers`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ watcher_identity: watcher })
    });
    showSuccess('Watcher добавлен');

	await refreshIncidentIfStillSelected(
		incident.id
	);
  }

  async function removeWatcher(watcher) {
    const incident = state.selectedIncident;
    if (!incident || !watcher) return;
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/watchers/${encodeURIComponent(watcher)}`, {
      method: 'DELETE'
    });
    showSuccess('Watcher удалён');

	await refreshIncidentIfStillSelected(
		incident.id
	);
  }

  async function addRoute() {
    const incident = state.selectedIncident;
    if (!incident) return;
    const routeType = document.getElementById('incidentRouteType')?.value || '';
    const rawTarget = document.getElementById('incidentRouteTarget')?.value || '';
    const routeTarget = routeType === 'user' ? exactIncidentIdentity(rawTarget) : rawTarget.trim();
    const note = document.getElementById('incidentRouteNote')?.value?.trim() || '';
    if (!routeType || (!routeTarget && routeType !== 'all_operators')) {
      throw new Error('Укажите route type и target.');
    }
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/routes`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ route_type: routeType, route_target: routeTarget, note })
    });
    showSuccess('Route добавлен');

	await refreshIncidentIfStillSelected(
		incident.id
	);
  }

  async function redeliverRoute(routeId) {
    const incident = state.selectedIncident;
    if (!incident || !routeId) return;
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/routes/${encodeURIComponent(routeId)}/redeliver`, {
      method: 'POST'
    });
    showSuccess(
		'Повторная доставка маршрута поставлена в очередь'
	);

	await refreshIncidentIfStillSelected(
		incident.id
	);
  }

  async function redeliverFailedRoutes() {
    const incident = state.selectedIncident;
    if (!incident) return;
    await requestJson(`/api/incidents/${encodeURIComponent(incident.id)}/routes/redeliver-failed?limit=25`, {
      method: 'POST'
    });
    showSuccess(
		'Маршруты с ошибкой поставлены на повторную доставку'
	);

	await refreshIncidentIfStillSelected(
		incident.id
	);
  }

  async function loadTransportOverview() {
    if (!transportNodes.inboundList) {
        return;
    }

    const requestSerial =
        ++state.transportRequestSerial;

    transportNodes.pane?.setAttribute(
        'aria-busy',
        'true'
    );

    if (transportNodes.status) {
        transportNodes.status.textContent =
            'Обновление данных integration recovery...';
    }

    try {
        const payload =
            await requestJson(
                '/api/analytics/integration-transport'
            );

        if (
            requestSerial !==
            state.transportRequestSerial
        ) {
            return;
        }

        state.transportOverview =
            payload;
        state.transportOverviewLoadedAt = new Date().toISOString();
        state.transportOverviewFailed = false;

        renderTransportOverview();
        renderCurrentIncidentProblems();

        if (transportNodes.status) {
            transportNodes.status.textContent =
                'Данные integration recovery обновлены.';
        }
    } catch (error) {
        if (
            requestSerial !==
            state.transportRequestSerial
        ) {
            return;
        }

        if (transportNodes.status) {
            transportNodes.status.textContent =
                'Не удалось обновить данные integration recovery.';
        }
        state.transportOverviewFailed = true;
        renderCurrentIncidentProblems();

        throw error;
    } finally {
        if (
            requestSerial ===
                state.transportRequestSerial
        ) {
            transportNodes.pane?.setAttribute(
                'aria-busy',
                'false'
            );
        }
    }
}

  function renderTransportOverview() {
    const focusedTransportControl =
        document.activeElement instanceof Element
            ? document.activeElement.closest(
                '[data-transport-focus-key]'
            )
            : null;

    const focusedTransportKey =
        focusedTransportControl?.getAttribute(
            'data-transport-focus-key'
        ) || '';

    const payload = state.transportOverview || {};
    const inbound = payload.inbound || {};
    const outbound = payload.outbound || {};
    const healthSnapshot = payload.health_snapshot || {};
    transportNodes.inboundFailed.textContent = String(inbound.failed ?? 0);
    transportNodes.inboundStale.textContent = String(inbound.stale_processing ?? 0);
    transportNodes.outboundFailed.textContent = String(outbound.failed ?? 0);
    transportNodes.outboundBacklog.textContent = String((outbound.queued ?? 0) + (outbound.processing ?? 0));
    transportNodes.checkpointStale.textContent = String(healthSnapshot.stale_checkpoint_count ?? 0);
    transportNodes.recentOps.textContent = String(healthSnapshot.recent_manual_operations ?? 0);
    transportNodes.incidentCount.textContent = String(Array.isArray(payload.transport_incidents) ? payload.transport_incidents.length : 0);

    renderTransportItems(transportNodes.inboundList, payload.recent_failed_inbound || [], 'inbound');
    renderTransportItems(transportNodes.outboundList, payload.recent_failed_outbound || [], 'outbound');
    renderCheckpointItems(payload.runtime_checkpoints || []);
    renderTransportIncidentItems(payload.transport_incidents || []);
    renderAlertItems(payload.alerts || []);
    renderOperationItems(payload.recent_operations || []);
	if (focusedTransportKey) {
    window.requestAnimationFrame(() => {
        const nextControl = Array.from(
            document.querySelectorAll(
                '[data-transport-focus-key]'
            )
        ).find(
            (item) =>
                item.getAttribute(
                    'data-transport-focus-key'
                ) === focusedTransportKey
        );

        if (nextControl instanceof HTMLElement) {
            nextControl.focus({
                preventScroll: true
            });
        }
    });
}
  }

  function renderTransportItems(node, items, mode) {
    if (!node) return;
    if (!Array.isArray(items) || !items.length) {
      node.innerHTML = `<div class="text-muted">Нет ${mode === 'inbound' ? 'replayable inbound' : 'requeueable outbound'} событий.</div>`;
      return;
    }
    node.innerHTML = items.map((item) => `
      <div class="transport-item-card">
        <div class="d-flex flex-wrap justify-content-between gap-2 mb-2">
          <div>
            <div class="fw-semibold">${escapeHtml(item.event_id || '—')}</div>
            <div class="small text-muted">${escapeHtml(item.event_kind || '')} · ticket=${escapeHtml(item.ticket_id || '—')}</div>
          </div>
          <div class="d-flex gap-2">
            <span class="badge ${badgeClass(item.status)}">${escapeHtml(item.status || '—')}</span>
            <button type="button"
					class="btn btn-sm btn-outline-secondary"
					data-transport-view="${mode}"
					data-event-id="${escapeHtml(item.event_id || '')}"
					data-transport-focus-key="${escapeHtml(
						'view:' +
						mode +
						':' +
						(item.event_id || '')
					)}">
				Payload
			</button>
            <button type="button"
					class="btn btn-sm btn-outline-primary"
					data-transport-action="${mode === 'inbound' ? 'replay' : 'requeue'}"
					data-event-id="${escapeHtml(item.event_id || '')}"
					data-transport-focus-key="${escapeHtml(
						'action:' +
						(mode === 'inbound'
							? 'replay'
							: 'requeue') +
						':' +
						(item.event_id || '')
					)}">
				${mode === 'inbound' ? 'Replay' : 'Requeue'}
			</button>
          </div>
        </div>
        <div class="small text-muted">attempts=${escapeHtml(item.attempt_count ?? 0)} · updated=${escapeHtml(formatDate(item.updated_at))}</div>
        ${item.last_error ? `<pre class="incident-code mt-2 text-danger">${escapeHtml(item.last_error)}</pre>` : ''}
      </div>
    `).join('');
  }

  function renderCheckpointItems(items) {
    if (!transportNodes.checkpointList) return;
    if (!Array.isArray(items) || !items.length) {
      transportNodes.checkpointList.innerHTML = '<div class="text-muted">Runtime checkpoints отсутствуют.</div>';
      return;
    }
    transportNodes.checkpointList.innerHTML = items.map((item) => `
      <div class="transport-item-card">
        <div class="d-flex flex-wrap justify-content-between gap-2 mb-2">
          <div>
            <div class="fw-semibold">${escapeHtml(item.worker_label || item.worker_key || '—')}</div>
            <div class="small text-muted">${escapeHtml(item.worker_key || '—')}</div>
          </div>
          <span class="badge ${badgeClass(item.health_status)}">${escapeHtml(item.health_status || 'unknown')}</span>
        </div>
        <div class="input-group input-group-sm mb-2">
          <input type="text"
			   class="form-control incident-code"
			   data-transport-checkpoint-input="${escapeHtml(item.worker_key || '')}"
			   data-transport-focus-key="${escapeHtml(
				   'checkpoint-input:' +
				   (item.worker_key || '')
			   )}"
			   value="${escapeHtml(item.cursor_text || '')}"
			   aria-label="Checkpoint cursor: ${escapeHtml(
				   item.worker_label ||
				   item.worker_key ||
				   'worker'
			   )}">
          <button type="button"
					class="btn btn-outline-secondary"
					data-transport-save-checkpoint="${escapeHtml(item.worker_key || '')}"
					data-transport-focus-key="${escapeHtml(
						'checkpoint-save:' +
						(item.worker_key || '')
					)}">
				Save
			</button>
          <button type="button"
					class="btn btn-outline-dark"
					data-transport-view="worker"
					data-worker-key="${escapeHtml(item.worker_key || '')}"
					data-transport-focus-key="${escapeHtml(
						'worker-view:' +
						(item.worker_key || '')
					)}">
				Inspect
			</button>
        </div>
        <div class="small text-muted">
          updated=${escapeHtml(formatDate(item.updated_at))} · age=${escapeHtml(item.age_minutes ?? '—')}m · stale-threshold=${escapeHtml(item.stale_threshold_minutes ?? '—')}m
        </div>
        <div class="small text-muted">
          source=${escapeHtml(item.source_table || '—')} · lag=${escapeHtml(item.cursor_lag ?? '—')} · max=${escapeHtml(item.source_max_cursor ?? '—')}
        </div>
      </div>
    `).join('');
  }

  function renderAlertItems(items) {
    if (!transportNodes.alertList) return;
    if (!Array.isArray(items) || !items.length) {
      transportNodes.alertList.innerHTML = '<div class="text-muted">Transport alerts отсутствуют.</div>';
      return;
    }
    transportNodes.alertList.innerHTML = items.map((item) => `
      <div class="transport-item-card">
        <div class="d-flex flex-wrap justify-content-between gap-2 mb-2">
          <div class="fw-semibold">${escapeHtml(item.key || 'alert')}</div>
          <span class="badge ${badgeClass(item.severity)}">${escapeHtml(item.severity || 'info')}</span>
        </div>
        <div>${escapeHtml(item.message || '')}</div>
        <div class="small text-muted mt-2">value=${escapeHtml(item.value ?? 0)} · threshold=${escapeHtml(item.threshold ?? 0)}</div>
      </div>
    `).join('');
  }

  function renderOperationItems(items) {
    if (!transportNodes.operationList) return;
    if (!Array.isArray(items) || !items.length) {
      transportNodes.operationList.innerHTML = '<div class="text-muted">Recovery audit trail пока пуст.</div>';
      return;
    }
    transportNodes.operationList.innerHTML = items.map((item) => `
      <div class="transport-item-card">
        <div class="d-flex flex-wrap justify-content-between gap-2 mb-2">
          <div>
            <div class="fw-semibold">${escapeHtml(item.summary_text || item.action_type || 'operation')}</div>
            <div class="small text-muted">${escapeHtml(item.action_type || '—')} · actor=${actorMarkup(item.actor, item.actor_user_id)}</div>
          </div>
          <span class="badge ${badgeClass(item.result_status)}">${escapeHtml(item.result_status || 'success')}</span>
        </div>
        <div class="small text-muted">target=${escapeHtml(item.target_type || '—')} / ${escapeHtml(item.target_id || '—')} · ticket=${escapeHtml(item.ticket_id || '—')}</div>
        <div class="small text-muted">created=${escapeHtml(formatDate(item.created_at))}</div>
        ${item.details_json ? `<pre class="incident-code mt-2">${escapeHtml(item.details_json)}</pre>` : ''}
      </div>
    `).join('');
  }

  function renderTransportIncidentItems(items) {
    if (!transportNodes.incidentList) return;
    if (!Array.isArray(items) || !items.length) {
      transportNodes.incidentList.innerHTML = '<div class="text-muted">Transport incidents не обнаружены.</div>';
      return;
    }
    transportNodes.incidentList.innerHTML = items.map((item) => `
      <div class="transport-item-card">
        <div class="d-flex flex-wrap justify-content-between gap-2 mb-1">
          <div>
            <div class="fw-semibold">${escapeHtml(item.incident_key || '—')}</div>
            <div>${escapeHtml(item.title || '')}</div>
          </div>
          <div class="d-flex gap-2">
            <span class="badge ${badgeClass(item.severity)}">${escapeHtml(incidentSeverityLabel(item.severity))}</span>
            <span class="badge ${badgeClass(item.status)}">${escapeHtml(item.status || '—')}</span>
          </div>
        </div>
        <div class="small text-muted">${escapeHtml(item.summary || '')}</div>
      </div>
    `).join('');
  }

  function renderTicketDebug(payload) {
    if (!transportNodes.ticketDebug) return;
    if (!payload || payload.success !== true) {
      transportNodes.ticketDebug.innerHTML = '<div class="text-muted">Ticket debug ещё не загружен.</div>';
      return;
    }
    const inboundEvents = Array.isArray(payload.inbound_events) ? payload.inbound_events : [];
    const outboundEvents = Array.isArray(payload.outbound_events) ? payload.outbound_events : [];
    const incidents = Array.isArray(payload.related_incidents) ? payload.related_incidents : [];
    const operations = Array.isArray(payload.recent_operations) ? payload.recent_operations : [];
    transportNodes.ticketDebug.innerHTML = `
      <div class="transport-item-card">
        <div class="fw-semibold mb-2">Ticket ${escapeHtml(payload.ticket_id || '—')}</div>
        <div class="small text-muted mb-3">
          inbound=${escapeHtml(inboundEvents.length)} · outbound=${escapeHtml(outboundEvents.length)} · incidents=${escapeHtml(incidents.length)} · recent ops=${escapeHtml(operations.length)}
        </div>
        <div class="transport-columns">
          <div class="transport-log-list">
            <div class="fw-semibold">Inbound events</div>
            ${inboundEvents.length ? inboundEvents.map((item) => `
              <div class="incident-surface-item">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                  <div>${escapeHtml(item.event_id || '—')}</div>
                  <span class="badge ${badgeClass(item.status)}">${escapeHtml(item.status || '—')}</span>
                </div>
                <div class="small text-muted">${escapeHtml(item.event_kind || '—')} · updated=${escapeHtml(formatDate(item.updated_at))}</div>
                ${item.last_error ? `<pre class="incident-code mt-2 text-danger">${escapeHtml(item.last_error)}</pre>` : ''}
              </div>
            `).join('') : '<div class="text-muted">Inbound events не найдены.</div>'}
          </div>
          <div class="transport-log-list">
            <div class="fw-semibold">Outbound events</div>
            ${outboundEvents.length ? outboundEvents.map((item) => `
              <div class="incident-surface-item">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                  <div>${escapeHtml(item.event_id || '—')}</div>
                  <span class="badge ${badgeClass(item.status)}">${escapeHtml(item.status || '—')}</span>
                </div>
                <div class="small text-muted">${escapeHtml(item.event_kind || '—')} · updated=${escapeHtml(formatDate(item.updated_at))}</div>
                ${item.last_error ? `<pre class="incident-code mt-2 text-danger">${escapeHtml(item.last_error)}</pre>` : ''}
              </div>
            `).join('') : '<div class="text-muted">Outbound events не найдены.</div>'}
          </div>
        </div>
        <div class="transport-columns mt-3">
          <div class="transport-log-list">
            <div class="fw-semibold">Related incidents</div>
            ${incidents.length ? incidents.map((item) => `
              <div class="incident-surface-item">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                  <div>${escapeHtml(item.incident_key || '—')}</div>
                  <span class="badge ${badgeClass(item.severity)}">${escapeHtml(incidentSeverityLabel(item.severity))}</span>
                </div>
                <div>${escapeHtml(item.title || '')}</div>
                <div class="small text-muted">${escapeHtml(item.status || '—')} · updated=${escapeHtml(formatDate(item.updated_at))}</div>
              </div>
            `).join('') : '<div class="text-muted">Связанные incidents не найдены.</div>'}
          </div>
          <div class="transport-log-list">
            <div class="fw-semibold">Recent operations</div>
            ${operations.length ? operations.map((item) => `
              <div class="incident-surface-item">
                <div class="d-flex flex-wrap justify-content-between gap-2">
                  <div>${escapeHtml(item.summary_text || item.action_type || 'operation')}</div>
                  <span class="badge ${badgeClass(item.result_status)}">${escapeHtml(item.result_status || 'success')}</span>
                </div>
                <div class="small text-muted">${actorMarkup(item.actor, item.actor_user_id)} · ${escapeHtml(formatDate(item.created_at))}</div>
              </div>
            `).join('') : '<div class="text-muted">Recovery actions по ticket ещё не зафиксированы.</div>'}
          </div>
        </div>
      </div>
    `;
  }

  async function inspectTicketTransport() {
    // Любая новая попытка Inspect инвалидирует
    // предыдущий Ticket Debug request,
    // даже если новое поле уже очищено.
    const requestSerial =
        ++state.ticketDebugRequestSerial;

    const ticketId =
        exactLegacyTicketId(transportNodes.ticketId?.value);

    if (!ticketId) {
        transportNodes.ticketDebug?.setAttribute(
            'aria-busy',
            'false'
        );

        throw new Error(
            'Укажите ticket id для targeted transport debug.'
        );
    }

    if (transportNodes.ticketDebug) {
        transportNodes.ticketDebug.setAttribute(
            'aria-busy',
            'true'
        );
    }

    try {
        const payload =
            await requestJson(
                `/api/analytics/integration-transport/tickets/${encodeURIComponent(ticketId)}/debug`
            );

        if (
            requestSerial !==
            state.ticketDebugRequestSerial
        ) {
            return;
        }

        renderTicketDebug(payload);

        showSuccess(
            `Transport debug для ticket ${ticketId} загружен`
        );
    } catch (error) {
        if (
            requestSerial !==
            state.ticketDebugRequestSerial
        ) {
            return;
        }

        throw error;
    } finally {
        if (
            requestSerial ===
                state.ticketDebugRequestSerial &&
            transportNodes.ticketDebug
        ) {
            transportNodes.ticketDebug.setAttribute(
                'aria-busy',
                'false'
            );
        }
    }
}

  async function showTransportPayload(mode, eventId) {
    const requestSerial =
        ++state.payloadRequestSerial;

    const url = mode === 'inbound'
        ? `/api/analytics/integration-transport/inbound-events/${encodeURIComponent(eventId)}`
        : mode === 'worker'
            ? `/api/analytics/integration-transport/workers/${encodeURIComponent(eventId)}`
            : `/api/analytics/integration-transport/outbox-events/${encodeURIComponent(eventId)}`;

    try {
        const payload =
            await requestJson(url);

        if (
            requestSerial !==
            state.payloadRequestSerial
        ) {
            return;
        }

        payloadContentNode.textContent =
            JSON.stringify(
                mode === 'worker'
                    ? payload
                    : (payload?.item || {}),
                null,
                2
            );

        payloadModal?.show();
    } catch (error) {
        if (
            requestSerial !==
            state.payloadRequestSerial
        ) {
            return;
        }

        throw error;
    }
}

  async function invokeTransportAction(url, successMessage) {
    await requestJson(url, { method: 'POST' });
    showSuccess(successMessage);
    await loadTransportOverview();
    await loadIncidents();
  }

  listNode.addEventListener('click', (event) => {
    const row = event.target.closest('[data-incident-id]');
    if (!row) return;
    const incidentId = row.getAttribute('data-incident-id');
    if (incidentId) {
      void loadIncidentDetail(incidentId).catch((error) => showError(error.message));
    }
  });

	const markIncidentDetailDirty = (
    event
) => {
    if (
        isIncidentDetailField(
            event.target
        )
    ) {
        state.incidentDetailDirty = true;
    }
};

detailNode.addEventListener(
    'input',
    markIncidentDetailDirty
);

detailNode.addEventListener(
    'change',
    (event) => {
        markIncidentDetailDirty(event);

        if (event.target instanceof HTMLSelectElement && event.target.id === 'incidentQuickSeverity') {
            const select = event.target, previous = state.selectedIncident?.severity;
            select.disabled = true;
            void updateIncidentPriority(select.value).catch(error => {
                if (select.isConnected) select.value = previous;
                showError(error.message);
            }).finally(() => { if (select.isConnected) select.disabled = false; });
            return;
        }

        const statusSelect =
            event.target instanceof Element
                ? event.target.closest('#incidentQuickStatus')
                : null;

        if (!(statusSelect instanceof HTMLSelectElement)) {
            return;
        }

        const previousStatus =
            state.selectedIncident?.status || '';

        statusSelect.disabled = true;

        void updateIncidentStatus(
            statusSelect.value
        ).catch(
            (error) => {
                if (statusSelect.isConnected) {
                    statusSelect.value = previousStatus;
                }
                showError(error.message);
            }
        ).finally(() => {
            if (statusSelect.isConnected) {
                statusSelect.disabled = false;
            }
        });
    }
);

  detailNode.addEventListener('click', event => {
    const button = event.target.closest('[data-incident-diagnostics-target]');
    if (!button) return;
    const targets = { inbound: transportNodes.inboundList, outbound: transportNodes.outboundList, tasks: transportNodes.checkpointList };
    const key = button.getAttribute('data-incident-diagnostics-target');
    const listTarget = Object.hasOwn(targets, key) ? targets[key] : null;
    const workerKey = button.getAttribute('data-incident-worker-key');
    const workerInput = workerKey ? listTarget?.querySelector(`[data-transport-checkpoint-input="${CSS.escape(workerKey)}"]`) : null;
    const target = workerKey ? workerInput : listTarget;
    const tab = document.getElementById('incidentWorkbenchTransportTab');
    if (!target || !tab || !window.bootstrap?.Tab) return;
    const focus = () => { if (!(target instanceof HTMLInputElement)) target.setAttribute('tabindex', '-1'); target.scrollIntoView({ block: 'start' }); target.focus({ preventScroll: true }); };
    if (tab.classList.contains('active')) focus();
    else { tab.addEventListener('shown.bs.tab', focus, { once: true }); bootstrap.Tab.getOrCreateInstance(tab).show(); }
  });

  detailNode.addEventListener(
    'click',
    (event) => {
        const removeWatcherButton =
            event.target.closest(
                '[data-incident-remove-watcher]'
            );

        if (removeWatcherButton) {
            void runButtonAction(
                removeWatcherButton,
                () =>
                    removeWatcher(
                        removeWatcherButton.getAttribute(
                            'data-incident-remove-watcher'
                        )
                    )
            ).catch(
                (error) =>
                    showError(error.message)
            );

            return;
        }

        const redeliverButton =
            event.target.closest(
                '[data-incident-redeliver-route]'
            );

        if (redeliverButton) {
            void runButtonAction(
                redeliverButton,
                () =>
                    redeliverRoute(
                        redeliverButton.getAttribute(
                            'data-incident-redeliver-route'
                        )
                    )
            ).catch(
                (error) =>
                    showError(error.message)
            );
        }
    }
);

  transportNodes.inboundList?.addEventListener('click', (event) => {
    const viewButton = event.target.closest('[data-transport-view="inbound"]');
    if (viewButton) {
      void showTransportPayload('inbound', viewButton.getAttribute('data-event-id')).catch((error) => showError(error.message));
      return;
    }
	const replayButton =
		event.target.closest(
			'[data-transport-action="replay"]'
		);

	if (replayButton) {
		void runButtonAction(
			replayButton,
			() =>
				invokeTransportAction(
					`/api/analytics/integration-transport/inbound-events/${encodeURIComponent(
						replayButton.getAttribute(
							'data-event-id'
						) || ''
					)}/replay`,
					'Inbound event отправлен на повторную обработку'
				)
		).catch(
			(error) =>
				showError(error.message)
		);
	}  });

  transportNodes.outboundList?.addEventListener('click', (event) => {
    const viewButton = event.target.closest('[data-transport-view="outbound"]');
    if (viewButton) {
      void showTransportPayload('outbound', viewButton.getAttribute('data-event-id')).catch((error) => showError(error.message));
      return;
    }
    const requeueButton =
		event.target.closest(
			'[data-transport-action="requeue"]'
		);

	if (requeueButton) {
		void runButtonAction(
			requeueButton,
			() =>
				invokeTransportAction(
					`/api/analytics/integration-transport/outbox-events/${encodeURIComponent(
						requeueButton.getAttribute(
							'data-event-id'
						) || ''
					)}/requeue`,
					'Outbound event повторно поставлен в очередь'
				)
		).catch(
			(error) =>
				showError(error.message)
		);
	}
  });

  transportNodes.checkpointList?.addEventListener('click', (event) => {
    const inspectButton = event.target.closest('[data-transport-view="worker"]');
    if (inspectButton) {
      void showTransportPayload('worker', inspectButton.getAttribute('data-worker-key')).catch((error) => showError(error.message));
      return;
    }
    const saveButton = event.target.closest('[data-transport-save-checkpoint]');
    if (!saveButton) return;
    const workerKey = saveButton.getAttribute('data-transport-save-checkpoint') || '';
    const input = document.querySelector(`[data-transport-checkpoint-input="${CSS.escape(workerKey)}"]`);
    const cursorText = input ? input.value : '';
		void runButtonAction(
		saveButton,
		() =>
			invokeTransportAction(
				`/api/analytics/integration-transport/checkpoints/${encodeURIComponent(
					workerKey
				)}?cursor_text=${encodeURIComponent(
					cursorText || ''
				)}`,
				'Checkpoint обновлён'
			)
	).catch(
		(error) =>
			showError(error.message)
	);
  });

  document.getElementById('incidentWorkbenchApplyFilters')?.addEventListener('click', () => void loadIncidents({applyFilters:true, refreshOps:false, refreshDetail:false}).catch((error) => showError(error.message)));
  previousPageNode?.addEventListener('click', () => void loadIncidents({page:state.page - 1, refreshOps:false, refreshDetail:false}).catch(error => showError(error.message)));
  nextPageNode?.addEventListener('click', () => void loadIncidents({page:state.page + 1, refreshOps:false, refreshDetail:false}).catch(error => showError(error.message)));
  document.getElementById('incidentWorkbenchRefresh')?.addEventListener('click', () => void loadIncidents().catch((error) => showError(error.message)));
  document
		.getElementById(
			'incidentWorkbenchCreate'
		)
		?.addEventListener(
			'click',
			(event) => {
				void runButtonAction(
					event.currentTarget,
					createIncident
				).catch(
					(error) =>
						showError(error.message)
				);
			}
		);

	document
		.getElementById(
			'incidentWorkbenchSaveIncident'
		)
		?.addEventListener(
			'click',
			(event) => {
				void runButtonAction(
					event.currentTarget,
					saveIncident
				).catch(
					(error) =>
						showError(error.message)
				);
			}
		);

	document
		.getElementById(
			'incidentWorkbenchRedeliverFailedRoutes'
		)
		?.addEventListener(
			'click',
			(event) => {
				void runButtonAction(
					event.currentTarget,
					redeliverFailedRoutes
				).catch(
					(error) =>
						showError(error.message)
				);
			}
		);
  detailNode.addEventListener(
    'click',
    (event) => {
        const button =
            event.target.closest('button');

        if (!button) {
            return;
        }

        if (
            button.id ===
            'incidentAddEventButton'
        ) {
            void runButtonAction(
                button,
                addIncidentEvent
            ).catch(
                (error) =>
                    showError(error.message)
            );

            return;
        }

        if (
            button.id ===
            'incidentAddWatcherButton'
        ) {
            void runButtonAction(
                button,
                addWatcher
            ).catch(
                (error) =>
                    showError(error.message)
            );

            return;
        }

        if (
            button.id ===
            'incidentAddRouteButton'
        ) {
            void runButtonAction(
                button,
                addRoute
            ).catch(
                (error) =>
                    showError(error.message)
            );
        }
    }
);

  document.getElementById('transportWorkbenchRefresh')?.addEventListener('click', () => void loadTransportOverview().catch((error) => showError(error.message)));
  document
		.getElementById(
			'transportWorkbenchReplayFailed'
		)
		?.addEventListener(
			'click',
			(event) => {
				void runButtonAction(
					event.currentTarget,
					() =>
						invokeTransportAction(
							'/api/analytics/integration-transport/inbound-events/replay-failed?limit=25',
							'Повторная обработка failed inbound batch запущена'
						)
				).catch(
					(error) =>
						showError(error.message)
				);
			}
		);

	document
		.getElementById(
			'transportWorkbenchRequeueFailed'
		)
		?.addEventListener(
			'click',
			(event) => {
				void runButtonAction(
					event.currentTarget,
					() =>
						invokeTransportAction(
							'/api/analytics/integration-transport/outbox-events/requeue-failed?limit=25',
							'Повторная постановка failed outbound batch в очередь запущена'
						)
				).catch(
					(error) =>
						showError(error.message)
				);
			}
		);
  document.getElementById('transportWorkbenchReplayTicket')?.addEventListener('click', (event) => {
    const ticketId = exactLegacyTicketId(transportNodes.ticketId?.value);
    if (!ticketId) {
      showError('Укажите ticket id для targeted inbound replay.');
      return;
    }
    void runButtonAction(
		event.currentTarget,
		() =>
			invokeTransportAction(
				`/api/analytics/integration-transport/tickets/${encodeURIComponent(ticketId)}/replay-inbound?limit=25`,
				'Запрошен inbound replay для ticket'
			)
	).catch(
		(error) =>
			showError(error.message)
	);
  });
  document.getElementById('transportWorkbenchRequeueTicket')?.addEventListener('click', (event) => {
    const ticketId = exactLegacyTicketId(transportNodes.ticketId?.value);
    if (!ticketId) {
      showError('Укажите ticket id для targeted outbound requeue.');
      return;
    }
    void runButtonAction(
		event.currentTarget,
		() =>
			invokeTransportAction(
				`/api/analytics/integration-transport/tickets/${encodeURIComponent(ticketId)}/requeue-outbound?limit=25`,
				'Запрошен outbound requeue для ticket'
			)
	).catch(
		(error) =>
			showError(error.message)
	);
  });
  document.getElementById('transportWorkbenchInspectTicket')?.addEventListener('click', () => void inspectTicketTransport().catch((error) => showError(error.message)));

	payloadModalElement?.addEventListener(
    'hidden.bs.modal',
    () => {
        // Закрытие modal означает, что ожидаемый
        // payload пользователю больше не нужен.
        state.payloadRequestSerial += 1;
    }
);

document
    .getElementById('incidentWorkbenchTransportTab')
    ?.addEventListener(
        'hide.bs.tab',
        () => {
            // Не позволяем запросам из уже покинутой
            // вкладки менять текущий UI.
            state.payloadRequestSerial += 1;
            state.ticketDebugRequestSerial += 1;

            transportNodes.ticketDebug?.setAttribute(
                'aria-busy',
                'false'
            );
        }
    );
	
  void loadIncidents().catch((error) => showError(error.message));
  const transportTab = document.getElementById('incidentWorkbenchTransportTab');
  transportTab?.addEventListener('shown.bs.tab', () => {
    if (!state.transportOverviewLoadedAt) void loadTransportOverview().catch(error => showError(error.message));
  });
  if (transportNodes.inboundList && transportTab?.classList.contains('active')) {
    void loadTransportOverview().catch((error) => showError(error.message));
  }
})();
