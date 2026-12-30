(function () {
  if (window.SettingsLocationsTreeRuntime) {
    return;
  }

  const LOCATION_STATUS_OPTIONS = [
    'Активен',
    'Закрыт',
    'Готовится к запуску',
    'Приостановлен',
    'Заморожен',
  ];
  const DEFAULT_LOCATION_STATUS = LOCATION_STATUS_OPTIONS[0];
  const CLOSED_LOCATION_STATUS = 'Закрыт';
  const LOCATION_STATUS_CLASS_MAP = {
    Активен: 'status-active',
    Закрыт: 'status-closed',
    'Готовится к запуску': 'status-prelaunch',
    Приостановлен: 'status-paused',
    Заморожен: 'status-frozen',
  };
  const LOCATION_STATUS_DEFAULT_CLASS = 'status-default';
  const EDIT_ICON_HTML = '<i class="bi bi-pencil"></i>';
  const SAVE_ICON_HTML = '<i class="bi bi-check-lg"></i>';
  const DELETE_ICON_HTML = '<i class="bi bi-trash"></i>';
  const COLLAPSE_ICON_HTML = '<i class="bi bi-chevron-down"></i>';
  const EXPAND_ICON_HTML = '<i class="bi bi-chevron-right"></i>';

  function defaultNotify(message, type = 'info') {
    console.log(message);
  }

  function sanitizeStatusesMap(source) {
    const result = {};
    if (!source || typeof source !== 'object') {
      return result;
    }
    Object.entries(source).forEach(([key, value]) => {
      if (typeof key !== 'string') {
        return;
      }
      const raw = typeof value === 'string' ? value.trim() : '';
      result[key] = LOCATION_STATUS_OPTIONS.includes(raw) ? raw : DEFAULT_LOCATION_STATUS;
    });
    return result;
  }

  function sortObjectAlphabetically(obj) {
    if (!obj || typeof obj !== 'object') {
      return {};
    }
    return Object.keys(obj)
      .sort((left, right) => left.localeCompare(right))
      .reduce((sorted, key) => {
        sorted[key] = obj[key];
        return sorted;
      }, {});
  }

  function sortArrayAlphabetically(arr) {
    return Array.isArray(arr) ? arr.slice().sort((left, right) => left.localeCompare(right)) : [];
  }

  function normalizeLocationTree(tree) {
    if (!tree || typeof tree !== 'object') {
      return {};
    }
    const normalized = {};
    Object.keys(tree)
      .sort((left, right) => left.localeCompare(right))
      .forEach((business) => {
        const types = tree[business];
        if (!types || typeof types !== 'object') {
          normalized[business] = {};
          return;
        }
        const sortedTypes = {};
        Object.keys(types)
          .sort((left, right) => left.localeCompare(right))
          .forEach((type) => {
            const cities = types[type];
            if (Array.isArray(cities)) {
              sortedTypes[type] = sortArrayAlphabetically(cities);
            } else if (cities && typeof cities === 'object') {
              const sortedCities = {};
              Object.keys(cities)
                .sort((left, right) => left.localeCompare(right))
                .forEach((city) => {
                  sortedCities[city] = sortArrayAlphabetically(cities[city]);
                });
              sortedTypes[type] = sortedCities;
            } else {
              sortedTypes[type] = {};
            }
          });
        normalized[business] = sortedTypes;
      });
    return normalized;
  }

  function sanitizeMetaMap(source) {
    const result = {};
    if (!source || typeof source !== 'object') {
      return result;
    }
    Object.entries(source).forEach(([key, value]) => {
      if (typeof key !== 'string' || !value || typeof value !== 'object') {
        return;
      }
      const country = typeof value.country === 'string' ? value.country.trim() : '';
      const partnerType = typeof value.partner_type === 'string' ? value.partner_type.trim() : '';
      const manualOverride = value.iiko_sync_manual_override === true;
      const overwriteOnce = value.iiko_sync_overwrite_once === true;
      const sourceName = typeof value.iiko_sync_source_name === 'string' ? value.iiko_sync_source_name.trim() : '';
      if (!country && !partnerType && !manualOverride && !overwriteOnce) {
        return;
      }
      result[key] = { country, partner_type: partnerType, iiko_sync_manual_override: manualOverride, iiko_sync_overwrite_once: overwriteOnce, iiko_sync_source_name: sourceName };
    });
    return result;
  }

  function resolveConfig(options) {
    const config = options && typeof options.config === 'object' ? options.config : null;
    return config && !Array.isArray(config) ? config : {};
  }

  function readConfigObject(config, key) {
    const value = config && typeof config[key] === 'object' ? config[key] : null;
    return value && !Array.isArray(value) ? value : null;
  }

  function serializeLocationsState(state) {
    const source = state && typeof state === 'object' ? state : {};
    return {
      tree: normalizeLocationTree(source.tree),
      statuses: sanitizeStatusesMap(source.statuses),
      city_meta: sanitizeMetaMap(source.city_meta),
      location_meta: sanitizeMetaMap(source.location_meta),
    };
  }

  function createRuntime(options = {}) {
    const collapsedLocationNodes = new Set();
    let defaultCollapseSeeded = false;
    let showClosedLocations = false;
    const config = resolveConfig(options);
    const initialLocations = readConfigObject(config, 'tree') || options.initialLocations || {};
    const hasInitialLocationsPayload = initialLocations && typeof initialLocations === 'object'
      ? Object.keys(initialLocations).length > 0
      : false;
    const confirmDialog = typeof options.confirmDialog === 'function'
      ? options.confirmDialog
      : async message => await window.PanelDialogs.confirm(message);
    const promptDialog = typeof options.promptDialog === 'function'
      ? options.promptDialog
      : async (message, defaultValue = '') => await window.PanelDialogs.prompt(message, defaultValue);
    const popup = typeof options.showPopup === 'function'
      ? options.showPopup
      : defaultNotify;
    const state = {
      tree:
        initialLocations &&
        typeof initialLocations === 'object' &&
        initialLocations.tree &&
        typeof initialLocations.tree === 'object'
          ? normalizeLocationTree(initialLocations.tree)
          : normalizeLocationTree(initialLocations || {}),
      statuses: sanitizeStatusesMap(
        initialLocations && typeof initialLocations === 'object'
          ? initialLocations.statuses
          : {},
      ),
      city_meta: sanitizeMetaMap(
        initialLocations && typeof initialLocations === 'object'
          ? initialLocations.city_meta
          : {},
      ),
      location_meta: sanitizeMetaMap(
        initialLocations && typeof initialLocations === 'object'
          ? initialLocations.location_meta
          : {},
      ),
      locationsLoaded: hasInitialLocationsPayload,
      locationsLoadingPromise: null,
    };

    function applyLocationsPayload(payload) {
      const effectiveLocations = payload && typeof payload === 'object' ? payload : {};
      state.tree =
        effectiveLocations &&
        typeof effectiveLocations === 'object' &&
        effectiveLocations.tree &&
        typeof effectiveLocations.tree === 'object'
          ? normalizeLocationTree(effectiveLocations.tree)
          : normalizeLocationTree(effectiveLocations || {});
      state.statuses = sanitizeStatusesMap(
        effectiveLocations && typeof effectiveLocations === 'object'
          ? effectiveLocations.statuses
          : {},
      );
      state.city_meta = sanitizeMetaMap(
        effectiveLocations && typeof effectiveLocations === 'object'
          ? effectiveLocations.city_meta
          : {},
      );
      state.location_meta = sanitizeMetaMap(
        effectiveLocations && typeof effectiveLocations === 'object'
          ? effectiveLocations.location_meta
          : {},
      );
      state.locationsLoaded = true;
    }

    function ensureLocationsLoaded(forceReload = false) {
      if (!forceReload && state.locationsLoaded) {
        return Promise.resolve(state);
      }
      if (state.locationsLoadingPromise) {
        return state.locationsLoadingPromise;
      }
      const fetchPageDataSection = window.SettingsRuntimeAccess?.fetchPageDataSection;
      if (typeof fetchPageDataSection !== 'function') {
        state.locationsLoaded = true;
        return Promise.resolve(state);
      }
      state.locationsLoadingPromise = fetchPageDataSection('locations', forceReload ? { force: true } : {})
        .then((section) => {
          applyLocationsPayload(section?.tree);
          return state;
        })
        .finally(() => {
          state.locationsLoadingPromise = null;
        });
      return state.locationsLoadingPromise;
    }

    function getState() {
      return state.locationsLoaded ? serializeLocationsState(state) : null;
    }

    function isLoaded() {
      return Boolean(state.locationsLoaded);
    }

    function makeStatusKey(level, ...parts) {
      return [level].concat(parts).join('::');
    }

    function makeCityMetaKey(business, typeName, cityName) {
      return [business, typeName, cityName].map((part) => (part || '').trim()).join('::');
    }

    function makeLocationMetaKey(business, typeName, cityName, locationName) {
      return [business, typeName, cityName, locationName].map((part) => (part || '').trim()).join('::');
    }

    function readNodeMeta(mapName, key) {
      const storage = state && typeof state === 'object' ? state[mapName] : null;
      const raw = storage && typeof storage === 'object' ? storage[key] : null;
      if (!raw || typeof raw !== 'object') {
        return { country: '', partner_type: '', iiko_sync_manual_override: false, iiko_sync_overwrite_once: false, iiko_sync_source_name: '' };
      }
      return {
        country: typeof raw.country === 'string' ? raw.country.trim() : '',
        partner_type: typeof raw.partner_type === 'string' ? raw.partner_type.trim() : '',
        iiko_sync_manual_override: raw.iiko_sync_manual_override === true,
        iiko_sync_overwrite_once: raw.iiko_sync_overwrite_once === true,
        iiko_sync_source_name: typeof raw.iiko_sync_source_name === 'string' ? raw.iiko_sync_source_name.trim() : '',
      };
    }

    function writeNodeMeta(mapName, key, meta) {
      if (!state[mapName] || typeof state[mapName] !== 'object') {
        state[mapName] = {};
      }
      const country = typeof meta.country === 'string' ? meta.country.trim() : '';
      const partnerType = typeof meta.partner_type === 'string' ? meta.partner_type.trim() : '';
      if (!country && !partnerType) {
        delete state[mapName][key];
        return;
      }
      state[mapName][key] = { country, partner_type: partnerType, iiko_sync_manual_override: meta.iiko_sync_manual_override === true, iiko_sync_overwrite_once: meta.iiko_sync_overwrite_once === true, iiko_sync_source_name: typeof meta.iiko_sync_source_name === 'string' ? meta.iiko_sync_source_name.trim() : '' };
    }

    function getStatus(level, ...parts) {
      const key = makeStatusKey(level, ...parts);
      const stored = state.statuses && state.statuses[key];
      if (typeof stored === 'string' && LOCATION_STATUS_OPTIONS.includes(stored)) {
        return stored;
      }
      return DEFAULT_LOCATION_STATUS;
    }

    function setStatus(level, parts, status) {
      const resolved = LOCATION_STATUS_OPTIONS.includes(status) ? status : DEFAULT_LOCATION_STATUS;
      const key = makeStatusKey(level, ...parts);
      state.statuses[key] = resolved;
    }

    function renameStatusEntries(level, context, oldName, newName) {
      if (!oldName || oldName === newName) {
        return;
      }
      const updates = [];
      Object.keys(state.statuses || {}).forEach((key) => {
        const parts = key.split('::');
        const kind = parts[0];
        if (level === 'business') {
          if (parts[1] === oldName) {
            parts[1] = newName;
            updates.push([key, parts.join('::')]);
          }
        } else if (level === 'type') {
          if (['type', 'city', 'location'].includes(kind) && parts[1] === context.business && parts[2] === oldName) {
            parts[2] = newName;
            updates.push([key, parts.join('::')]);
          }
        } else if (level === 'city') {
          if (['city', 'location'].includes(kind)
            && parts[1] === context.business
            && parts[2] === context.type
            && parts[3] === oldName) {
            parts[3] = newName;
            updates.push([key, parts.join('::')]);
          }
        } else if (level === 'location') {
          if (kind === 'location'
            && parts[1] === context.business
            && parts[2] === context.type
            && parts[3] === context.city
            && parts[4] === oldName) {
            parts[4] = newName;
            updates.push([key, parts.join('::')]);
          }
        }
      });
      updates.forEach(([oldKey, newKey]) => {
        state.statuses[newKey] = state.statuses[oldKey];
        if (oldKey !== newKey) {
          delete state.statuses[oldKey];
        }
      });
    }

    function removeStatusEntries(level, context, targetName) {
      Object.keys(state.statuses || {}).forEach((key) => {
        const parts = key.split('::');
        const kind = parts[0];
        let shouldDelete = false;
        if (level === 'business') {
          shouldDelete = parts[1] === targetName;
        } else if (level === 'type') {
          shouldDelete = ['type', 'city', 'location'].includes(kind)
            && parts[1] === context.business
            && parts[2] === targetName;
        } else if (level === 'city') {
          shouldDelete = ['city', 'location'].includes(kind)
            && parts[1] === context.business
            && parts[2] === context.type
            && parts[3] === targetName;
        } else if (level === 'location') {
          shouldDelete = kind === 'location'
            && parts[1] === context.business
            && parts[2] === context.type
            && parts[3] === context.city
            && parts[4] === targetName;
        }
        if (shouldDelete) {
          delete state.statuses[key];
        }
      });
    }

    function makeCollapseKey(level, ...parts) {
      return ['collapse', level].concat(parts).join('::');
    }

    function pruneCollapsedNodes(tree) {
      const validKeys = new Set();
      Object.keys(tree || {}).forEach((business) => {
        validKeys.add(makeCollapseKey('business', business));
        const types = tree[business] || {};
        if (types && typeof types === 'object') {
          Object.keys(types).forEach((type) => {
            validKeys.add(makeCollapseKey('type', business, type));
            const cities = types[type];
            if (cities && typeof cities === 'object' && !Array.isArray(cities)) {
              Object.keys(cities).forEach((city) => {
                validKeys.add(makeCollapseKey('city', business, type, city));
              });
            }
          });
        }
      });
      Array.from(collapsedLocationNodes).forEach((key) => {
        if (!validKeys.has(key)) {
          collapsedLocationNodes.delete(key);
        }
      });
    }

    function setupTreeToggle(button, childrenList, key) {
      if (!(button instanceof HTMLElement) || !(childrenList instanceof HTMLElement) || !key) {
        return;
      }
      button.setAttribute('data-no-toggle', 'true');
      let isCollapsed = collapsedLocationNodes.has(key);

      const setCollapsed = (nextState) => {
        isCollapsed = nextState;
        if (isCollapsed) {
          collapsedLocationNodes.add(key);
        } else {
          collapsedLocationNodes.delete(key);
        }
        childrenList.classList.toggle('is-collapsed', isCollapsed);
        button.setAttribute('aria-expanded', isCollapsed ? 'false' : 'true');
        button.innerHTML = isCollapsed ? EXPAND_ICON_HTML : COLLAPSE_ICON_HTML;
        const title = isCollapsed ? 'Развернуть ветку' : 'Свернуть ветку';
        button.dataset.uiTooltip = title;
        button.setAttribute('aria-label', title);
      };

      button.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        setCollapsed(!isCollapsed);
      });

      setCollapsed(isCollapsed);
    }

    function createStatusSelect(level, parts) {
      const select = document.createElement('select');
      select.className = 'form-select form-select-sm location-status-select';
      select.setAttribute('data-no-toggle', 'true');
      LOCATION_STATUS_OPTIONS.forEach((option) => {
        const opt = document.createElement('option');
        opt.value = option;
        opt.textContent = option;
        select.appendChild(opt);
      });
      select.value = getStatus(level, ...parts);
      select.disabled = true;
      return select;
    }

    function applyStatusStyle(element, status) {
      if (!element) {
        return;
      }
      const classesToRemove = new Set(Object.values(LOCATION_STATUS_CLASS_MAP));
      classesToRemove.add(LOCATION_STATUS_DEFAULT_CLASS);
      classesToRemove.forEach((cls) => {
        if (cls) {
          element.classList.remove(cls);
        }
      });
      const targetClass = LOCATION_STATUS_CLASS_MAP[status] || LOCATION_STATUS_DEFAULT_CLASS;
      if (targetClass) {
        element.classList.add(targetClass);
      }
    }

    function configureEditControls({ input, statusSelect, statusBadge, editButton, deleteButton, onSubmit, onReset }) {
      const fields = [];
      if (input) {
        input.disabled = true;
        input.setAttribute('data-no-toggle', 'true');
        input.dataset.originalValue = input.value;
        fields.push(input);
      }
      if (statusSelect) {
        statusSelect.disabled = true;
        statusSelect.dataset.originalValue = statusSelect.value;
        statusSelect.classList.add('d-none');
        fields.push(statusSelect);
      }
      if (statusBadge) {
        statusBadge.setAttribute('data-no-toggle', 'true');
      }
      if (!editButton) {
        return;
      }
      editButton.dataset.mode = 'view';
      editButton.setAttribute('data-no-toggle', 'true');
      editButton.innerHTML = EDIT_ICON_HTML;
      editButton.dataset.uiTooltip = 'Редактировать';

      if (deleteButton) {
        deleteButton.disabled = true;
        deleteButton.setAttribute('data-no-toggle', 'true');
      }

      const enterEdit = () => {
        fields.forEach((field) => {
          field.disabled = false;
        });
        statusSelect?.classList.remove('d-none');
        statusBadge?.classList.add('d-none');
        editButton.dataset.mode = 'edit';
        editButton.innerHTML = SAVE_ICON_HTML;
        editButton.dataset.uiTooltip = 'Сохранить';
        editButton.classList.remove('btn-outline-secondary');
        editButton.classList.add('btn-outline-success');
        if (deleteButton) {
          deleteButton.disabled = false;
        }
        if (input) {
          input.focus();
          input.select();
        }
      };

      const exitEdit = () => {
        fields.forEach((field) => {
          field.disabled = true;
        });
        statusSelect?.classList.add('d-none');
        if (statusBadge) {
          statusBadge.textContent = statusSelect?.value || DEFAULT_LOCATION_STATUS;
          applyStatusStyle(statusBadge, statusSelect?.value || DEFAULT_LOCATION_STATUS);
          statusBadge.classList.remove('d-none');
        }
        editButton.dataset.mode = 'view';
        editButton.innerHTML = EDIT_ICON_HTML;
        editButton.dataset.uiTooltip = 'Редактировать';
        editButton.classList.remove('btn-outline-success');
        editButton.classList.add('btn-outline-secondary');
        if (deleteButton) {
          deleteButton.disabled = true;
        }
      };

      const resetFields = () => {
        if (typeof onReset === 'function') {
          onReset();
          return;
        }
        if (input) {
          input.value = input.dataset.originalValue || input.value;
        }
        if (statusSelect) {
          statusSelect.value = statusSelect.dataset.originalValue || statusSelect.value;
        }
      };

      const applySubmit = () => {
        if (typeof onSubmit !== 'function') {
          exitEdit();
          return;
        }
        const nameValue = input ? (input.value || '').trim() : '';
        const statusValue = statusSelect ? statusSelect.value : undefined;
        const result = onSubmit(nameValue, { status: statusValue });
        if (result === false) {
          return;
        }
        if (input) {
          input.dataset.originalValue = input.value;
        }
        if (statusSelect) {
          statusSelect.dataset.originalValue = statusSelect.value;
        }
        exitEdit();
      };

      editButton.addEventListener('click', () => {
        if (editButton.dataset.mode === 'edit') {
          applySubmit();
        } else {
          enterEdit();
        }
      });

      if (input) {
        input.addEventListener('keydown', (event) => {
          if (event.key === 'Enter') {
            event.preventDefault();
            applySubmit();
          } else if (event.key === 'Escape') {
            event.preventDefault();
            resetFields();
            exitEdit();
          }
        });
      }

      if (statusSelect) {
        statusSelect.addEventListener('keydown', (event) => {
          if (event.key === 'Escape') {
            event.preventDefault();
            resetFields();
            exitEdit();
          }
        });
      }
    }

    async function confirmMultipleTimes(message, attempts = 3) {
      const total = Number.isFinite(Number(attempts)) && attempts > 0 ? Math.ceil(attempts) : 1;
      for (let index = 1; index <= total; index += 1) {
        const suffix = total > 1 ? `\nПодтвердите действие (${index}/${total})` : '';
        if (!(await confirmDialog(`${message}${suffix}`))) {
          return false;
        }
      }
      return true;
    }

    function isLocationClosed(businessName, typeName, cityName, locationName) {
      return getStatus('location', businessName, typeName, cityName, locationName) === CLOSED_LOCATION_STATUS;
    }

    function getTypeMetrics(businessName, typeName, cities) {
      if (!cities || typeof cities !== 'object') {
        return { cityCount: 0, locationCount: 0, closedLocationCount: 0 };
      }
      const cityNames = Object.keys(cities);
      let locationCount = 0;
      let closedLocationCount = 0;
      cityNames.forEach((cityName) => {
        const entries = Array.isArray(cities[cityName]) ? cities[cityName] : [];
        locationCount += entries.length;
        closedLocationCount += entries.filter((locationName) =>
          isLocationClosed(businessName, typeName, cityName, locationName)).length;
      });
      return { cityCount: cityNames.length, locationCount, closedLocationCount };
    }

    function getBusinessMetrics(businessName, types) {
      const typeNames = types && typeof types === 'object' ? Object.keys(types) : [];
      let cityCount = 0;
      let locationCount = 0;
      let closedLocationCount = 0;
      typeNames.forEach((typeName) => {
        const metrics = getTypeMetrics(businessName, typeName, types[typeName]);
        cityCount += metrics.cityCount;
        locationCount += metrics.locationCount;
        closedLocationCount += metrics.closedLocationCount;
      });
      return { typeCount: typeNames.length, cityCount, locationCount, closedLocationCount };
    }

    function createLocationMeta(badges) {
      const normalized = Array.isArray(badges)
        ? badges.filter((badge) => badge && typeof badge.label === 'string')
        : [];
      if (!normalized.length) {
        return null;
      }
      const meta = document.createElement('div');
      meta.className = 'location-node-meta';
      normalized.forEach(({ label, value, tone }) => {
        const badge = document.createElement('span');
        badge.className = 'badge rounded-pill location-node-meta__badge';
        if (tone === 'closed') {
          badge.classList.add('is-closed-count');
        }
        badge.textContent = `${label}: ${value}`;
        meta.appendChild(badge);
      });
      return meta;
    }

    function createLocationTreeRow(level, { name, statusPath, onSubmit, onReset, onDelete, collapsible = false }) {
      const row = document.createElement('div');
      row.className = 'location-tree-row';
      row.dataset.locationLevel = level;

      let toggleButton = null;
      if (collapsible) {
        toggleButton = document.createElement('button');
        toggleButton.type = 'button';
        toggleButton.className = 'btn btn-sm btn-outline-secondary btn-icon location-tree-toggle';
        toggleButton.innerHTML = COLLAPSE_ICON_HTML;
        toggleButton.dataset.uiTooltip = 'Свернуть ветку';
        toggleButton.setAttribute('aria-expanded', 'true');
        row.appendChild(toggleButton);
      }

      const bubble = document.createElement('div');
      bubble.className = 'location-structure-row location-tree-bubble';
      bubble.dataset.locationLevel = level;
      row.appendChild(bubble);

      const input = document.createElement('input');
      input.type = 'text';
      input.className = 'form-control form-control-sm location-name-input';
      input.value = name;
      bubble.appendChild(input);

      const controls = document.createElement('div');
      controls.className = 'location-tree-controls';
      row.appendChild(controls);

      const statusContainer = document.createElement('div');
      statusContainer.className = 'location-status-wrapper';
      const statusSelect = createStatusSelect(level, statusPath);
      const statusBadge = document.createElement('span');
      statusBadge.className = 'badge rounded-pill location-status-badge';
      statusBadge.textContent = statusSelect.value;
      applyStatusStyle(statusBadge, statusSelect.value);
      statusContainer.appendChild(statusBadge);
      statusContainer.appendChild(statusSelect);
      controls.appendChild(statusContainer);

      const actions = document.createElement('div');
      actions.className = 'location-actions';
      controls.appendChild(actions);

      const editButton = document.createElement('button');
      editButton.type = 'button';
      editButton.className = 'btn btn-sm btn-outline-secondary btn-icon';
      editButton.innerHTML = EDIT_ICON_HTML;
      editButton.dataset.uiTooltip = 'Редактировать';
      actions.appendChild(editButton);

      let deleteButton = null;
      if (typeof onDelete === 'function') {
        deleteButton = document.createElement('button');
        deleteButton.type = 'button';
        deleteButton.className = 'btn btn-sm btn-outline-danger btn-icon';
        deleteButton.innerHTML = DELETE_ICON_HTML;
        deleteButton.dataset.uiTooltip = 'Удалить';
        deleteButton.addEventListener('click', () => onDelete());
        actions.appendChild(deleteButton);
      }

      configureEditControls({
        input,
        statusSelect,
        statusBadge,
        editButton,
        deleteButton,
        onSubmit,
        onReset,
      });

      const updateAppearance = () => {
        applyStatusStyle(bubble, statusSelect.value);
        statusBadge.textContent = statusSelect.value;
        applyStatusStyle(statusBadge, statusSelect.value);
        row.classList.toggle('is-closed', statusSelect.value === CLOSED_LOCATION_STATUS);
      };
      statusSelect.addEventListener('change', updateAppearance);
      updateAppearance();

      return {
        row,
        input,
        statusSelect,
        actions,
        editButton,
        deleteButton,
        toggleButton,
      };
    }

    function createLocationLeaf(businessName, typeName, cityName, locationName) {
      const item = document.createElement('li');
      item.className = 'org-tree__item location-tree__item location-level-location';

      const { row, input, statusSelect } = createLocationTreeRow('location', {
        name: locationName,
        statusPath: [businessName, typeName, cityName, locationName],
        onSubmit: (newName, meta) =>
          updateLocation(
            businessName,
            typeName,
            cityName,
            locationName,
            newName || locationName,
            meta.status,
          ),
        onReset: () => {
          input.value = locationName;
          statusSelect.value = getStatus('location', businessName, typeName, cityName, locationName);
        },
        onDelete: () => removeLocation(businessName, typeName, cityName, locationName),
      });

      const locationMeta = readNodeMeta('location_meta', makeLocationMetaKey(businessName, typeName, cityName, locationName));
      const meta = createLocationMeta([
        ...(locationMeta.country ? [{ label: 'Страна', value: locationMeta.country }] : []),
        ...(locationMeta.partner_type ? [{ label: 'Тип партнёра', value: locationMeta.partner_type }] : []),
      ]);

      const card = document.createElement('div');
      card.className = 'location-tree-card';
      card.classList.toggle('is-closed', isLocationClosed(businessName, typeName, cityName, locationName));
      card.appendChild(row);
      if (meta) {
        card.appendChild(meta);
      }
      const syncButton = document.createElement('button');
      syncButton.type = 'button';
      syncButton.className = 'btn btn-sm btn-outline-secondary mt-1';
      syncButton.textContent = locationMeta.iiko_sync_overwrite_once ? 'iiko вернёт имя при следующем обновлении' : 'Разрешить iiko вернуть имя';
      syncButton.disabled = locationMeta.iiko_sync_overwrite_once;
      syncButton.addEventListener('click', () => {
        writeNodeMeta('location_meta', makeLocationMetaKey(businessName, typeName, cityName, locationName), {
          ...locationMeta,
          iiko_sync_manual_override: true,
          iiko_sync_overwrite_once: true,
        });
        buildLocationsTree();
      });
      card.appendChild(syncButton);
      item.appendChild(card);

      return item;
    }

    function createCityNode(businessName, typeName, cityName, locations) {
      const item = document.createElement('li');
      item.className = 'org-tree__item location-tree__item location-level-city';

      const locationNames = Array.isArray(locations) ? locations : [];
      const closedLocationCount = locationNames.filter((locationName) =>
        isLocationClosed(businessName, typeName, cityName, locationName)).length;
      const visibleLocationNames = showClosedLocations
        ? locationNames
        : locationNames.filter((locationName) => !isLocationClosed(businessName, typeName, cityName, locationName));
      const collapseKey = makeCollapseKey('city', businessName, typeName, cityName);

      const { row, input, statusSelect, actions, toggleButton } = createLocationTreeRow('city', {
        name: cityName,
        statusPath: [businessName, typeName, cityName],
        onSubmit: (newName, meta) =>
          updateCity(businessName, typeName, cityName, newName || cityName, meta.status),
        onReset: () => {
          input.value = cityName;
          statusSelect.value = getStatus('city', businessName, typeName, cityName);
        },
        onDelete: () => removeCity(businessName, typeName, cityName),
        collapsible: visibleLocationNames.length > 0,
      });

      const addLocationBtn = document.createElement('button');
      addLocationBtn.type = 'button';
      addLocationBtn.className = 'btn btn-sm btn-outline-success';
      addLocationBtn.textContent = '+ Локация';
      addLocationBtn.addEventListener('click', () => addLocation(businessName, typeName, cityName));
      actions.appendChild(addLocationBtn);

      const cityMeta = readNodeMeta('city_meta', makeCityMetaKey(businessName, typeName, cityName));
      const meta = createLocationMeta([
        { label: 'Локаций', value: locationNames.length },
        { label: 'Закрытых', value: closedLocationCount, tone: closedLocationCount > 0 ? 'closed' : '' },
        ...(cityMeta.country ? [{ label: 'Страна', value: cityMeta.country }] : []),
        ...(cityMeta.partner_type ? [{ label: 'Тип партнёра', value: cityMeta.partner_type }] : []),
      ]);

      const card = document.createElement('div');
      card.className = 'location-tree-card';
      card.classList.toggle('is-closed', getStatus('city', businessName, typeName, cityName) === CLOSED_LOCATION_STATUS);
      card.appendChild(row);
      if (meta) {
        card.appendChild(meta);
      }
      item.appendChild(card);

      if (visibleLocationNames.length) {
        const childrenList = document.createElement('ul');
        childrenList.className = 'org-tree__children location-tree__children list-unstyled';
        visibleLocationNames.forEach((locationName) => {
          childrenList.appendChild(createLocationLeaf(businessName, typeName, cityName, locationName));
        });
        item.appendChild(childrenList);
        setupTreeToggle(toggleButton, childrenList, collapseKey);
      }

      return item;
    }

    function createTypeNode(businessName, typeName, cities) {
      const item = document.createElement('li');
      item.className = 'org-tree__item location-tree__item location-level-type';

      const cityEntries = cities && typeof cities === 'object' ? Object.entries(cities) : [];
      const collapseKey = makeCollapseKey('type', businessName, typeName);

      const { row, input, statusSelect, actions, toggleButton } = createLocationTreeRow('type', {
        name: typeName,
        statusPath: [businessName, typeName],
        onSubmit: (newName, meta) =>
          updateType(businessName, typeName, newName || typeName, meta.status),
        onReset: () => {
          input.value = typeName;
          statusSelect.value = getStatus('type', businessName, typeName);
        },
        onDelete: () => removeType(businessName, typeName),
        collapsible: cityEntries.length > 0,
      });

      const addCityBtn = document.createElement('button');
      addCityBtn.type = 'button';
      addCityBtn.className = 'btn btn-sm btn-outline-success';
      addCityBtn.textContent = '+ Город';
      addCityBtn.addEventListener('click', () => addCityToType(businessName, typeName));
      actions.appendChild(addCityBtn);

      const { cityCount, locationCount, closedLocationCount } = getTypeMetrics(businessName, typeName, cities);
      const meta = createLocationMeta([
        { label: 'Городов', value: cityCount },
        { label: 'Локаций', value: locationCount },
        { label: 'Закрытых', value: closedLocationCount, tone: closedLocationCount > 0 ? 'closed' : '' },
      ]);

      const card = document.createElement('div');
      card.className = 'location-tree-card';
      card.classList.toggle('is-closed', getStatus('type', businessName, typeName) === CLOSED_LOCATION_STATUS);
      card.appendChild(row);
      if (meta) {
        card.appendChild(meta);
      }
      item.appendChild(card);

      if (cityEntries.length) {
        const childrenList = document.createElement('ul');
        childrenList.className = 'org-tree__children location-tree__children list-unstyled';
        cityEntries.forEach(([cityName, cityLocations]) => {
          childrenList.appendChild(createCityNode(businessName, typeName, cityName, cityLocations));
        });
        item.appendChild(childrenList);
        setupTreeToggle(toggleButton, childrenList, collapseKey);
      }

      return item;
    }

    function createBusinessNode(businessName, types) {
      const item = document.createElement('li');
      item.className = 'org-tree__item location-tree__item location-level-business';

      const typeEntries = types && typeof types === 'object' ? Object.entries(types) : [];
      const collapseKey = makeCollapseKey('business', businessName);

      const { row, input, statusSelect, actions, toggleButton } = createLocationTreeRow('business', {
        name: businessName,
        statusPath: [businessName],
        onSubmit: (newName, meta) => updateBusiness(businessName, newName || businessName, meta.status),
        onReset: () => {
          input.value = businessName;
          statusSelect.value = getStatus('business', businessName);
        },
        onDelete: () => removeBusiness(businessName),
        collapsible: typeEntries.length > 0,
      });

      const addTypeBtn = document.createElement('button');
      addTypeBtn.type = 'button';
      addTypeBtn.className = 'btn btn-sm btn-outline-success';
      addTypeBtn.textContent = '+ Тип';
      addTypeBtn.addEventListener('click', () => addTypeToBusiness(businessName));
      actions.appendChild(addTypeBtn);

      const { typeCount, cityCount, locationCount, closedLocationCount } = getBusinessMetrics(businessName, types);
      const meta = createLocationMeta([
        { label: 'Типов', value: typeCount },
        { label: 'Городов', value: cityCount },
        { label: 'Локаций', value: locationCount },
        { label: 'Закрытых', value: closedLocationCount, tone: closedLocationCount > 0 ? 'closed' : '' },
      ]);

      const card = document.createElement('div');
      card.className = 'location-tree-card';
      card.classList.toggle('is-closed', getStatus('business', businessName) === CLOSED_LOCATION_STATUS);
      card.appendChild(row);
      if (meta) {
        card.appendChild(meta);
      }
      item.appendChild(card);

      if (typeEntries.length) {
        const childrenList = document.createElement('ul');
        childrenList.className = 'org-tree__children location-tree__children list-unstyled';
        typeEntries.forEach(([typeName, cities]) => {
          childrenList.appendChild(createTypeNode(businessName, typeName, cities));
        });
        item.appendChild(childrenList);
        setupTreeToggle(toggleButton, childrenList, collapseKey);
      }

      return item;
    }

    function seedDefaultCollapsedNodes(tree) {
      if (defaultCollapseSeeded) {
        return;
      }

      Object.entries(tree || {}).forEach(([business, types]) => {
        if (!types || typeof types !== 'object') {
          return;
        }
        const typeEntries = Object.entries(types);
        if (typeEntries.length > 0) {
          collapsedLocationNodes.add(makeCollapseKey('business', business));
        }
        typeEntries.forEach(([type, cities]) => {
          if (!cities || typeof cities !== 'object' || Array.isArray(cities)) {
            return;
          }
          const cityEntries = Object.entries(cities);
          if (cityEntries.length > 0) {
            collapsedLocationNodes.add(makeCollapseKey('type', business, type));
          }
          cityEntries.forEach(([city, locations]) => {
            if (Array.isArray(locations) && locations.length > 0) {
              collapsedLocationNodes.add(makeCollapseKey('city', business, type, city));
            }
          });
        });
      });

      defaultCollapseSeeded = true;
    }
    function bindClosedLocationsFilter() {
      const control = document.getElementById('locationsShowClosed');
      if (!(control instanceof HTMLInputElement)) {
        return;
      }
      control.checked = showClosedLocations;
      if (control.dataset.locationsClosedFilterBound === 'true') {
        return;
      }
      control.dataset.locationsClosedFilterBound = 'true';
      control.addEventListener('change', () => {
        showClosedLocations = control.checked;
        renderLocationsTree();
      });
    }

    function renderLocationsTree() {
      const container = document.getElementById('locationsEditor');
      if (!(container instanceof HTMLElement)) {
        return;
      }

      state.tree = normalizeLocationTree(state.tree);
      bindClosedLocationsFilter();
      container.innerHTML = '';
      container.classList.remove('is-loading');
      container.removeAttribute('aria-busy');
      container.classList.add('org-tree-wrapper', 'location-tree-wrapper');

      const tree = state.tree || {};
      seedDefaultCollapsedNodes(tree);
      pruneCollapsedNodes(tree);
      const businessNames = Object.keys(tree);
      if (!businessNames.length) {
        const placeholder = document.createElement('div');
        placeholder.className = 'alert alert-info small mb-0';
        placeholder.textContent = 'Пока нет записей. Добавьте бизнес или воспользуйтесь мастером выше.';
        container.appendChild(placeholder);
        return;
      }

      const list = document.createElement('ul');
      list.className = 'org-tree location-tree list-unstyled';
      businessNames.forEach((businessName) => {
        list.appendChild(createBusinessNode(businessName, tree[businessName] || {}));
      });
      container.appendChild(list);
    }

    function buildLocationsTree(runtimeOptions = {}) {
      const container = document.getElementById('locationsEditor');
      if (!(container instanceof HTMLElement)) {
        return;
      }
      const forceReload = Boolean(runtimeOptions && runtimeOptions.forceReload);
      if (forceReload || !state.locationsLoaded) {
        container.classList.add('is-loading');
        container.setAttribute('aria-busy', 'true');
        container.innerHTML = `
          <div class="settings-locations-loading" role="status">
            <span class="spinner-border spinner-border-sm" aria-hidden="true"></span>
            <span>Подготавливаем структуру локаций...</span>
          </div>
        `;
        return ensureLocationsLoaded(forceReload)
          .then(() => {
            renderLocationsTree();
            return state;
          })
          .catch((error) => {
            container.classList.remove('is-loading');
            container.removeAttribute('aria-busy');
            container.innerHTML = `<div class="alert alert-danger small mb-0">${String(error?.message || 'Не удалось загрузить структуру локаций.')}</div>`;
            return state;
          });
      }
      renderLocationsTree();
      return state;
    }

    function updateBusiness(oldName, newName, statusValue) {
      const tree = state.tree || {};
      const currentName = (oldName || '').trim();
      if (!currentName || !Object.prototype.hasOwnProperty.call(tree, currentName)) {
        return false;
      }
      const trimmed = (newName || '').trim() || currentName;
      if (trimmed !== currentName && Object.prototype.hasOwnProperty.call(tree, trimmed)) {
        popup(`Бизнес "${trimmed}" уже существует`);
        return false;
      }
      if (trimmed !== currentName) {
        tree[trimmed] = tree[currentName];
        delete tree[currentName];
        Object.entries(state.city_meta || {}).forEach(([key, value]) => {
          if (key.startsWith(`${currentName}::`)) {
            delete state.city_meta[key];
            state.city_meta[`${trimmed}${key.slice(currentName.length)}`] = value;
          }
        });
        Object.entries(state.location_meta || {}).forEach(([key, value]) => {
          if (key.startsWith(`${currentName}::`)) {
            delete state.location_meta[key];
            state.location_meta[`${trimmed}${key.slice(currentName.length)}`] = value;
          }
        });
        renameStatusEntries('business', {}, currentName, trimmed);
      }
      state.tree = normalizeLocationTree(tree);
      setStatus('business', [trimmed], statusValue || getStatus('business', trimmed));
      buildLocationsTree();
      return true;
    }

    async function addBusiness() {
      await ensureLocationsLoaded();
      const name = (await promptDialog('Название бизнеса:'));
      const trimmed = (name || '').trim();
      if (!trimmed) {
        return;
      }
      if (Object.prototype.hasOwnProperty.call(state.tree || {}, trimmed)) {
        popup(`Бизнес "${trimmed}" уже существует`);
        return;
      }
      state.tree[trimmed] = { 'Новый тип': { 'Новый город': [] } };
      setStatus('business', [trimmed], DEFAULT_LOCATION_STATUS);
      setStatus('type', [trimmed, 'Новый тип'], DEFAULT_LOCATION_STATUS);
      setStatus('city', [trimmed, 'Новый тип', 'Новый город'], DEFAULT_LOCATION_STATUS);
      buildLocationsTree();
    }

    async function removeBusiness(name) {
      if (!(await confirmMultipleTimes(`Удалить бизнес "${name}"?`))) {
        return;
      }
      delete state.tree[name];
      Object.keys(state.city_meta || {}).forEach((key) => {
        if (key.startsWith(`${name}::`)) delete state.city_meta[key];
      });
      Object.keys(state.location_meta || {}).forEach((key) => {
        if (key.startsWith(`${name}::`)) delete state.location_meta[key];
      });
      removeStatusEntries('business', {}, name);
      buildLocationsTree();
    }

    function updateType(business, oldName, newName, statusValue) {
      const tree = state.tree || {};
      const types = tree[business];
      if (!types) {
        return false;
      }
      const currentName = (oldName || '').trim();
      const trimmed = (newName || '').trim() || currentName;
      if (trimmed !== currentName && Object.prototype.hasOwnProperty.call(types, trimmed)) {
        popup(`Тип "${trimmed}" уже существует`);
        return false;
      }
      if (trimmed !== currentName) {
        types[trimmed] = types[currentName];
        delete types[currentName];
        Object.entries(state.city_meta || {}).forEach(([key, value]) => {
          const prefix = `${business}::${currentName}::`;
          if (key.startsWith(prefix)) {
            delete state.city_meta[key];
            state.city_meta[`${business}::${trimmed}::${key.slice(prefix.length)}`] = value;
          }
        });
        Object.entries(state.location_meta || {}).forEach(([key, value]) => {
          const prefix = `${business}::${currentName}::`;
          if (key.startsWith(prefix)) {
            delete state.location_meta[key];
            state.location_meta[`${business}::${trimmed}::${key.slice(prefix.length)}`] = value;
          }
        });
        renameStatusEntries('type', { business }, currentName, trimmed);
      }
      tree[business] = types;
      state.tree = normalizeLocationTree(tree);
      setStatus('type', [business, trimmed], statusValue || getStatus('type', business, trimmed));
      buildLocationsTree();
      return true;
    }

    async function addTypeToBusiness(business) {
      const types = state.tree[business];
      if (!types) {
        return;
      }
      const name = (await promptDialog('Название типа:'));
      const trimmed = (name || '').trim();
      if (!trimmed) {
        return;
      }
      if (Object.prototype.hasOwnProperty.call(types, trimmed)) {
        popup(`Тип "${trimmed}" уже существует`);
        return;
      }
      types[trimmed] = { 'Новый город': [] };
      setStatus('type', [business, trimmed], DEFAULT_LOCATION_STATUS);
      setStatus('city', [business, trimmed, 'Новый город'], DEFAULT_LOCATION_STATUS);
      buildLocationsTree();
    }

    async function removeType(business, typeName) {
      if (!(await confirmMultipleTimes(`Удалить тип "${typeName}"?`))) {
        return;
      }
      const types = state.tree[business];
      if (!types) {
        return;
      }
      delete types[typeName];
      Object.keys(state.city_meta || {}).forEach((key) => {
        if (key.startsWith(`${business}::${typeName}::`)) delete state.city_meta[key];
      });
      Object.keys(state.location_meta || {}).forEach((key) => {
        if (key.startsWith(`${business}::${typeName}::`)) delete state.location_meta[key];
      });
      removeStatusEntries('type', { business }, typeName);
      buildLocationsTree();
    }

    function updateCity(business, typeName, oldName, newName, statusValue) {
      const tree = state.tree || {};
      const types = tree[business];
      if (!types) {
        return false;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return false;
      }
      const currentName = (oldName || '').trim();
      const trimmed = (newName || '').trim() || currentName;
      if (trimmed !== currentName && Object.prototype.hasOwnProperty.call(cities, trimmed)) {
        popup(`Город "${trimmed}" уже существует`);
        return false;
      }
      if (trimmed !== currentName) {
        cities[trimmed] = cities[currentName];
        delete cities[currentName];
        const oldCityKey = makeCityMetaKey(business, typeName, currentName);
        const newCityKey = makeCityMetaKey(business, typeName, trimmed);
        const oldCityMeta = state.city_meta && state.city_meta[oldCityKey];
        if (oldCityMeta) {
          state.city_meta[newCityKey] = oldCityMeta;
          delete state.city_meta[oldCityKey];
        }
        Object.entries(state.location_meta || {}).forEach(([key, value]) => {
          const prefix = `${business}::${typeName}::${currentName}::`;
          if (key.startsWith(prefix)) {
            const suffix = key.slice(prefix.length);
            delete state.location_meta[key];
            state.location_meta[`${business}::${typeName}::${trimmed}::${suffix}`] = value;
          }
        });
        renameStatusEntries('city', { business, type: typeName }, currentName, trimmed);
      }
      setStatus('city', [business, typeName, trimmed], statusValue || getStatus('city', business, typeName, trimmed));
      buildLocationsTree();
      return true;
    }

    async function addCityToType(business, typeName) {
      const types = state.tree[business];
      if (!types) {
        return;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return;
      }
      const name = (await promptDialog('Название города:'));
      const trimmed = (name || '').trim();
      if (!trimmed) {
        return;
      }
      if (Object.prototype.hasOwnProperty.call(cities, trimmed)) {
        popup(`Город "${trimmed}" уже существует`);
        return;
      }
      cities[trimmed] = [];
      setStatus('city', [business, typeName, trimmed], DEFAULT_LOCATION_STATUS);
      buildLocationsTree();
    }

    async function removeCity(business, typeName, cityName) {
      if (!(await confirmMultipleTimes(`Удалить город "${cityName}"?`))) {
        return;
      }
      const types = state.tree[business];
      if (!types) {
        return;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return;
      }
      delete cities[cityName];
      delete state.city_meta[makeCityMetaKey(business, typeName, cityName)];
      Object.keys(state.location_meta || {}).forEach((key) => {
        if (key.startsWith(`${business}::${typeName}::${cityName}::`)) {
          delete state.location_meta[key];
        }
      });
      removeStatusEntries('city', { business, type: typeName }, cityName);
      buildLocationsTree();
    }

    function updateLocation(business, typeName, cityName, oldName, newName, statusValue) {
      const types = state.tree[business];
      if (!types) {
        return false;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return false;
      }
      const locations = Array.isArray(cities[cityName]) ? cities[cityName] : [];
      const currentName = (oldName || '').trim();
      const trimmed = (newName || '').trim() || currentName;
      if (trimmed !== currentName && locations.includes(trimmed)) {
        popup(`Локация "${trimmed}" уже существует`);
        return false;
      }
      const index = locations.indexOf(currentName);
      if (index === -1) {
        return false;
      }
      locations[index] = trimmed;
      cities[cityName] = sortArrayAlphabetically(locations);
      if (trimmed !== currentName) {
        const oldKey = makeLocationMetaKey(business, typeName, cityName, currentName);
        const newKey = makeLocationMetaKey(business, typeName, cityName, trimmed);
        if (state.location_meta && state.location_meta[oldKey]) {
          state.location_meta[newKey] = state.location_meta[oldKey];
          delete state.location_meta[oldKey];
        }
        renameStatusEntries('location', { business, type: typeName, city: cityName }, currentName, trimmed);
      }
      setStatus(
        'location',
        [business, typeName, cityName, trimmed],
        statusValue || getStatus('location', business, typeName, cityName, trimmed),
      );
      if (trimmed !== currentName) {
        const metaKey = makeLocationMetaKey(business, typeName, cityName, trimmed);
        const existingMeta = readNodeMeta('location_meta', metaKey);
        writeNodeMeta('location_meta', metaKey, {
          ...existingMeta,
          iiko_sync_manual_override: true,
          iiko_sync_overwrite_once: false,
          iiko_sync_source_name: existingMeta.iiko_sync_source_name || currentName,
        });
      }
      buildLocationsTree();
      return true;
    }

    async function addLocation(business, typeName, cityName) {
      const types = state.tree[business];
      if (!types) {
        return;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return;
      }
      const list = Array.isArray(cities[cityName]) ? cities[cityName] : [];
      const name = (await promptDialog('Название локации:'));
      const trimmed = (name || '').trim();
      if (!trimmed) {
        return;
      }
      if (list.includes(trimmed)) {
        popup(`Локация "${trimmed}" уже существует`);
        return;
      }
      list.push(trimmed);
      cities[cityName] = sortArrayAlphabetically(list);
      setStatus('location', [business, typeName, cityName, trimmed], DEFAULT_LOCATION_STATUS);
      buildLocationsTree();
    }

    async function removeLocation(business, typeName, cityName, locationName) {
      if (!(await confirmMultipleTimes(`Удалить локацию "${locationName}"?`))) {
        return;
      }
      const types = state.tree[business];
      if (!types) {
        return;
      }
      const cities = types[typeName];
      if (!cities || typeof cities !== 'object') {
        return;
      }
      const list = Array.isArray(cities[cityName]) ? cities[cityName] : [];
      const index = list.indexOf(locationName);
      if (index === -1) {
        return;
      }
      list.splice(index, 1);
      cities[cityName] = list;
      delete state.location_meta[makeLocationMetaKey(business, typeName, cityName, locationName)];
      removeStatusEntries('location', { business, type: typeName, city: cityName }, locationName);
      buildLocationsTree();
    }

    async function saveLocationsChanges() {
      try {
        await ensureLocationsLoaded();
        const response = await fetch('/settings', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          locations: serializeLocationsState(state),
          locations_iiko_server_sources: typeof options.serializeLocationsIikoServerSources === 'function'
            ? options.serializeLocationsIikoServerSources()
            : [],
          locations_iiko_sync: typeof options.serializeLocationsIikoSyncSettings === 'function'
            ? options.serializeLocationsIikoSyncSettings()
            : {},
        }),
      });
      const data = await response.json();
      if (data.success) {
          if (typeof options.markLocationsIikoServerSourcesSaved === 'function') {
            options.markLocationsIikoServerSourcesSaved();
          }
          if (typeof options.loadParameters === 'function') {
            await options.loadParameters();
          }
          popup('✅ Структура локаций сохранена');
        } else {
          popup('❌ Ошибка: ' + (data.error || 'неизвестная ошибка'));
        }
      } catch (error) {
        popup('❌ Ошибка сети: ' + error.message);
      }
    }

    return {
      getState,
      isLoaded,
      prefetchLocations: () => ensureLocationsLoaded(false),
      buildLocationsTree,
      addBusiness,
      saveLocationsChanges,
      setStatus,
      writeNodeMeta,
      makeCityMetaKey,
      makeLocationMetaKey,
      sortArrayAlphabetically,
      getDefaultLocationStatus: () => DEFAULT_LOCATION_STATUS,
    };
  }

  const api = {
    mount(options = {}) {
      if (window.__settingsLocationsTreeRuntime) {
        return window.__settingsLocationsTreeRuntime;
      }
      const runtime = createRuntime(options);
      window.SettingsPageCallbackRegistry?.registerMany({
        buildLocationsTree: runtime.buildLocationsTree,
        addBusiness: runtime.addBusiness,
        saveLocationsChanges: runtime.saveLocationsChanges,
      });
      window.__settingsLocationsTreeRuntime = runtime;
      return runtime;
    },
    buildLocationsTree(...args) {
      return window.__settingsLocationsTreeRuntime?.buildLocationsTree?.(...args);
    },
  };

  window.SettingsLocationsTreeRuntime = Object.freeze(api);
}());
