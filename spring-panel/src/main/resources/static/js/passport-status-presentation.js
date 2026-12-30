/* Shared passport status semantics for the catalogue and workspace. */
(function () {
  if (window.PassportStatusPresentation) return;

  function statusTone(value) {
    const normalized = String(value == null ? '' : value).trim().toLocaleLowerCase('ru-RU').replace(/\s+/g, ' ');
    if (!normalized) return 'neutral';
    if (normalized.includes('актив') || normalized === 'active' || normalized.includes('online') || normalized.includes('работ')) return 'ok';
    if (normalized.includes('удал') || normalized.includes('закры') || normalized.includes('retired')) return 'danger';
    if (normalized.includes('заморож') || normalized.includes('приост') || normalized.includes('стро') || normalized.includes('repair') || normalized.includes('attention')) return 'warn';
    return 'neutral';
  }

  function setStatus(element, value) {
    if (!element) return;
    element.textContent = String(value == null ? '' : value).trim() || '—';
    element.dataset.tone = statusTone(value);
  }

  function refresh(root = document) {
    root.querySelectorAll('[data-passport-status]').forEach(element => setStatus(element, element.textContent));
  }

  window.PassportStatusPresentation = Object.freeze({ statusTone, setStatus, refresh });
}());
