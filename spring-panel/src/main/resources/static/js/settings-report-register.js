(function () {
  if (window.SettingsReportRegister) return;
  function create(options) {
    const modal = document.getElementById('reportingModal');
    const business = modal?.querySelector('[data-reporting-business]');
    const status = modal?.querySelector('[data-reporting-status]');
    const feedback = modal?.querySelector('[data-report-register-feedback]');
    const preview = modal?.querySelector('[data-report-register-preview]');
    const download = modal?.querySelector('[data-report-register-export]');
    const tbody = modal?.querySelector('[data-report-register-rows]');
    const wrap = modal?.querySelector('[data-report-register-preview-wrap]');
    const delivery = modal?.querySelector('[data-report-delivery-status]');
    let businessesLoaded = false, businessesPending = null, busy = false;
    const say = message => { if (feedback) feedback.textContent = message; };
    function hydrate(config) {
      if (business) business.value = String(config.business_id ?? '');
      if (status) status.value = config.status || '';
    }
    function collect() { return { business_id: business?.value ? Number(business.value) : null, status: status?.value || '' }; }
    async function read(response) {
      if (response.status === 401) throw Error('Сессия истекла. Войдите в панель заново.');
      if (response.status === 403) throw Error('Нужны права на автоотчёты, страницу «Диалоги» и выбранный бизнес.');
      const data = await response.json().catch(() => null);
      if (!response.ok || !data) throw Error(data?.detail || data?.error || `Сервер не подтвердил действие (HTTP ${response.status}).`);
      return data;
    }
    async function loadBusinesses() {
      if (!business || businessesLoaded) return;
      if (businessesPending) return businessesPending;
      business.disabled = true;
      businessesPending = (async () => {
        const rows = await read(await fetch('/api/business-scope/businesses', { credentials: 'same-origin', signal: AbortSignal.timeout(15000) }));
        if (!Array.isArray(rows)) throw Error('Не удалось прочитать список бизнесов.');
        const selected = String(options.getConfig().business_id ?? '');
        business.replaceChildren(new Option('Все доступные бизнесы', ''));
        for (const row of rows) business.add(new Option(row.displayName || row.code || String(row.id), String(row.id)));
        if (selected && !rows.some(row => String(row.id) === selected)) business.add(new Option('Сохранённый бизнес недоступен', selected));
        business.value = selected;
        businessesLoaded = true;
      })().finally(() => {
        businessesPending = null;
        if (window.SettingsPermissions?.canEdit('reporting') !== false) business.disabled = false;
      });
      return businessesPending;
    }
    const date = value => value ? new Intl.DateTimeFormat('ru-RU', { timeZone: 'Europe/Moscow', dateStyle: 'short', timeStyle: 'short' }).format(new Date(value)) : '—';
    async function perform(kind) {
      if (busy) return;
      const period = modal.querySelector('[data-reporting-period]');
      if (!period.checkValidity()) { period.reportValidity(); return; }
      busy = true;
      for (const button of [preview, download]) if (button) { button.disabled = true; button.setAttribute('aria-busy', 'true'); }
      say(kind === 'preview' ? 'Формируем предпросмотр…' : 'Формируем CSV…');
      try {
        await loadBusinesses();
        const response = await fetch('/api/settings/report-register/' + kind, {
          method: 'POST', credentials: 'same-origin', signal: AbortSignal.timeout(45000),
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ periodDays: Number(period.value), businessId: collect().business_id, status: collect().status }),
        });
        if (kind === 'preview') {
          const report = await read(response);
          if (!Array.isArray(report.rows)) throw Error('Сервер не вернул реестр.');
          tbody.replaceChildren();
          for (const row of report.rows) {
            const tr = document.createElement('tr');
            for (const value of [row.number, [row.business, row.location].filter(Boolean).join(' · '), row.client || row.username,
              ({ pending: 'Новое', open: 'В работе', resolved: 'Решено', closed: 'Закрыто' })[row.status] || row.status, date(row.createdAt)]) {
              const td = document.createElement('td'); td.textContent = value || '—'; tr.append(td);
            }
            tbody.append(tr);
          }
          wrap.classList.remove('d-none');
          say(`${report.from} — ${report.through} · Найдено: ${report.total}. Показаны последние ${report.rows.length}.`
            + (report.total > report.maximumRows ? ` Для выгрузки сократите выборку до ${report.maximumRows} строк.` : ''));
        } else {
          if (!response.ok || !response.headers.get('content-type')?.includes('text/csv')) { await read(response); throw Error('Сервер не вернул CSV.'); }
          const blob = await response.blob();
          const objectUrl = URL.createObjectURL(blob);
          const link = document.createElement('a'); link.href = objectUrl;
          link.download = response.headers.get('content-disposition')?.match(/filename=([a-z0-9._-]+)/i)?.[1] || 'appeals.csv';
          document.body.append(link); link.click(); link.remove(); setTimeout(() => URL.revokeObjectURL(objectUrl), 0);
          say('CSV сформирован и передан браузеру для скачивания.');
        }
      } catch (error) { say(error.name === 'TimeoutError' ? 'Формирование заняло слишком много времени. Сократите период и повторите.' : error.message); }
      finally {
        busy = false;
        for (const button of [preview, download]) if (button) { button.disabled = false; button.removeAttribute('aria-busy'); }
      }
    }
    async function refreshStatus() {
      if (!delivery) return;
      try {
        const state = await read(await fetch('/api/settings/report-register/status', { credentials: 'same-origin', cache: 'no-store', signal: AbortSignal.timeout(15000) }));
        const last = state.last?.[0];
        const names = { pending: 'В очереди', preparing: 'Формируется файл', sending: 'Отправляется', sent: 'Доставлен в Telegram',
          failed: 'Ошибка отправки', unknown: 'Доставка не подтверждена — проверьте получателя', cancelled: 'Отменён после изменения шаблона' };
        delivery.textContent = (state.configured ? state.enabled ? 'Автоотправка включена.' : 'Автоотправка выключена.'
          : 'Старый шаблон не запущен. Проверьте параметры и сохраните его заново.')
          + (last ? ` Последняя отправка: ${names[last.status] || last.status} · ${date(last.scheduled_for)}. ${last.error || ''}` : ' Отправок ещё не было.');
      } catch (error) { delivery.textContent = error.message; }
    }
    function init() {
      preview?.addEventListener('click', () => perform('preview'));
      download?.addEventListener('click', () => perform('export'));
      modal?.querySelector('[data-report-delivery-refresh]')?.addEventListener('click', refreshStatus);
    }
    return { init, hydrate, collect, loadBusinesses, refreshStatus };
  }
  window.SettingsReportRegister = Object.freeze({ create });
}());
