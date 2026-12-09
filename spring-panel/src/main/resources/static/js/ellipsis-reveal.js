(function () {
  'use strict';

  if (typeof window === 'undefined' || typeof document === 'undefined') {
    return;
  }
  if (window.__uiEllipsisRevealInitialized) {
    return;
  }
  window.__uiEllipsisRevealInitialized = true;

  const SELECTOR = '[data-ui-ellipsis-reveal], [data-ui-tooltip]';
  const TOOLTIP_ID = 'uiEllipsisRevealTooltip';
  let activeTarget = null;
  let tooltip = null;
  let touchTarget = null;

  function resolveTarget(node) {
    return node instanceof Element ? node.closest(SELECTOR) : null;
  }

  function isTruncated(target) {
    if (!(target instanceof HTMLElement)) {
      return false;
    }
    return target.scrollWidth > target.clientWidth + 1
      || target.scrollHeight > target.clientHeight + 1;
  }

  function fullValue(target) {
    return String(target?.dataset?.uiTooltip || target?.dataset?.uiFullValue || target?.textContent || '')
      .replace(/\s+/g, ' ')
      .trim();
  }

  function ensureTooltip() {
    if (tooltip && document.body.contains(tooltip)) {
      return tooltip;
    }
    tooltip = document.createElement('div');
    tooltip.id = TOOLTIP_ID;
    tooltip.className = 'ui-ellipsis-tooltip';
    tooltip.setAttribute('role', 'tooltip');
    tooltip.hidden = true;
    document.body.appendChild(tooltip);
    return tooltip;
  }

  function positionTooltip() {
    if (!(activeTarget instanceof HTMLElement) || !tooltip || tooltip.hidden) {
      return;
    }
    const gap = 6;
    const viewportPad = 12;
    const rect = activeTarget.getBoundingClientRect();
    const tipRect = tooltip.getBoundingClientRect();
    let left = rect.left;
    let top = rect.bottom + gap;

    if (left + tipRect.width > window.innerWidth - viewportPad) {
      left = Math.max(viewportPad, window.innerWidth - viewportPad - tipRect.width);
    } else {
      left = Math.max(viewportPad, left);
    }

    if (top + tipRect.height > window.innerHeight - viewportPad) {
      top = Math.max(viewportPad, rect.top - gap - tipRect.height);
    }

    tooltip.style.left = left + 'px';
    tooltip.style.top = top + 'px';
  }

  function show(target) {
    if (!(target instanceof HTMLElement) || !target.isConnected
        || (!target.hasAttribute('data-ui-tooltip') && !isTruncated(target))) {
      hide();
      return;
    }
    const value = fullValue(target);
    if (!value || value === '—') {
      hide();
      return;
    }
    const node = ensureTooltip();
    if (activeTarget && activeTarget !== target) hide();
    activeTarget = target;
    node.textContent = value;
    node.hidden = false;
    const describedBy = new Set((target.getAttribute('aria-describedby') || '').split(/\s+/).filter(Boolean));
    describedBy.add(TOOLTIP_ID);
    target.setAttribute('aria-describedby', Array.from(describedBy).join(' '));
    positionTooltip();
  }

  function hide() {
    if (activeTarget) {
      const ids = (activeTarget.getAttribute('aria-describedby') || '').split(/\s+/).filter(id => id && id !== TOOLTIP_ID);
      if (ids.length) activeTarget.setAttribute('aria-describedby', ids.join(' '));
      else activeTarget.removeAttribute('aria-describedby');
    }
    activeTarget = null;
    touchTarget = null;
    if (tooltip) {
      tooltip.hidden = true;
      tooltip.textContent = '';
    }
  }

  document.addEventListener('pointerover', (event) => {
    const target = resolveTarget(event.target);
    if (!target) return;
    const related = event.relatedTarget;
    if (related instanceof Node && target.contains(related)) return;
    show(target);
  });

  document.addEventListener('pointerout', (event) => {
    if (!activeTarget) return;
    if (activeTarget === document.activeElement || activeTarget === touchTarget) return;
    const related = event.relatedTarget;
    if (related instanceof Node && activeTarget.contains(related)) return;
    hide();
  });

  document.addEventListener('focusin', (event) => {
    const target = resolveTarget(event.target);
    if (target) show(target);
  });

  document.addEventListener('focusout', (event) => {
    if (!activeTarget) return;
    const related = event.relatedTarget;
    if (related instanceof Node && activeTarget.contains(related)) return;
    hide();
  });

  function onViewportChange() {
    if (!activeTarget) return;
    if (!activeTarget.isConnected || (activeTarget !== document.activeElement && activeTarget !== touchTarget && !activeTarget.matches(':hover'))) {
      hide(); return;
    }
    const rect = activeTarget.getBoundingClientRect();
    if (rect.bottom < 0 || rect.top > window.innerHeight || rect.right < 0 || rect.left > window.innerWidth) hide();
    else positionTooltip();
  }
  window.addEventListener('resize', onViewportChange);
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && tooltip && !tooltip.hidden) {
      hide(); event.preventDefault(); event.stopPropagation();
    }
  }, true);
  document.addEventListener('click', event => {
    const target = resolveTarget(event.target);
    if (target?.closest('[data-ui-tooltip-dismiss-on-click]')) hide();
  }, true);
  document.addEventListener('pointerdown', event => {
    const target = resolveTarget(event.target);
    if (!target) hide();
    else if (event.pointerType === 'touch' || event.pointerType === 'pen') { show(target); touchTarget = target; }
  });
  document.addEventListener('ui:tooltipchange', event => {
    if (event.target === activeTarget) show(activeTarget);
  });
  window.addEventListener('scroll', onViewportChange, true);
})();
