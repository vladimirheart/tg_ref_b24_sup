(function () {
  document.getElementById('uiKitSaveExample')?.addEventListener('click', event => {
    const button = event.currentTarget, content = button.innerHTML;
    button.disabled = true; button.setAttribute('aria-busy', 'true');
    button.innerHTML = '<span class="spinner-border spinner-border-sm" aria-hidden="true"></span>';
    document.getElementById('uiKitSaveExampleStatus').textContent = 'Сохранение образца…';
    window.setTimeout(() => {
      button.innerHTML = content; button.disabled = false; button.removeAttribute('aria-busy');
      document.getElementById('uiKitSaveExampleStatus').textContent = 'Образец сохранён';
    }, 500);
  });
  document.getElementById('uiKitApplyFilter')?.addEventListener('click', () => {
    const active = !!document.getElementById('uiKitFilterValue').value.trim();
    document.querySelector('[aria-controls="uiKitFilterExample"]')?.classList.toggle('has-active-filter', active);
    document.getElementById('uiKitFilterStatus').textContent = active ? 'Применено условий: 1' : 'Условия не заданы';
  });
  let examplePage = 2;
  document.querySelectorAll('[data-ui-kit-page-step]').forEach(button => button.addEventListener('click', () => {
    examplePage = Math.max(1, Math.min(5, examplePage + Number(button.dataset.uiKitPageStep)));
    document.getElementById('uiKitPageNumber').textContent = `${examplePage} / 5`;
    document.getElementById('uiKitPageRange').textContent = `Показано ${(examplePage - 1) * 20 + 1}–${examplePage * 20} из 100`;
    document.querySelectorAll('[data-ui-kit-page-step]').forEach(control => { control.disabled = Number(control.dataset.uiKitPageStep) < 0 ? examplePage === 1 : examplePage === 5; });
  }));
  function refreshTokenValues() {
    const styles = getComputedStyle(document.documentElement);

    document
      .querySelectorAll('[data-ui-token]')
      .forEach((element) => {
        const token = element.dataset.uiToken;

        if (!token) {
          return;
        }

        element.textContent =
          styles.getPropertyValue(token).trim() || '—';
      });
  }

  function refreshControls() {
    const runtime = window.ThemeRuntime;

    if (!runtime) {
      return;
    }

    const theme = runtime.getTheme();
    const palette = runtime.getPalette();

    document
      .querySelectorAll('[data-ui-kit-theme]')
      .forEach((button) => {
        const active =
          button.dataset.uiKitTheme === theme;

        button.classList.toggle('is-active', active);
        button.setAttribute(
          'aria-pressed',
          active ? 'true' : 'false'
        );
      });

    document
      .querySelectorAll('[data-ui-kit-palette]')
      .forEach((button) => {
        const active =
          button.dataset.uiKitPalette === palette;

        button.classList.toggle('is-active', active);
        button.setAttribute(
          'aria-pressed',
          active ? 'true' : 'false'
        );
      });
  }

  function refresh() {
    requestAnimationFrame(() => {
      refreshControls();
      refreshTokenValues();
    });
  }

  document
    .querySelectorAll('[data-ui-kit-theme]')
    .forEach((button) => {
      button.addEventListener('click', () => {
        const theme = button.dataset.uiKitTheme;

        if (
          theme &&
          window.ThemeRuntime
        ) {
          window.ThemeRuntime.setTheme(theme);
          refresh();
        }
      });
    });

  document
    .querySelectorAll('[data-ui-kit-palette]')
    .forEach((button) => {
      button.addEventListener('click', () => {
        const palette =
          button.dataset.uiKitPalette;

        if (
          palette &&
          window.ThemeRuntime
        ) {
          window.ThemeRuntime.setPalette(palette);
          refresh();
        }
      });
    });

  document.addEventListener(
    'theme:change',
    refresh
  );

  document.addEventListener(
    'theme:palette-change',
    refresh
  );

  refresh();
})();