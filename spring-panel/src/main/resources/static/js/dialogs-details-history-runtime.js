(function () {
  if (window.DialogsDetailsHistoryRuntime) {
    return;
  }

  function buildDialogHistoryApiUrl(ticketId, channelId, withChannelParam) {
    const url = `/api/dialog-ticket/history?ticketId=${encodeURIComponent(ticketId)}`;
    return typeof withChannelParam === 'function' ? withChannelParam(url, channelId) : url;
  }

  function buildPreviousDialogHistoryApiUrl(ticketId, offset) {
    return `/api/dialog-ticket/history/previous?ticketId=${encodeURIComponent(ticketId)}&offset=${encodeURIComponent(offset)}`;
  }

  function createRuntime(options = {}) {
    const elements = options.elements || {};
    const state = {
      lastHistoryMarker: null,
      historyLoading: false,
      currentMessages: [],
      previousBatches: [],
      previousNextOffset: 0,
      previousHasMore: true,
      previousLoading: false,
      activeAudioPlayer: null,
      activeAudioSource: null,
      mediaImageScale: 1,
      historyPollTimer: null,
      activeReplyToTelegramId: null,
      stickerPreviewCache: new Map(),
      historyPinnedIntent: false,
      historyScrollTimeouts: [],
      historyInteractionsBound: false,
      historyActionMenuRepositionFrame: null,
      replyTargetHighlightRequestId: 0,
      replyTargetHighlightTimeout: null,
    };
    const PENDING_MEDIA_CHANGED_EVENT = 'dialogs:pending-media-files-changed';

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
        : { ticketId: '', channelId: null, row: null, context: {} };
    }

    function getActiveWorkspaceState() {
      const workspaceState = typeof options.getActiveWorkspaceState === 'function'
        ? options.getActiveWorkspaceState()
        : null;
      return workspaceState && typeof workspaceState === 'object'
        ? workspaceState
        : {
          ticketId: '',
          payload: null,
          composerText: null,
          composerSend: null,
          composerMedia: null,
          composerTicketId: '',
          messagesState: null,
          messagesError: null,
        };
    }

    function escapeHtml(value) {
      return typeof options.escapeHtml === 'function'
        ? options.escapeHtml(value)
        : String(value ?? '');
    }

    function formatTimestamp(value, formatOptions = {}) {
      return typeof options.formatTimestamp === 'function'
        ? options.formatTimestamp(value, formatOptions)
        : String(value || '').trim();
    }

    function withChannelParam(path, channelId) {
      return typeof options.withChannelParam === 'function'
        ? options.withChannelParam(path, channelId)
        : path;
    }

    function notify(message, type = 'info') {
      if (typeof options.showNotification === 'function') {
        options.showNotification(message, type);
      }
    }

    function clearScheduledHistoryScrolls() {
      if (!state.historyScrollTimeouts.length) {
        return;
      }
      state.historyScrollTimeouts.forEach((timeoutId) => window.clearTimeout(timeoutId));
      state.historyScrollTimeouts = [];
    }

    function getHistoryActionMenuPortal() {
      return elements.detailsHistoryActionMenuPortal instanceof HTMLElement
        ? elements.detailsHistoryActionMenuPortal
        : null;
    }

    function clearReplyTargetHighlight() {
      elements.detailsHistory
        ?.querySelectorAll('.chat-message-row.is-reply-target-highlight')
        .forEach((node) => node.classList.remove('is-reply-target-highlight'));
    }

    function clearReplyTargetHighlightTimers() {
      state.replyTargetHighlightRequestId += 1;
      if (state.replyTargetHighlightTimeout) {
        window.clearTimeout(state.replyTargetHighlightTimeout);
        state.replyTargetHighlightTimeout = null;
      }
    }

    function waitForHistoryScrollSettled(onSettled, waitOptions = {}) {
      const container = elements.detailsHistory;
      if (!container || typeof onSettled !== 'function') {
        onSettled?.();
        return;
      }
      const settleDelay = Number(waitOptions.settleDelay) > 0
        ? Number(waitOptions.settleDelay)
        : 160;
      const maxDelay = Number(waitOptions.maxDelay) > 0
        ? Number(waitOptions.maxDelay)
        : 1400;
      let finished = false;
      let settleTimeoutId = null;
      let maxTimeoutId = null;
      const cleanup = () => {
        container.removeEventListener('scroll', handleScroll);
        if (settleTimeoutId) {
          window.clearTimeout(settleTimeoutId);
          settleTimeoutId = null;
        }
        if (maxTimeoutId) {
          window.clearTimeout(maxTimeoutId);
          maxTimeoutId = null;
        }
      };
      const finish = () => {
        if (finished) {
          return;
        }
        finished = true;
        cleanup();
        onSettled();
      };
      const scheduleSettle = () => {
        if (settleTimeoutId) {
          window.clearTimeout(settleTimeoutId);
        }
        settleTimeoutId = window.setTimeout(finish, settleDelay);
      };
      const handleScroll = () => {
        scheduleSettle();
      };
      container.addEventListener('scroll', handleScroll, { passive: true });
      scheduleSettle();
      maxTimeoutId = window.setTimeout(finish, maxDelay);
    }

    function isHistoryPinnedToBottom(threshold = 48) {
      const container = elements.detailsHistory;
      if (!container) return false;
      return Math.abs((container.scrollHeight - container.clientHeight) - container.scrollTop) <= threshold;
    }

    function syncHistoryPinnedIntent(threshold = 48) {
      state.historyPinnedIntent = isHistoryPinnedToBottom(threshold);
      return state.historyPinnedIntent;
    }

    function scrollHistoryToBottom(scrollOptions = {}) {
      const container = elements.detailsHistory;
      if (!container) return;
      const apply = () => {
        const activeContainer = elements.detailsHistory;
        if (!activeContainer) return;
        activeContainer.scrollTop = activeContainer.scrollHeight;
      };
      state.historyPinnedIntent = scrollOptions.pinnedIntent !== false;
      clearScheduledHistoryScrolls();
      apply();
      if (typeof window.requestAnimationFrame === 'function') {
        window.requestAnimationFrame(() => {
          apply();
          window.requestAnimationFrame(apply);
        });
      } else {
        apply();
      }
      if (scrollOptions.afterDelay !== false) {
        [50, 150, 300].forEach((delay) => {
          const timeoutId = window.setTimeout(apply, delay);
          state.historyScrollTimeouts.push(timeoutId);
        });
      }
    }

    function resolveMediaTriggerBaseLabel(button, fallback) {
      if (!(button instanceof HTMLElement)) {
        return fallback;
      }
      const current = String(button.dataset.baseLabel || button.textContent || fallback).trim() || fallback;
      if (!button.dataset.baseLabel) {
        button.dataset.baseLabel = current;
      }
      return button.dataset.baseLabel;
    }

    function formatPendingMediaTriggerLabel(button, count, fallback) {
      const baseLabel = resolveMediaTriggerBaseLabel(button, fallback);
      return count > 0 ? `${baseLabel} (${count})` : baseLabel;
    }

    function updateDetailsPendingMediaTrigger(count = getPendingMediaFiles(elements.detailsReplyMedia).length) {
      if (!elements.detailsReplyMediaTrigger) {
        return;
      }
      elements.detailsReplyMediaTrigger.textContent = formatPendingMediaTriggerLabel(
        elements.detailsReplyMediaTrigger,
        Number.isFinite(Number(count)) ? Number(count) : 0,
        'Прикрепить медиа'
      );
    }

    function updateDetailsPendingMediaPreview() {
      renderPendingMediaPreview(elements.detailsReplyMedia, elements.detailsReplyMediaPreview, {
        title: 'Вложения к сообщению',
        hint: 'Нажмите «Отправить», чтобы отправить вложения клиенту.',
      });
    }

    function resetReplyTarget() {
      state.activeReplyToTelegramId = null;
      if (elements.replyTarget) {
        elements.replyTarget.classList.add('d-none');
      }
      if (elements.replyTargetText) {
        elements.replyTargetText.textContent = '';
      }
      if (elements.detailsReplyText) {
        elements.detailsReplyText.placeholder = 'Введите ответ...';
      }
    }

    function setReplyTarget(messageId, preview) {
      const normalizedMessageId = Number.parseInt(messageId, 10);
      if (!Number.isFinite(normalizedMessageId)) {
        resetReplyTarget();
        return;
      }
      state.activeReplyToTelegramId = normalizedMessageId;
      if (elements.detailsReplyText) {
        elements.detailsReplyText.placeholder = `Ответ на сообщение #${normalizedMessageId}`;
      }
      if (elements.replyTarget) {
        elements.replyTarget.classList.remove('d-none');
      }
      if (elements.replyTargetText) {
        const safePreview = String(preview || '').trim();
        elements.replyTargetText.textContent = safePreview || `Сообщение #${normalizedMessageId}`;
      }
    }

    function getActiveReplyToTelegramId() {
      return Number.isFinite(Number(state.activeReplyToTelegramId))
        ? Number(state.activeReplyToTelegramId)
        : null;
    }

    function resetMediaPreview() {
      state.mediaImageScale = 1;
      if (elements.mediaPreviewImage) {
        elements.mediaPreviewImage.style.transform = 'scale(1)';
        elements.mediaPreviewImage.removeAttribute('src');
        elements.mediaPreviewImage.classList.add('d-none');
      }
      if (elements.mediaPreviewVideo) {
        elements.mediaPreviewVideo.pause();
        elements.mediaPreviewVideo.removeAttribute('src');
        elements.mediaPreviewVideo.load();
        elements.mediaPreviewVideo.classList.add('d-none');
      }
      if (elements.mediaPreviewImageControls) {
        elements.mediaPreviewImageControls.classList.add('d-none');
      }
      if (elements.mediaPreviewDownloadLink) {
        elements.mediaPreviewDownloadLink.classList.add('d-none');
        elements.mediaPreviewDownloadLink.setAttribute('href', '#');
      }
    }

    function showImagePreview(src, name) {
      if (!src || !elements.mediaPreviewModalEl || !elements.mediaPreviewImage) {
        return;
      }
      resetMediaPreview();
      elements.mediaPreviewImage.src = src;
      elements.mediaPreviewImage.alt = name || 'Изображение';
      elements.mediaPreviewImage.classList.remove('d-none');
      if (elements.mediaPreviewImageControls) {
        elements.mediaPreviewImageControls.classList.remove('d-none');
      }
      if (elements.mediaPreviewDownloadLink) {
        elements.mediaPreviewDownloadLink.classList.remove('d-none');
        elements.mediaPreviewDownloadLink.setAttribute('href', src);
        elements.mediaPreviewDownloadLink.setAttribute('download', name || 'image');
      }
      options.showModalSafe?.(elements.mediaPreviewModalEl, elements.mediaPreviewModal);
    }

    function showVideoPreview(src) {
      if (!src || !elements.mediaPreviewModalEl || !elements.mediaPreviewVideo) {
        return;
      }
      resetMediaPreview();
      elements.mediaPreviewVideo.src = src;
      elements.mediaPreviewVideo.classList.remove('d-none');
      elements.mediaPreviewVideo.play().catch(() => {});
      if (elements.mediaPreviewDownloadLink) {
        elements.mediaPreviewDownloadLink.classList.remove('d-none');
        elements.mediaPreviewDownloadLink.setAttribute('href', src);
        elements.mediaPreviewDownloadLink.setAttribute('download', 'video');
      }
      options.showModalSafe?.(elements.mediaPreviewModalEl, elements.mediaPreviewModal);
    }

    function adjustMediaPreviewZoom(direction) {
      if (!elements.mediaPreviewImage) {
        return;
      }
      if (direction === 'in') {
        state.mediaImageScale = Math.min(3, state.mediaImageScale + 0.2);
      } else {
        state.mediaImageScale = Math.max(0.4, state.mediaImageScale - 0.2);
      }
      elements.mediaPreviewImage.style.transform = `scale(${state.mediaImageScale})`;
    }

    function handleMediaPreviewEscape(event) {
      if (event.key !== 'Escape') return;
      if (!elements.mediaPreviewModalEl?.classList.contains('show')) return;
      event.preventDefault();
      event.stopPropagation();
      if (typeof event.stopImmediatePropagation === 'function') {
        event.stopImmediatePropagation();
      }
      options.hideModalSafe?.(elements.mediaPreviewModalEl, elements.mediaPreviewModal);
    }

    function resolveAttachmentKind(messageType, attachment) {
      const type = String(messageType || '').toLowerCase();
      if (type.includes('sticker')) return 'sticker';
      if (type.includes('animation')) return 'animation';
      if (type.includes('video') || type.includes('videonote') || type.includes('video_note')) return 'video';
      if (type.includes('audio') || type.includes('voice')) return 'audio';
      if (type.includes('photo') || type.includes('image')) return 'image';
      if (attachment) {
        const lower = attachment.toLowerCase();
        if (lower.endsWith('.tgs')) return 'sticker';
        if (lower.endsWith('.gif')) return 'animation';
        if (/\.(mp4|webm|mov|m4v)$/i.test(lower)) return 'video';
        if (/\.(mp3|wav|ogg|m4a)$/i.test(lower)) return 'audio';
        if (/\.(png|jpe?g|webp|bmp)$/i.test(lower)) return 'image';
      }
      return 'file';
    }

    function isTgsStickerAttachment(attachment) {
      return /\.tgs($|\?)/i.test(String(attachment || ''));
    }

    function isVideoStickerAttachment(attachment) {
      return /\.webm($|\?)/i.test(String(attachment || ''));
    }

    function isImageStickerAttachment(attachment) {
      return /\.(webp|png|jpe?g|bmp)($|\?)/i.test(String(attachment || ''));
    }

    function escapeAttribute(value) {
      return escapeHtml(value).replace(/"/g, '&quot;');
    }

    function normalizeRenderableAttachmentUrl(value) {
      const raw = String(value || '').trim();
      if (!raw) return '';
      if (/^(https?:|blob:|data:)/i.test(raw) || raw.startsWith('//') || raw.startsWith('/')) {
        return raw;
      }
      if (raw.startsWith('api/')) {
        return `/${raw}`;
      }
      const normalized = raw.replace(/\\/g, '/');
      if (normalized.startsWith('attachments/') || normalized.includes('/attachments/')) {
        return `/api/attachments/tickets/by-path?path=${encodeURIComponent(raw)}`;
      }
      if (normalized.includes('/')) {
        return `/api/attachments/tickets/by-storage-key?key=${encodeURIComponent(normalized)}`;
      }
      return raw;
    }

    function extractAttachmentFilename(value) {
      if (!value) return '';
      let clean = String(value).trim().split('?')[0].split('#')[0];
      const lastSegmentIndex = Math.max(clean.lastIndexOf('/'), clean.lastIndexOf('\\'));
      if (lastSegmentIndex >= 0) {
        clean = clean.slice(lastSegmentIndex + 1);
      }
      if (!clean) return '';
      try {
        return decodeURIComponent(clean);
      } catch (_error) {
        return clean;
      }
    }

    function stripStoredAttachmentPrefix(filename) {
      const normalized = String(filename || '').trim();
      if (!normalized) {
        return '';
      }
      const separatorIndex = normalized.indexOf('_');
      if (separatorIndex > 0) {
        const prefix = normalized.slice(0, separatorIndex);
        if (/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(prefix)) {
          return normalized.slice(separatorIndex + 1).trim();
        }
      }
      return normalized;
    }

    function extractAttachmentExtension(value) {
      const filename = stripStoredAttachmentPrefix(extractAttachmentFilename(value) || value);
      const dotIndex = filename.lastIndexOf('.');
      if (dotIndex <= 0 || dotIndex === filename.length - 1) {
        return '';
      }
      return filename.slice(dotIndex + 1).trim();
    }

    function isOpaqueAttachmentFilename(filename) {
      const normalized = stripStoredAttachmentPrefix(filename);
      if (!normalized) {
        return true;
      }
      const dotIndex = normalized.lastIndexOf('.');
      const stem = dotIndex > 0 ? normalized.slice(0, dotIndex) : normalized;
      return /^[0-9a-f]{16,}$/i.test(stem);
    }

    function formatAttachmentFallbackName(value) {
      const extension = extractAttachmentExtension(value);
      return extension ? `Файл ${extension.toUpperCase()}` : 'Файл';
    }

    function resolveAttachmentName(message) {
      const explicitName = stripStoredAttachmentPrefix(message?.attachmentName || message?.fileName || '');
      if (explicitName) {
        return explicitName;
      }
      const extractedName = stripStoredAttachmentPrefix(extractAttachmentFilename(message?.attachment));
      if (extractedName && !isOpaqueAttachmentFilename(extractedName)) {
        return extractedName;
      }
      return formatAttachmentFallbackName(message?.attachment);
    }

    function resolveAttachmentTypeLabel(message, kind = '') {
      const normalizedKind = String(kind || '').trim()
        || resolveAttachmentKind(message?.messageType, message?.attachment);
      const normalizedType = String(message?.messageType || '').toLowerCase();
      if (normalizedType.includes('video_note') || normalizedType.includes('videonote')) return 'Видеосообщение';
      if (normalizedType.includes('voice')) return 'Голосовое сообщение';
      if (normalizedType.includes('audio')) return 'Аудио';
      if (normalizedType.includes('video')) return 'Видео';
      if (normalizedType.includes('animation')) return 'Анимация';
      if (normalizedType.includes('sticker')) return 'Стикер';
      if (normalizedType.includes('photo') || normalizedType.includes('image')) return 'Изображение';
      if (normalizedKind === 'audio') return 'Аудио';
      if (normalizedKind === 'video') return 'Видео';
      if (normalizedKind === 'animation') return 'Анимация';
      if (normalizedKind === 'sticker') return 'Стикер';
      if (normalizedKind === 'image') return 'Изображение';
      return 'Файл';
    }

    function resolveAttachmentDisplayName(message, fallbackKind = '') {
      const resolvedName = resolveAttachmentName(message);
      return String(resolvedName || '').trim() || resolveAttachmentTypeLabel(message, fallbackKind);
    }

    function formatAttachmentSize(bytes) {
      const size = Number(bytes);
      if (!Number.isFinite(size) || size <= 0) {
        return '';
      }
      const units = ['Б', 'КБ', 'МБ', 'ГБ'];
      let value = size;
      let unitIndex = 0;
      while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex += 1;
      }
      const fractionDigits = value >= 10 || unitIndex === 0 ? 0 : 1;
      return `${value.toFixed(fractionDigits)} ${units[unitIndex]}`;
    }

    function buildMediaInlineMetaMarkup(message, name, kind) {
      if (!message?.attachment && !message?.attachmentStatus) return '';
      const normalizedAttachment = normalizeRenderableAttachmentUrl(message?.attachment);
      const attachmentUrl = normalizedAttachment ? escapeAttribute(normalizedAttachment) : '';
      const typeLabel = resolveAttachmentTypeLabel(message, kind);
      const normalizedName = String(name || '').trim() || typeLabel;
      const sizeLabel = formatAttachmentSize(message?.attachmentSize);
      const noteLabel = String(message?.attachmentNote || '').trim();
      const typeDetails = [typeLabel, sizeLabel].filter(Boolean).join(' / ');
      const isExternal = message?.attachmentProvider === 'external_url';
      const actionMarkup = message?.attachment
        ? `<a class="btn btn-sm btn-outline-secondary" href="${attachmentUrl}" ${isExternal ? '' : 'download'} target="_blank" rel="noopener">${isExternal ? '&#1054;&#1090;&#1082;&#1088;&#1099;&#1090;&#1100;' : '&#1057;&#1082;&#1072;&#1095;&#1072;&#1090;&#1100;'}</a>`
        : '<span class="btn btn-sm btn-outline-secondary disabled" aria-disabled="true">&#1053;&#1077;&#1076;&#1086;&#1089;&#1090;&#1091;&#1087;&#1085;&#1086;</span>';
      return `
        <details class="chat-media-info" data-media-info-menu>
          <summary class="chat-media-info-toggle" aria-label="&#1048;&#1085;&#1092;&#1086;&#1088;&#1084;&#1072;&#1094;&#1080;&#1103; &#1086; &#1074;&#1083;&#1086;&#1078;&#1077;&#1085;&#1080;&#1080;" title="&#1048;&#1085;&#1092;&#1086;&#1088;&#1084;&#1072;&#1094;&#1080;&#1103; &#1086; &#1074;&#1083;&#1086;&#1078;&#1077;&#1085;&#1080;&#1080;">&#8230;</summary>
          <div class="chat-media-info-panel" role="menu">
            <div class="chat-media-info-label">&#1060;&#1072;&#1081;&#1083;</div>
            <div class="chat-media-info-value">${escapeHtml(normalizedName)}</div>
            <div class="chat-media-info-label">&#1058;&#1080;&#1087;</div>
            <div class="chat-media-info-value">${escapeHtml(typeDetails || typeLabel)}</div>
            ${noteLabel ? `<div class="chat-media-info-label">&#1057;&#1090;&#1072;&#1090;&#1091;&#1089;</div><div class="chat-media-info-value">${escapeHtml(noteLabel)}</div>` : ''}
            ${actionMarkup}
          </div>
        </details>
      `;
    }

    function buildMediaMarkup(message) {
      if (!message?.attachment && !message?.attachmentStatus) return '';
      if (!message?.attachment && message?.attachmentStatus) {
        const kind = resolveAttachmentKind(message.messageType, message.attachmentName || message.attachmentStatus);
        const name = resolveAttachmentDisplayName(message, kind);
        const mediaInfo = buildMediaInlineMetaMarkup(message, name, kind);
        return `
          <div class="chat-media chat-media--file chat-media--missing">
            <div class="chat-media-file-tile">Вложение недоступно</div>
            ${mediaInfo}
          </div>
        `;
      }
      const kind = resolveAttachmentKind(message.messageType, message.attachment);
      const name = resolveAttachmentDisplayName(message, kind);
      const attachmentUrl = escapeAttribute(normalizeRenderableAttachmentUrl(message.attachment));
      const mediaInfo = buildMediaInlineMetaMarkup(message, name, kind);
      if (kind === 'audio') {
        return `
          <div class="chat-media chat-media--audio">
            <audio class="chat-media-audio" src="${attachmentUrl}" controls preload="metadata"></audio>
            ${mediaInfo}
          </div>
        `;
      }
      if (kind === 'video') {
        return `
          <div class="chat-media">
            <video class="chat-media-preview video" src="${attachmentUrl}" data-video-src="${attachmentUrl}" data-media-name="${escapeAttribute(name)}" muted playsinline preload="metadata"></video>
            ${mediaInfo}
          </div>
        `;
      }
      if (kind === 'animation') {
        const isGif = /\.gif($|\?)/i.test(message.attachment);
        const preview = isGif
          ? `<img class=\"chat-media-preview\" src=\"${attachmentUrl}\" alt=\"${escapeAttribute(name)}\" data-image-src=\"${attachmentUrl}\" data-media-name=\"${escapeAttribute(name)}\">`
          : `<video class=\"chat-media-preview video\" src=\"${attachmentUrl}\" data-video-src=\"${attachmentUrl}\" data-media-name=\"${escapeAttribute(name)}\" controls loop muted playsinline preload=\"metadata\"></video>`;
        return `
          <div class="chat-media">
            ${preview}
            ${mediaInfo}
          </div>
        `;
      }
      if (kind === 'sticker') {
        let preview = `
          <div class="chat-media-preview chat-media-sticker">
            <div class="chat-media-sticker-status text-muted">Предпросмотр стикера недоступен.</div>
          </div>
        `;
        if (isTgsStickerAttachment(message.attachment)) {
          preview = `
            <div class="chat-media-preview chat-media-sticker" data-sticker-src="${attachmentUrl}" data-media-name="${escapeAttribute(name)}">
              <div class="chat-media-sticker-status text-muted">Загрузка стикера…</div>
            </div>
          `;
        } else if (isVideoStickerAttachment(message.attachment)) {
          preview = `<video class="chat-media-preview chat-media-sticker-video" src="${attachmentUrl}" autoplay loop muted playsinline preload="metadata"></video>`;
        } else if (isImageStickerAttachment(message.attachment)) {
          preview = `<img class="chat-media-preview" src="${attachmentUrl}" alt="${escapeAttribute(name)}" data-image-src="${attachmentUrl}" data-media-name="${escapeAttribute(name)}">`;
        }
        return `
          <div class="chat-media chat-media--sticker">
            ${preview}
            ${mediaInfo}
          </div>
        `;
      }
      if (kind === 'image') {
        return `
          <div class="chat-media">
            <img class="chat-media-preview" src="${attachmentUrl}" alt="${escapeAttribute(name)}" data-image-src="${attachmentUrl}" data-media-name="${escapeAttribute(name)}">
            ${mediaInfo}
          </div>
        `;
      }
      return `
        <div class="chat-media chat-media--file">
          <div class="chat-media-file-tile">Вложение</div>
          ${mediaInfo}
        </div>
      `;
    }

    async function loadTgsAnimationData(src) {
      const cacheKey = String(src || '').trim();
      if (!cacheKey) {
        throw new Error('Sticker source is empty');
      }
      if (state.stickerPreviewCache.has(cacheKey)) {
        return state.stickerPreviewCache.get(cacheKey);
      }
      const loader = (async () => {
        const response = await fetch(cacheKey, {
          credentials: 'same-origin',
          cache: 'force-cache',
        });
        if (!response.ok) {
          throw new Error(`Sticker request failed with status ${response.status}`);
        }
        if (typeof DecompressionStream !== 'function') {
          throw new Error('Browser does not support gzip decompression for TGS');
        }
        const decompressed = response.body.pipeThrough(new DecompressionStream('gzip'));
        const payload = await new Response(decompressed).text();
        return JSON.parse(payload);
      })();
      state.stickerPreviewCache.set(cacheKey, loader);
      try {
        return await loader;
      } catch (error) {
        state.stickerPreviewCache.delete(cacheKey);
        throw error;
      }
    }

    async function hydrateStickerPreview(container, runtimeOptions = {}) {
      if (!(container instanceof HTMLElement)) return;
      const src = String(container.dataset.stickerSrc || '').trim();
      if (!src) return;
      if (container.dataset.stickerState === 'loading' || container.dataset.stickerState === 'ready') return;
      const notifyLayoutChange = () => {
        if (typeof runtimeOptions.onLayoutChange === 'function') {
          runtimeOptions.onLayoutChange();
        }
      };
      const statusNode = container.querySelector('.chat-media-sticker-status');
      const showFallback = (message) => {
        container.innerHTML = `
          <div class="chat-media-sticker-status text-muted">${escapeHtml(message)}</div>
          <a class="btn btn-sm btn-outline-secondary mt-2" href="${escapeAttribute(src)}" target="_blank" rel="noopener" download>
            Открыть / скачать стикер
          </a>
        `;
      };
      container.dataset.stickerState = 'loading';
      if (statusNode) {
        statusNode.textContent = 'Загрузка стикера…';
      }
      if (!window.lottie || typeof window.lottie.loadAnimation !== 'function') {
        container.dataset.stickerState = 'error';
        showFallback('Проигрыватель стикеров недоступен.');
        return;
      }
      try {
        const animationData = await loadTgsAnimationData(src);
        container.innerHTML = '';
        const stickerAnimation = window.lottie.loadAnimation({
          container,
          renderer: 'svg',
          loop: true,
          autoplay: true,
          animationData,
          rendererSettings: {
            preserveAspectRatio: 'xMidYMid meet',
          },
        });
        if (stickerAnimation && typeof stickerAnimation.play === 'function') {
          stickerAnimation.play();
          if (typeof stickerAnimation.addEventListener === 'function') {
            stickerAnimation.addEventListener('DOMLoaded', () => stickerAnimation.play());
          }
        }
        container.dataset.stickerState = 'ready';
        notifyLayoutChange();
      } catch (_error) {
        container.dataset.stickerState = 'error';
        showFallback('Анимацию стикера показать не удалось.');
        notifyLayoutChange();
      }
    }

    function hydrateMediaRoot(root, runtimeOptions = {}) {
      if (!(root instanceof Element || root instanceof Document)) return;
      const stickerContainers = root.querySelectorAll('[data-sticker-src]');
      stickerContainers.forEach((container) => {
        hydrateStickerPreview(container, runtimeOptions);
      });
    }

    function bindHistoryMediaAutoScroll(root, bindOptions = {}) {
      if (!(root instanceof HTMLElement)) {
        return;
      }
      const shouldStickToBottom = bindOptions.stickToBottom === true;
      const requestBottomSync = () => {
        if (!shouldStickToBottom || state.historyPinnedIntent !== true) {
          return;
        }
        scrollHistoryToBottom({ afterDelay: true });
      };
      root.querySelectorAll('img').forEach((image) => {
        if (image.complete) {
          requestBottomSync();
          return;
        }
        image.addEventListener('load', requestBottomSync, { once: true });
        image.addEventListener('error', requestBottomSync, { once: true });
      });
      root.querySelectorAll('video, audio').forEach((media) => {
        const isReady = typeof media.readyState === 'number' && media.readyState >= 1;
        if (isReady) {
          requestBottomSync();
          return;
        }
        media.addEventListener('loadedmetadata', requestBottomSync, { once: true });
        media.addEventListener('error', requestBottomSync, { once: true });
      });
    }

    function messageToHtml(message, renderOptions = {}) {
      const activeDialogState = getActiveDialogState();
      const senderType = options.normalizeMessageSenderByType?.(message?.messageType, message?.sender) || '';
      const senderLabel = options.resolveSenderLabel?.(message, activeDialogState.context || {}) || '';
      const timestamp = formatTimestamp(message?.timestamp, { includeTime: true });
      const isDeleted = Boolean(message?.deletedAt);
      const isEdited = Boolean(message?.editedAt);
      const isSupport = senderType === 'support';
      const senderMarkup = isSupport && (message?.senderUserId || message?.senderUsername) && window.EmployeeProfiles
        ? window.EmployeeProfiles.actor({ userId: message.senderUserId, username: message.senderUsername, fullName: senderLabel })
        : escapeHtml(senderLabel);
      const archivedHistory = renderOptions.archivedHistory === true;
      const mediaKind = message?.attachment
        ? resolveAttachmentKind(message.messageType, message.attachment)
        : (message?.attachmentStatus ? resolveAttachmentKind(message.messageType, message.attachmentName || message.attachmentStatus) : '');
      const replyTargetId = Number(message?.replyToTelegramMessageId);
      const replyPreview = message?.replyPreview
        ? Number.isSafeInteger(replyTargetId)
          ? `<button type="button" class="small text-muted border-start ps-2 mb-1 chat-message-reply-source" data-history-reply-source data-reply-to-message-id="${replyTargetId}" aria-label="Перейти к исходному сообщению">↪ ${escapeHtml(message.replyPreview)}</button>`
          : `<div class="small text-muted border-start ps-2 mb-1 chat-message-reply-source">↪ ${escapeHtml(message.replyPreview)}</div>`
        : '';
      const sourceLink = isDeleted ? null : message?.sourceLink;
      const sourceAuthor = sourceLink?.authorName || sourceLink?.authorUserId || 'скрытого автора';
      const sourceLabel = sourceLink?.providerMessageId && ['forward', 'reply'].includes(sourceLink.type)
        ? sourceLink.type === 'forward'
          ? `Переслано от ${sourceAuthor} · ${sourceLink.providerMessageId}`
          : `Ответ на сообщение ${sourceLink.providerMessageId} · ${sourceAuthor}`
        : message?.forwardedFrom ? `Переслано от ${message.forwardedFrom}` : '';
      const forwardedBadge = sourceLabel
        ? `<div class="small text-muted mb-1">${escapeHtml(sourceLabel)}</div>`
        : '';
      const bodyText = message?.message ? escapeHtml(message.message).replace(/\n/g, '<br>') : '';
      const fallbackType = !message?.attachment && !message?.attachmentStatus && message?.messageType && !bodyText
        ? `[${escapeHtml(message.messageType)}]`
        : '';
      let body = '';
      if (isDeleted) {
        body = '<span class="text-muted">Сообщение удалено</span>';
      } else if (bodyText) {
        body = bodyText;
      } else if (fallbackType) {
        body = fallbackType;
      } else if (!message?.attachment && !message?.attachmentStatus) {
        body = '—';
      }
      const originalBlock = isEdited && message?.originalMessage && message.originalMessage !== message.message
        ? `<div class="small text-muted mt-1"><div>Было: ${escapeHtml(message.originalMessage)}</div><div>Стало: ${escapeHtml(message.message || '')}</div></div>`
        : '';
      const statusBadges = [
        isSupport && !isDeleted && Number.isFinite(Number(message?.telegramMessageId))
          ? '<span class="chat-message-meta-badge">Отправлено</span>'
          : '',
        isEdited ? '<span class="chat-message-meta-badge">✏️ Изменено</span>' : '',
        isDeleted ? '<span class="chat-message-meta-badge">🗑 Удалено</span>' : '',
        archivedHistory ? '<span class="chat-message-meta-badge">Архив</span>' : '',
      ].join(' ');
      const media = isDeleted ? '' : buildMediaMarkup(message);
      const messagePreviewText = String(message?.replyPreview || message?.message || '').trim()
        || ((message?.attachment || message?.attachmentStatus) ? resolveAttachmentTypeLabel(message, mediaKind) : 'Сообщение');
      const canReply = !archivedHistory && senderType !== 'system' && message?.telegramMessageId;
	  const actionMenuId = canReply
		? `chat-message-actions-${message.telegramMessageId}`
		: '';
      const actionButtons = canReply
			? `<div class="chat-message-menu">
				<button
					class="chat-message-menu-toggle"
					type="button"
					data-action-menu
					aria-label="Действия с сообщением"
					aria-controls="${actionMenuId}"
					aria-expanded="false"
				>⋯</button>

				<div
					class="chat-message-menu-list"
					id="${actionMenuId}"
				>
              <button class="btn btn-sm btn-outline-secondary" type="button" data-action="reply" data-message-id="${message.telegramMessageId}" data-message-preview="${escapeAttribute(messagePreviewText)}">Ответить</button>
              ${isSupport ? `<button class="btn btn-sm btn-outline-secondary ui-icon-button" type="button" data-action="edit" data-message-id="${message.telegramMessageId}" ${isDeleted ? 'disabled' : ''} aria-label="Изменить" data-ui-tooltip="Изменить"><i class="bi bi-pencil" aria-hidden="true"></i><span class="visually-hidden">Изменить</span></button>` : ''}
              ${isSupport ? `<button class="btn btn-sm btn-outline-danger ui-icon-button" type="button" data-action="delete" data-message-id="${message.telegramMessageId}" ${isDeleted ? 'disabled' : ''} aria-label="Удалить" data-ui-tooltip="Удалить"><i class="bi bi-trash" aria-hidden="true"></i><span class="visually-hidden">Удалить</span></button>` : ''}
            </div>
          </div>`
        : '';
      const avatarMarkup = options.renderMessageAvatar?.(
        options.resolveDialogMessageAvatarSpec?.(message, activeDialogState.context || {}),
        archivedHistory ? 'is-archived-history' : ''
      ) || '';

      return `
        <div class="chat-message-row ${senderType} ${archivedHistory ? 'is-archived-history' : ''}" data-telegram-message-id="${message?.telegramMessageId || ''}">
          ${avatarMarkup}
          <div class="chat-message-stack">
            <div class="chat-message-meta-line">
              <span class="chat-message-meta-sender">${senderMarkup}</span>
              <span class="chat-message-meta-time">${escapeHtml(timestamp)}</span>
              ${statusBadges}
            </div>
            ${forwardedBadge}
            <div class="chat-message-bubble-line ${canReply ? 'has-actions' : ''}">
              <div class="chat-message ${senderType} ${isDeleted ? 'is-deleted' : ''} ${archivedHistory ? 'is-archived-history' : ''}" data-message-preview="${escapeAttribute(messagePreviewText)}">
              ${replyPreview}
              ${body ? `<div class="chat-message-body">${body}</div>` : ''}
              ${media}
              </div>
              ${actionButtons}
            </div>
            ${originalBlock}
          </div>
        </div>
      `;
    }

    function isTechnicalHistoryMessage(message) {
      const type = String(message?.messageType || '').toLowerCase();
      const senderType = options.normalizeMessageSenderByType?.(message?.messageType, message?.sender) || '';
      const text = String(message?.message || '').toLowerCase();
      if (type.includes('feedback') || type.includes('rating')) return true;
      if (senderType === 'system' && (text.includes('поставьте оценку') || text.includes('оцените') || text.includes('оценк'))) {
        return true;
      }
      return false;
    }

    function filterDialogHistoryMessages(messages) {
      // questionnaireAnswer marks initial history, not proof that a client message is disposable.
      // Keep even short messages sent before the questionnaire so "see above" retains its context.
      return Array.isArray(messages)
        ? messages.filter((message) => !isTechnicalHistoryMessage(message))
        : [];
    }

    function resetPreviousDialogHistoryState() {
      state.previousBatches = [];
      state.previousNextOffset = 0;
      state.previousHasMore = true;
      state.previousLoading = false;
    }

    function renderPreviousDialogHistoryControls() {
      const activeDialogState = getActiveDialogState();
      if (!state.previousHasMore && !state.previousLoading) {
        return '';
      }
      const disabled = state.previousLoading || !activeDialogState.ticketId;
      const buttonLabel = state.previousLoading
        ? 'Загружаем предыдущие сообщения…'
        : 'Загрузить предыдущие сообщения';
      return `
        <div class="dialog-history-controls" data-history-boundary-control>
          <button class="btn btn-sm dialog-history-load-previous" type="button" data-action="load-previous-history" ${disabled ? 'disabled' : ''}>${escapeHtml(buttonLabel)}</button>
        </div>
      `;
    }

    function historyMessagesToHtml(messages, renderOptions = {}) {
      const open = new Set(Array.from(elements.detailsHistory?.querySelectorAll('details[data-questionnaire-history][open]') || []).map(node => node.dataset.questionnaireHistory));
      const result = [];
      for (let index = 0; index < messages.length;) {
        const first = messages[index];
        const choice = message => message?.messageType === 'questionnaire_choice' && String(message.sender).toLowerCase() === 'client' && !message.attachment && !message.editedAt && !message.deletedAt;
        if (!choice(first)) { result.push(messageToHtml(first, renderOptions)); index++; continue; }
        const group = [];
        do { group.push(messages[index++]); } while (index < messages.length && choice(messages[index]));
        const key = `${renderOptions.ticketId || getActiveDialogState().ticketId}|${first.telegramMessageId || first.timestamp}|${first.message}`;
        result.push(`<details class="ui-disclosure-native dialog-history-questionnaire" data-questionnaire-history="${escapeAttribute(key)}" ${open.has(key) ? 'open' : ''}><summary>Выбор в опроснике · ${group.length}</summary><div class="d-flex flex-column gap-2 p-2">${group.map(message => messageToHtml(message, renderOptions)).join('')}</div></details>`);
      }
      return result.join('');
    }

    function renderArchivedHistoryBatch(batch) {
      const messages = filterDialogHistoryMessages(batch?.messages || []);
      const ticketId = exactLegacyTicketId(batch?.ticketId) || '—';
      const requestNumber = String(batch?.requestNumber || '').trim();
      const heading = /^\d{8}-\d{3,}$/.test(requestNumber)
        ? `Предыдущее обращение №${requestNumber}`
        : 'Предыдущее обращение · номер не присвоен';
      const createdAt = formatTimestamp(batch?.createdAt || batch?.created_at, { includeTime: true, fallback: '—' });
      const status = String(batch?.status || '—').trim() || '—';
      const rawStatusKey = String(batch?.statusKey || batch?.status_key || status).toLowerCase();
      const statusKey = rawStatusKey === 'resolved' ? 'closed' : rawStatusKey === 'pending' ? 'waiting_operator' : rawStatusKey;
      const knownStatus = ['new', 'waiting_operator', 'waiting_client', 'closed', 'auto_closed', 'auto_processing'].includes(statusKey);
      const statusLabel = knownStatus ? (options.formatStatusLabel?.(status, '', statusKey) || status) : status;
      const statusBadge = options.renderStatusIcon?.(statusKey, statusLabel) || escapeHtml(statusLabel);
      const problem = String(batch?.problem || 'Без описания').trim() || 'Без описания';
      const sourceLabel = String(batch?.sourceLabel || batch?.source_label || '').trim();
      const channelName = String(batch?.channelName || batch?.channel_name || '').trim();
      const meta = [sourceLabel, channelName, createdAt].filter(Boolean).join(' · ');
      const body = messages.length
        ? historyMessagesToHtml(messages, { archivedHistory: true, ticketId })
        : '<div class="small text-muted">В обращении не найдено сообщений.</div>';
      return `
        <section class="chat-history-archive-section">
          <div class="chat-history-archive-head">
            <div class="fw-semibold">${escapeHtml(heading)}</div>
            <div class="small text-muted">${escapeHtml(meta || 'Архивная переписка')}</div>
            <div class="small">${statusBadge}</div>
            <div class="small mt-1 dialog-problem-text">${escapeHtml(problem)}</div>
          </div>
          <div class="d-flex flex-column gap-2 mt-3">
            ${body}
          </div>
        </section>
      `;
    }

    function captureHistoryViewport() {
      if (!elements.detailsHistory) return null;
      const container = elements.detailsHistory;
      const containerTop = container.getBoundingClientRect().top;
      const anchor = Array.from(container.querySelectorAll('.chat-message-row'))
        .find((row) => {
          const rect = row.getBoundingClientRect();
          return rect.bottom >= containerTop + 4;
        });
      return {
        scrollTop: container.scrollTop,
        pinnedToBottom: isHistoryPinnedToBottom(),
        anchorMessageId: String(anchor?.dataset?.telegramMessageId || '').trim(),
        anchorOffset: anchor ? anchor.getBoundingClientRect().top - containerTop : 0,
      };
    }

    function restoreHistoryViewport(snapshot, renderOptions = {}) {
      if (!elements.detailsHistory || !snapshot) return;
      const container = elements.detailsHistory;
      if (renderOptions.scrollToBottom !== false) {
        scrollHistoryToBottom({ afterDelay: true });
        return;
      }
      if (snapshot.pinnedToBottom && renderOptions.stickToBottom !== false) {
        scrollHistoryToBottom({ afterDelay: true });
        return;
      }
      if (snapshot.anchorMessageId) {
        const anchor = container.querySelector(`.chat-message-row[data-telegram-message-id="${CSS.escape(snapshot.anchorMessageId)}"]`);
        if (anchor instanceof HTMLElement) {
          container.scrollTop = Math.max(0, anchor.offsetTop - snapshot.anchorOffset);
          syncHistoryPinnedIntent();
          return;
        }
      }
      container.scrollTop = Math.max(0, snapshot.scrollTop);
      syncHistoryPinnedIntent();
    }

    function renderDialogHistory(renderOptions = {}) {
      if (!elements.detailsHistory) return;
      const viewportSnapshot = renderOptions.preserveViewport ? captureHistoryViewport() : null;
      const shouldScrollToBottom = renderOptions.scrollToBottom !== false;
      const shouldStickToBottom = shouldScrollToBottom
        || (viewportSnapshot?.pinnedToBottom === true && renderOptions.stickToBottom !== false);
      const currentMessages = filterDialogHistoryMessages(state.currentMessages);
      const controlsMarkup = renderPreviousDialogHistoryControls();
      const archivedMarkup = state.previousBatches.map(renderArchivedHistoryBatch).join('');
      const currentMarkup = currentMessages.length
        ? historyMessagesToHtml(currentMessages)
        : '<div class="text-muted">Сообщения не найдены.</div>';
      closeHistoryActionMenus();
      elements.detailsHistory.innerHTML = `${controlsMarkup}${archivedMarkup}${currentMarkup}`;
      hydrateMediaRoot(elements.detailsHistory, {
        onLayoutChange: () => {
          if (shouldStickToBottom && state.historyPinnedIntent === true) {
            scrollHistoryToBottom({ afterDelay: true });
          }
        },
      });
      bindHistoryMediaAutoScroll(elements.detailsHistory, { stickToBottom: shouldStickToBottom });
      if (viewportSnapshot) {
        restoreHistoryViewport(viewportSnapshot, renderOptions);
      } else if (shouldScrollToBottom) {
        scrollHistoryToBottom({ afterDelay: true });
      } else {
        syncHistoryPinnedIntent();
      }
    }

    function renderHistory(messages, renderOptions = {}) {
      state.currentMessages = Array.isArray(messages) ? messages : [];
      const filteredMessages = filterDialogHistoryMessages(state.currentMessages);
      state.lastHistoryMarker = historyMarker(filteredMessages);
      renderDialogHistory(renderOptions);
    }

    function appendHistoryMessage(message) {
      if (!elements.detailsHistory) return;
      if (isTechnicalHistoryMessage(message)) return;
      state.currentMessages = Array.isArray(state.currentMessages)
        ? [...state.currentMessages, message]
        : [message];
      renderDialogHistory({ scrollToBottom: true });
      scrollHistoryToBottom({ afterDelay: true });
      state.lastHistoryMarker = `local:${Date.now()}`;
    }

    function historyMarker(messages) {
      if (!Array.isArray(messages) || messages.length === 0) return 'empty';
      const last = messages[messages.length - 1] || {};
      return [
        messages.length,
        last.telegramMessageId || '',
        last.timestamp || '',
        last.sender || '',
        last.message || '',
      ].join('|');
    }

    async function loadPreviousDialogHistory() {
      const activeDialogState = getActiveDialogState();
      if (!activeDialogState.ticketId || state.previousLoading || !state.previousHasMore) return;
      state.previousLoading = true;
      renderDialogHistory({ scrollToBottom: false });
      try {
        const previousHeight = elements.detailsHistory ? elements.detailsHistory.scrollHeight : 0;
        const previousScrollTop = elements.detailsHistory ? elements.detailsHistory.scrollTop : 0;
        const resp = await fetch(buildPreviousDialogHistoryApiUrl(activeDialogState.ticketId, state.previousNextOffset), {
          credentials: 'same-origin',
          headers: { Accept: 'application/json' },
          cache: 'no-store',
        });
        window.DialogsAuthResponseRuntime?.ensureApiSession(resp);
        const data = await resp.json();
        if (!resp.ok || data?.success === false) {
          throw new Error(data?.error || `Ошибка ${resp.status}`);
        }
        if (data?.batch) {
          state.previousBatches = [data.batch, ...state.previousBatches];
          state.previousNextOffset = Number.isInteger(data?.next_offset)
            ? Number(data.next_offset)
            : (state.previousNextOffset + 1);
          state.previousHasMore = data?.has_more === true;
          renderDialogHistory({ scrollToBottom: false });
          if (elements.detailsHistory) {
            const nextHeight = elements.detailsHistory.scrollHeight;
            elements.detailsHistory.scrollTop = previousScrollTop + Math.max(0, nextHeight - previousHeight);
            syncHistoryPinnedIntent();
          }
        } else {
          state.previousHasMore = false;
          renderDialogHistory({ scrollToBottom: false });
        }
      } catch (error) {
        if (error?.code === 'session_expired') return;
        state.previousHasMore = state.previousHasMore || state.previousBatches.length === 0;
        renderDialogHistory({ scrollToBottom: false });
        notify(error.message || 'Не удалось загрузить предыдущие сообщения', 'warning');
      } finally {
        state.previousLoading = false;
        renderDialogHistory({ scrollToBottom: false });
      }
    }

    async function refreshHistory() {
      const activeDialogState = getActiveDialogState();
      if (!activeDialogState.ticketId) return;
      if (state.historyLoading) { state.historyRefreshQueued = true; return; }
      state.historyLoading = true;
      try {
        const url = buildDialogHistoryApiUrl(activeDialogState.ticketId, activeDialogState.channelId, withChannelParam);
        const resp = await fetch(url, {
          credentials: 'same-origin',
          headers: { Accept: 'application/json' },
          cache: 'no-store',
        });
        window.DialogsAuthResponseRuntime?.ensureApiSession(resp);
        const data = await resp.json();
        const currentDialog = getActiveDialogState();
        if (currentDialog.ticketId !== activeDialogState.ticketId || currentDialog.channelId !== activeDialogState.channelId) return;
        if (!resp.ok || !data?.success) {
          throw new Error(data?.error || `Ошибка ${resp.status}`);
        }
        const messages = data.messages || [];
        const marker = historyMarker(filterDialogHistoryMessages(messages));
        const hasHistoryChanges = marker !== state.lastHistoryMarker;
        if (hasHistoryChanges) {
          const shouldPreserveViewport = state.lastHistoryMarker !== null;
          renderHistory(
            messages,
            shouldPreserveViewport
              ? { scrollToBottom: false, preserveViewport: true, stickToBottom: true }
              : {}
          );
        }
        options.updateDialogUnreadCount?.(0);
        if (hasHistoryChanges) {
          options.requestSidebarNotificationRefresh?.('dialogs-history-change');
        }
      } catch (_error) {
        // ignore polling errors
      } finally {
        state.historyLoading = false;
        if (state.historyRefreshQueued) {
          state.historyRefreshQueued = false; void refreshHistory();
        }
      }
    }

    function startHistoryPolling() {
      if (state.historyPollTimer) return;
      state.historyPollTimer = setInterval(refreshHistory, options.historyPollInterval);
    }

    function stopHistoryPolling() {
      if (state.historyPollTimer) {
        clearInterval(state.historyPollTimer);
        state.historyPollTimer = null;
      }
    }

    function isMediaInputElement(mediaInput) {
      return Boolean(mediaInput)
        && typeof mediaInput === 'object'
        && String(mediaInput.type || '').toLowerCase() === 'file'
        && 'files' in mediaInput;
    }

    function getSelectedMediaFiles(mediaInput) {
      return isMediaInputElement(mediaInput) ? Array.from(mediaInput.files || []) : [];
    }

    function isUploadableMediaFile(file) {
      if (!file || typeof file !== 'object') return false;
      if (typeof File === 'function' && file instanceof File) return true;
      if (typeof Blob === 'function' && file instanceof Blob) return true;
      return typeof file.size === 'number'
        && (typeof file.type === 'string' || typeof file.arrayBuffer === 'function');
    }

    function resolvePendingMediaFileName(file, fallbackName = '') {
      const directName = typeof file?.name === 'string' ? file.name.trim() : '';
      const stagedName = typeof file?.__dialogsPendingName === 'string' ? file.__dialogsPendingName.trim() : '';
      return directName || stagedName || fallbackName || `attachment-${Date.now()}.bin`;
    }

    function createClipboardUploadFile(file, fallbackName) {
      if (!isUploadableMediaFile(file)) {
        return null;
      }
      const normalizedName = String(fallbackName || '').trim() || `clipboard-${Date.now()}.png`;
      if (typeof File === 'function') {
        try {
          const normalizedType = String(file.type || '').trim() || 'application/octet-stream';
          return new File([file], resolvePendingMediaFileName(file, normalizedName), { type: normalizedType });
        } catch (error) {
          // Fall back to using Blob directly below.
        }
      }
      try {
        Object.defineProperty(file, '__dialogsPendingName', {
          value: resolvePendingMediaFileName(file, normalizedName),
          configurable: true,
        });
      } catch (error) {
        file.__dialogsPendingName = resolvePendingMediaFileName(file, normalizedName);
      }
      return file;
    }

    function getStagedMediaFiles(mediaInput) {
      if (!isMediaInputElement(mediaInput) || !Array.isArray(mediaInput.__stagedMediaFiles)) {
        return [];
      }
      return mediaInput.__stagedMediaFiles.filter((file) => isUploadableMediaFile(file));
    }

    function getPendingMediaFiles(mediaInput) {
      return getSelectedMediaFiles(mediaInput).concat(getStagedMediaFiles(mediaInput));
    }

    function formatPendingMediaSize(bytes) {
      const numeric = Number(bytes);
      if (!Number.isFinite(numeric) || numeric <= 0) {
        return 'размер неизвестен';
      }
      if (numeric < 1024) {
        return `${numeric} Б`;
      }
      if (numeric < 1024 * 1024) {
        return `${(numeric / 1024).toFixed(numeric < 10 * 1024 ? 1 : 0)} КБ`;
      }
      return `${(numeric / (1024 * 1024)).toFixed(numeric < 10 * 1024 * 1024 ? 1 : 0)} МБ`;
    }

    function resolvePendingMediaKind(file) {
      const type = String(file?.type || '').toLowerCase();
      if (type.startsWith('image/')) return 'image';
      if (type.startsWith('video/')) return 'video';
      if (type.startsWith('audio/')) return 'audio';
      if (type.includes('pdf')) return 'pdf';
      return 'file';
    }

    function resolvePendingMediaKindLabel(file) {
      switch (resolvePendingMediaKind(file)) {
        case 'image':
          return 'Изображение';
        case 'video':
          return 'Видео';
        case 'audio':
          return 'Аудио';
        case 'pdf':
          return 'PDF';
        default:
          return 'Файл';
      }
    }

    function releasePendingMediaPreviewUrls(container) {
      if (!(container instanceof HTMLElement) || !Array.isArray(container.__dialogsPendingPreviewUrls)) {
        return;
      }
      container.__dialogsPendingPreviewUrls.forEach((url) => {
        try {
          URL.revokeObjectURL(url);
        } catch (_error) {
          // ignore cleanup issues for object URLs
        }
      });
      container.__dialogsPendingPreviewUrls = [];
    }

    function buildPendingMediaThumb(file, previewUrls) {
      const kind = resolvePendingMediaKind(file);
      if (kind === 'image' && typeof URL !== 'undefined' && typeof URL.createObjectURL === 'function') {
        try {
          const objectUrl = URL.createObjectURL(file);
          previewUrls.push(objectUrl);
          return `<div class="dialog-pending-media-thumb"><img src="${escapeAttribute(objectUrl)}" alt="${escapeAttribute(resolvePendingMediaFileName(file, 'image'))}"></div>`;
        } catch (_error) {
          // Fall through to text icon below.
        }
      }
      const fallbackIcon = kind === 'video'
        ? '🎬'
        : (kind === 'audio'
          ? '🎧'
          : (kind === 'pdf' ? '📄' : '📎'));
      return `<div class="dialog-pending-media-thumb" aria-hidden="true">${fallbackIcon}</div>`;
    }

    function setSelectedMediaFiles(mediaInput, files) {
      if (!isMediaInputElement(mediaInput)) {
        return;
      }
      if (typeof DataTransfer === 'function') {
        const transfer = new DataTransfer();
        files.forEach((file) => {
          try {
            transfer.items.add(file);
          } catch (_error) {
            // Ignore individual add failures and fall back below if needed.
          }
        });
        mediaInput.files = transfer.files;
        mediaInput.__stagedMediaFiles = [];
        return;
      }
      mediaInput.value = '';
      mediaInput.__stagedMediaFiles = files.concat(getStagedMediaFiles(mediaInput));
    }

    function removePendingMediaFile(mediaInput, fileIndex) {
      if (!isMediaInputElement(mediaInput)) {
        return 0;
      }
      const normalizedIndex = Number.parseInt(fileIndex, 10);
      if (!Number.isFinite(normalizedIndex) || normalizedIndex < 0) {
        return getPendingMediaFiles(mediaInput).length;
      }
      const selectedFiles = getSelectedMediaFiles(mediaInput);
      const stagedFiles = getStagedMediaFiles(mediaInput);
      if (normalizedIndex < selectedFiles.length) {
        const nextSelectedFiles = selectedFiles.filter((_, index) => index !== normalizedIndex);
        setSelectedMediaFiles(mediaInput, nextSelectedFiles);
      } else {
        const stagedIndex = normalizedIndex - selectedFiles.length;
        mediaInput.__stagedMediaFiles = stagedFiles.filter((_, index) => index !== stagedIndex);
      }
      const totalFiles = getPendingMediaFiles(mediaInput).length;
      mediaInput.dispatchEvent(new CustomEvent(PENDING_MEDIA_CHANGED_EVENT, { detail: { count: totalFiles } }));
      return totalFiles;
    }

    function renderPendingMediaPreview(mediaInput, container, config = {}) {
      if (!(container instanceof HTMLElement)) {
        return;
      }
      releasePendingMediaPreviewUrls(container);
      const pendingFiles = getPendingMediaFiles(mediaInput);
      if (!pendingFiles.length) {
        container.classList.add('d-none');
        container.innerHTML = '';
        return;
      }
      const previewUrls = [];
      const title = String(config.title || 'Вложения к сообщению').trim() || 'Вложения к сообщению';
      const hint = String(config.hint || 'Нажмите «Отправить», чтобы отправить вложения клиенту.').trim();
      container.innerHTML = `
        <div class="dialog-pending-media-preview">
          <div class="small text-muted">${escapeHtml(title)}</div>
          ${hint ? `<div class="small text-muted">${escapeHtml(hint)}</div>` : ''}
          <div class="dialog-pending-media-preview-grid">
            ${pendingFiles.map((file, index) => {
              const fileName = resolvePendingMediaFileName(file);
              const details = `${resolvePendingMediaKindLabel(file)} · ${formatPendingMediaSize(file?.size)}`;
              return `
                <div class="dialog-pending-media-card">
                  ${buildPendingMediaThumb(file, previewUrls)}
                  <div class="dialog-pending-media-meta">
                    <div class="dialog-pending-media-name">${escapeHtml(fileName)}</div>
                    <div class="dialog-pending-media-details">${escapeHtml(details)}</div>
                  </div>
                  <button class="btn btn-sm btn-link text-danger p-0 dialog-pending-media-remove ui-icon-button" type="button" data-pending-media-remove="${index}" aria-label="Убрать" data-ui-tooltip="Убрать"><i class="bi bi-trash" aria-hidden="true"></i><span class="visually-hidden">Убрать</span></button>
                </div>
              `;
            }).join('')}
          </div>
        </div>
      `;
      container.__dialogsPendingPreviewUrls = previewUrls;
      container.classList.remove('d-none');
    }

    function stageMediaFilesInInput(mediaInput, files) {
      if (!isMediaInputElement(mediaInput) || !files?.length) {
        return 0;
      }
      const acceptedFiles = Array.from(files).filter((file) => isUploadableMediaFile(file));
      if (!acceptedFiles.length) {
        return getPendingMediaFiles(mediaInput).length;
      }
      const selectedFiles = getSelectedMediaFiles(mediaInput);
      const stagedFiles = getStagedMediaFiles(mediaInput);
      if (typeof DataTransfer === 'function') {
        try {
          setSelectedMediaFiles(mediaInput, selectedFiles.concat(stagedFiles, acceptedFiles));
        } catch (_error) {
          mediaInput.__stagedMediaFiles = stagedFiles.concat(acceptedFiles);
        }
      } else {
        mediaInput.__stagedMediaFiles = stagedFiles.concat(acceptedFiles);
      }
      const totalFiles = getPendingMediaFiles(mediaInput).length;
      mediaInput.dispatchEvent(new CustomEvent(PENDING_MEDIA_CHANGED_EVENT, { detail: { count: totalFiles } }));
      return totalFiles;
    }

    function clearPendingMediaFiles(mediaInput) {
      if (!isMediaInputElement(mediaInput)) {
        return;
      }
      mediaInput.value = '';
      mediaInput.__stagedMediaFiles = [];
      mediaInput.dispatchEvent(new CustomEvent(PENDING_MEDIA_CHANGED_EVENT, { detail: { count: 0 } }));
    }

    async function sendMediaFiles(files, sendOptions = {}) {
      const activeDialogState = getActiveDialogState();
      const activeWorkspaceState = getActiveWorkspaceState();
      const ticketId = exactLegacyTicketId(sendOptions.ticketId || activeDialogState.ticketId || activeWorkspaceState.ticketId);
      if (!ticketId || !files || files.length === 0) return;
      const workspace = sendOptions.contextKind === 'workspace';
      const view = workspace ? options.captureWorkspaceView?.() : options.captureDetailsView?.();
      const current = () => typeof sendOptions.isCurrent === 'function' ? sendOptions.isCurrent()
        : view !== undefined ? (workspace ? options.isWorkspaceViewCurrent?.(view) : options.isDetailsViewCurrent?.(view)) === true
          : exactLegacyTicketId((workspace ? getActiveWorkspaceState() : getActiveDialogState()).ticketId) === ticketId;
      const sourceRow = workspace ? activeWorkspaceState.row : activeDialogState.row;
      const sentFiles = Array.from(files);
      const originalText = elements.detailsReplyText?.value;
      const captionSource = typeof sendOptions.caption === 'string' ? sendOptions.caption : elements.detailsReplyText?.value || '';
      const caption = String(captionSource).trim();
      const replyToTelegramId = Number.isFinite(Number(sendOptions.replyToTelegramId))
        ? Number(sendOptions.replyToTelegramId)
        : null;
      const sendButton = sendOptions.sendButton || elements.detailsReplySend;
      const mediaInput = sendOptions.mediaInput || elements.detailsReplyMedia;
      const appendHistoryFlag = sendOptions.appendHistory !== false;
      let sentSuccessfully = false;
      if (sendButton) sendButton.disabled = true;
      try {
        for (const file of sentFiles) {
          const formData = new FormData();
          formData.append('file', file, resolvePendingMediaFileName(file));
          if (caption) {
            formData.append('message', caption);
          }
          if (replyToTelegramId !== null) {
            formData.append('replyToTelegramId', String(replyToTelegramId));
          }
          const resp = await fetch(`/api/dialog-ticket/media?ticketId=${encodeURIComponent(ticketId)}`, {
            method: 'POST',
            body: formData,
          });
          const data = await (window.PanelErrors ? window.PanelErrors.read(resp, { sending: true }) : resp.json());
          if (!resp.ok || !data?.success) {
            throw new Error(data?.error || `Ошибка ${resp.status}`);
          }
          if (!workspace && current()) options.updateDetailsResponsible?.(data.responsible || activeDialogState.context?.operatorName || '');
          if (appendHistoryFlag && current()) {
            appendHistoryMessage({
              sender: options.operatorDisplayName || data.responsible || 'Оператор',
              message: data.message || '',
              timestamp: data.timestamp || new Date().toISOString(),
              messageType: data.messageType || 'operator_media',
              attachment: data.attachment || null,
            });
          }
          if (sourceRow) {
            options.updateRowStatus?.(sourceRow, 'pending', 'ожидает ответа клиента', 'waiting_client', 0);
          }
          if (!workspace && current()) options.updateDetailsStatusSummary?.('ожидает ответа клиента', 'waiting_client');
          if (ticketId === activeWorkspaceState.ticketId) {
            options.emitWorkspaceTelemetry?.('workspace_media_sent', {
              ticketId,
              reason: data.messageType || file.type || 'attachment',
              contractVersion: activeWorkspaceState.payload?.contract_version || 'workspace.v1',
            });
          }
        }
        sentSuccessfully = true;
        if (!current()) return true;
        if (typeof sendOptions.afterSuccess === 'function') {
          await sendOptions.afterSuccess();
        } else if (elements.detailsReplyText && elements.detailsReplyText.value === originalText) {
          elements.detailsReplyText.value = '';
        }
        return true;
      } catch (error) {
        notify((error?.isPanelError ? error : window.PanelErrors?.network(error, { sending: true }) || error).message || sendOptions.errorMessage || 'Не удалось отправить медиа', 'error');
        return false;
      } finally {
        if (sendButton && current()) sendButton.disabled = false;
        if (mediaInput && sentSuccessfully && current()) {
          const remaining = getPendingMediaFiles(mediaInput).filter(file => !sentFiles.includes(file));
          clearPendingMediaFiles(mediaInput);
          if (remaining.length) stageMediaFilesInInput(mediaInput, remaining);
        }
      }
    }

    function extractClipboardImageFiles(event) {
      const files = [];
      let sequence = 1;
      const mimeToExtension = (mimeType) => {
        const normalized = String(mimeType || '').toLowerCase();
        if (!normalized) return 'png';
        if (normalized.includes('jpeg') || normalized.includes('jpg')) return 'jpg';
        if (normalized.includes('webp')) return 'webp';
        if (normalized.includes('gif')) return 'gif';
        if (normalized.includes('bmp')) return 'bmp';
        if (normalized.includes('svg')) return 'svg';
        if (normalized.includes('png')) return 'png';
        return 'png';
      };
      const items = Array.from(event?.clipboardData?.items || []);
      for (const item of items) {
        if (item?.kind !== 'file' || !String(item.type || '').startsWith('image/')) continue;
        const file = item.getAsFile ? item.getAsFile() : null;
        if (!file) continue;
        const extension = mimeToExtension(file.type);
        const generatedName = `clipboard-${Date.now()}-${sequence++}.${extension}`;
        const normalizedFile = createClipboardUploadFile(file, generatedName);
        if (normalizedFile) {
          files.push(normalizedFile);
        }
      }
      if (!files.length) {
        const clipboardFiles = Array.from(event?.clipboardData?.files || []);
        for (const file of clipboardFiles) {
          if (!String(file?.type || '').startsWith('image/')) continue;
          const extension = mimeToExtension(file.type);
          const generatedName = `clipboard-${Date.now()}-${sequence++}.${extension}`;
          const normalizedFile = createClipboardUploadFile(file, generatedName);
          if (normalizedFile) {
            files.push(normalizedFile);
          }
        }
      }
      return files;
    }

    async function sendWorkspaceMediaFiles(files, sendOptions = {}) {
      const activeWorkspaceState = getActiveWorkspaceState();
      const view = options.captureWorkspaceView?.();
      const originalText = activeWorkspaceState.composerText?.value;
      const current = () => view !== undefined ? options.isWorkspaceViewCurrent?.(view) === true
        : exactLegacyTicketId(getActiveWorkspaceState().ticketId) === exactLegacyTicketId(activeWorkspaceState.ticketId);
      const afterSuccess = typeof sendOptions.afterSuccess === 'function' ? sendOptions.afterSuccess : null;
      await sendMediaFiles(files, {
        ticketId: activeWorkspaceState.ticketId,
        contextKind: 'workspace',
        isCurrent: current,
        caption: typeof sendOptions.caption === 'string'
          ? sendOptions.caption
          : (activeWorkspaceState.composerText?.value || ''),
        replyToTelegramId: sendOptions.replyToTelegramId,
        sendButton: sendOptions.sendButton || activeWorkspaceState.composerSend,
        mediaInput: sendOptions.mediaInput || activeWorkspaceState.composerMedia,
        appendHistory: false,
        successMessage: sendOptions.successMessage,
        errorMessage: sendOptions.errorMessage,
        afterSuccess: async () => {
          if (!current()) return;
          if (activeWorkspaceState.composerText && activeWorkspaceState.composerText.value === originalText) {
            activeWorkspaceState.composerText.value = '';
          }
          options.saveWorkspaceDraft?.(activeWorkspaceState.composerTicketId, activeWorkspaceState.composerText?.value || '');
          if (afterSuccess) {
            await afterSuccess();
          }
          if (!current()) return;
          await options.reloadWorkspaceSection?.('messages', {
            stateElement: activeWorkspaceState.messagesState,
            errorElement: activeWorkspaceState.messagesError,
            statusText: 'Обновление ленты после отправки медиа…',
            failMessage: 'Медиа отправлено, но лента workspace не обновилась автоматически.',
          });
        },
      });
    }

    function handleMediaSurfaceClick(event) {
      const playButton = event.target.closest('.chat-audio-play');
      if (playButton) {
        const src = playButton.dataset.audioSrc;
        if (!src) return true;
        if (state.activeAudioPlayer && state.activeAudioSource === src && !state.activeAudioPlayer.paused) {
          state.activeAudioPlayer.pause();
          playButton.textContent = 'Воспроизвести';
          return true;
        }
        if (state.activeAudioPlayer) {
          state.activeAudioPlayer.pause();
        }
        state.activeAudioPlayer = new Audio(src);
        state.activeAudioSource = src;
        playButton.textContent = 'Пауза';
        state.activeAudioPlayer.addEventListener('ended', () => {
          playButton.textContent = 'Воспроизвести';
        });
        state.activeAudioPlayer.play().catch(() => {
          playButton.textContent = 'Воспроизвести';
        });
        return true;
      }
      const imagePreview = event.target.closest('[data-image-src]');
      if (imagePreview) {
        const src = imagePreview.dataset.imageSrc;
        if (!src) return true;
        showImagePreview(src, imagePreview.dataset.mediaName || 'image');
        return true;
      }
      const videoPreview = event.target.closest('[data-video-src]');
      if (videoPreview) {
        const src = videoPreview.dataset.videoSrc;
        if (!src) return true;
        showVideoPreview(src);
        return true;
      }
      return false;
    }

    function clearHistoryActionMenuPortal() {
      const portal = getHistoryActionMenuPortal();
      if (!portal) {
        return;
      }
      portal.classList.remove('is-open');
      portal.setAttribute('aria-hidden', 'true');
      portal.innerHTML = '';
      portal.removeAttribute('data-source-message-id');
      portal.style.removeProperty('top');
      portal.style.removeProperty('left');
      portal.style.removeProperty('visibility');
    }

    function positionHistoryActionMenuPortal(menu) {
      const portal = getHistoryActionMenuPortal();
      const toggle = menu?.querySelector?.('[data-action-menu]');
      if (!portal || !toggle) {
        return false;
      }
      portal.style.visibility = 'hidden';
      portal.classList.add('is-open');
      portal.setAttribute('aria-hidden', 'false');
      const toggleRect = toggle.getBoundingClientRect();
      const portalRect = portal.getBoundingClientRect();
      const viewportPadding = 12;
      const gap = 6;
      const maxLeft = Math.max(viewportPadding, window.innerWidth - portalRect.width - viewportPadding);
      let left = Math.min(Math.max(viewportPadding, toggleRect.left), maxLeft);
      let top = toggleRect.bottom + gap;
      const maxTop = window.innerHeight - portalRect.height - viewportPadding;
      if (top > maxTop) {
        top = Math.max(viewportPadding, toggleRect.top - portalRect.height - gap);
      }
      portal.style.left = `${Math.round(left)}px`;
      portal.style.top = `${Math.round(top)}px`;
      portal.style.visibility = 'visible';
      return true;
    }

    function requestHistoryActionMenuPortalReposition() {
      const portal = getHistoryActionMenuPortal();
      if (!portal?.classList.contains('is-open')) {
        return;
      }
      if (state.historyActionMenuRepositionFrame) {
        return;
      }
      const schedule = typeof window.requestAnimationFrame === 'function'
        ? window.requestAnimationFrame.bind(window)
        : (callback) => window.setTimeout(callback, 16);
      state.historyActionMenuRepositionFrame = schedule(() => {
        state.historyActionMenuRepositionFrame = null;
        const menu = elements.detailsHistory?.querySelector('.chat-message-menu.is-open');
        if (!menu || !positionHistoryActionMenuPortal(menu)) {
          closeHistoryActionMenus();
        }
      });
    }

    function setHistoryActionMenuOpen(
      menu,
      open,
      restoreFocus = false
    ) {
      if (!menu) return;

      const shouldOpen = Boolean(open);
      const toggle = menu.querySelector('[data-action-menu]');
      const inlineList = menu.querySelector('.chat-message-menu-list');
      const portal = getHistoryActionMenuPortal();

      menu.classList.toggle('is-open', shouldOpen);
      menu.classList.remove('is-portaled-open');

      if (portal && shouldOpen && inlineList) {
        portal.innerHTML = inlineList.innerHTML;
        const sourceMessageId = String(menu.closest('.chat-message-row')?.dataset.telegramMessageId || '').trim();
        if (sourceMessageId) {
          portal.dataset.sourceMessageId = sourceMessageId;
        } else {
          portal.removeAttribute('data-source-message-id');
        }
        if (positionHistoryActionMenuPortal(menu)) {
          menu.classList.add('is-portaled-open');
        } else {
          clearHistoryActionMenuPortal();
        }
      } else if (!shouldOpen) {
        clearHistoryActionMenuPortal();
      }

      if (toggle) {
        toggle.setAttribute(
          'aria-expanded',
          shouldOpen ? 'true' : 'false'
        );
      }

      if (!shouldOpen && restoreFocus && toggle) {
        window.requestAnimationFrame(() => {
          toggle.focus({ preventScroll: true });
        });
      }

      elements.detailsHistory?.classList.toggle(
        'has-open-message-menu',
        Boolean(elements.detailsHistory.querySelector('.chat-message-menu.is-open'))
      );
    }

    function closeHistoryActionMenus(
      exceptMenu = null,
      restoreFocus = false
    ) {
      if (!elements.detailsHistory) return;

      elements.detailsHistory
        .querySelectorAll('.chat-message-menu.is-open')
        .forEach((menu) => {
          if (menu !== exceptMenu) {
            setHistoryActionMenuOpen(
              menu,
              false,
              restoreFocus
            );
          }
        });
    }

    function setHistoryActionHover(messageNode) {
      if (!elements.detailsHistory) return;
      elements.detailsHistory.querySelectorAll('.chat-message.is-actions-hovered').forEach((node) => {
        node.classList.toggle('is-actions-hovered', node === messageNode);
      });
      messageNode?.classList.add('is-actions-hovered');
    }

    function resolveHistoryMessageNode(rawMessageId) {
      if (!elements.detailsHistory) {
        return null;
      }
      const messageId = Number.parseInt(rawMessageId, 10);
      if (!Number.isSafeInteger(messageId)) {
        return null;
      }
      return elements.detailsHistory.querySelector(
        `.chat-message-row[data-telegram-message-id="${messageId}"] .chat-message`
      );
    }

    function focusHistoryReplyTarget(rawMessageId) {
      if (!elements.detailsHistory) return;
      const messageId = Number.parseInt(rawMessageId, 10);
      if (!Number.isSafeInteger(messageId)) return;
      const target = elements.detailsHistory.querySelector(
        `.chat-message-row[data-telegram-message-id="${messageId}"]`
      );
      if (!target) {
        notify('Исходное сообщение ещё не загружено в историю.', 'info');
        return;
      }
      clearReplyTargetHighlightTimers();
      clearReplyTargetHighlight();
      const disclosure = target.closest?.('details[data-questionnaire-history]');
      if (disclosure) disclosure.open = true;
      target.scrollIntoView({ behavior: 'smooth', block: 'center' });
      const requestId = state.replyTargetHighlightRequestId;
      waitForHistoryScrollSettled(() => {
        if (requestId !== state.replyTargetHighlightRequestId || !target.isConnected) {
          return;
        }
        target.classList.remove('is-reply-target-highlight');
        void target.offsetWidth;
        target.classList.add('is-reply-target-highlight');
        state.replyTargetHighlightTimeout = window.setTimeout(() => {
          if (requestId !== state.replyTargetHighlightRequestId || !target.isConnected) {
            return;
          }
          target.classList.remove('is-reply-target-highlight');
          state.replyTargetHighlightTimeout = null;
        }, 2200);
      });
    }

    async function handleHistoryAction(button) {
      const ticketId = exactLegacyTicketId(getActiveDialogState().ticketId);
      if (!(button instanceof HTMLElement) || !ticketId) {
        return;
      }
      const actionView = options.captureDetailsView?.();
      const currentView = () => actionView !== undefined ? options.isDetailsViewCurrent?.(actionView) === true
        : exactLegacyTicketId(getActiveDialogState().ticketId) === ticketId;
      closeHistoryActionMenus();
      const messageId = Number.parseInt(button.dataset.messageId, 10);
      if (!Number.isFinite(messageId)) return;
      const action = button.dataset.action;
      if (action === 'reply') {
        const previewText = String(button.dataset.messagePreview || '').trim()
          || resolveHistoryMessageNode(messageId)?.dataset.messagePreview
          || resolveHistoryMessageNode(messageId)?.querySelector('.chat-message-body')?.textContent
          || '';
        setReplyTarget(messageId, previewText);
        if (elements.detailsReplyText) {
          elements.detailsReplyText.focus();
        }
        return;
      }
      if (action === 'edit') {
        const current = resolveHistoryMessageNode(messageId)?.querySelector('.chat-message-body')?.textContent || '';
        const nextText = (await window.PanelDialogs.prompt('Введите новый текст сообщения:', current.trim()));
        if (!nextText || !nextText.trim() || !currentView()) return;
        const response = await fetch(`/api/dialog-ticket/edit?ticketId=${encodeURIComponent(ticketId)}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ telegramMessageId: messageId, message: nextText.trim() }),
        });
        const payload = await response.json();
        if (!response.ok || !payload?.success) {
          throw new Error(payload?.error || `Ошибка ${response.status}`);
        }
        if (currentView()) await refreshHistory();
        return;
      }
      if (action === 'delete') {
        if (!(await window.PanelDialogs.confirm('Удалить сообщение у клиента?')) || !currentView()) return;
        const response = await fetch(`/api/dialog-ticket/delete?ticketId=${encodeURIComponent(ticketId)}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ telegramMessageId: messageId }),
        });
        const payload = await response.json();
        if (!response.ok || !payload?.success) {
          throw new Error(payload?.error || `Ошибка ${response.status}`);
        }
        if (currentView()) await refreshHistory();
      }
    }

    function bindHistoryInteractionEvents() {
      if (state.historyInteractionsBound) {
        return;
      }
      state.historyInteractionsBound = true;
      if (elements.detailsHistory) {
        elements.detailsHistory.addEventListener('scroll', () => {
          syncHistoryPinnedIntent();
          requestHistoryActionMenuPortalReposition();
        }, { passive: true });
        elements.detailsHistory.addEventListener('pointerover', (event) => {
          const messageNode = event.target.closest('.chat-message');
          if (messageNode && elements.detailsHistory.contains(messageNode)) {
            setHistoryActionHover(messageNode);
          }
        });
        elements.detailsHistory.addEventListener('pointerout', (event) => {
          const messageNode = event.target.closest('.chat-message');
          const nextMessageNode = event.relatedTarget?.closest?.('.chat-message');
          if (messageNode && messageNode !== nextMessageNode) {
            messageNode.classList.remove('is-actions-hovered');
          }
        });
        elements.detailsHistory.addEventListener('click', async (event) => {
          const loadPreviousButton = event.target.closest('button[data-action="load-previous-history"]');
          if (loadPreviousButton) {
            await loadPreviousDialogHistory();
            return;
          }
          const replySource = event.target.closest('[data-history-reply-source]');
          if (replySource) {
            focusHistoryReplyTarget(replySource.dataset.replyToMessageId);
            return;
          }
          if (handleMediaSurfaceClick(event)) {
            return;
          }
          const menuToggle = event.target.closest('[data-action-menu]');
          if (menuToggle) {
            const menu = menuToggle.closest('.chat-message-menu');
            if (!menu) return;
            const shouldOpen = !menu.classList.contains('is-open');
            closeHistoryActionMenus(menu);
            setHistoryActionMenuOpen(menu, shouldOpen);
            return;
          }
          const button = event.target.closest('button[data-action]');
          if (button) {
            await handleHistoryAction(button);
          }
        });
        elements.detailsReplyMedia.addEventListener(PENDING_MEDIA_CHANGED_EVENT, (event) => {
          updateDetailsPendingMediaTrigger(event?.detail?.count);
          updateDetailsPendingMediaPreview();
        });
        updateDetailsPendingMediaTrigger();
        updateDetailsPendingMediaPreview();
      }

      if (elements.detailsHistoryActionMenuPortal) {
        elements.detailsHistoryActionMenuPortal.addEventListener('click', async (event) => {
          const button = event.target.closest('button[data-action]');
          if (!button) {
            return;
          }
          await handleHistoryAction(button);
        });
      }

      document.addEventListener('click', (event) => {
        if (!elements.detailsHistory) return;
        if (event.target.closest('.chat-message-menu')) return;
        if (event.target.closest('.chat-message-menu-portal')) return;
        closeHistoryActionMenus();
      });

      window.addEventListener('resize', requestHistoryActionMenuPortalReposition, { passive: true });

		document.addEventListener('keydown', (event) => {
			if (event.key !== 'Escape' || !elements.detailsHistory) {
				return;
			}

			const openMenu =
				elements.detailsHistory.querySelector(
					'.chat-message-menu.is-open'
				);

			if (!openMenu) {
				return;
			}

			event.preventDefault();
			event.stopPropagation();

			setHistoryActionMenuOpen(
				openMenu,
				false,
				true
			);
		});

      if (elements.detailsReplyMediaTrigger && elements.detailsReplyMedia) {
        elements.detailsReplyMediaTrigger.addEventListener('click', () => {
          elements.detailsReplyMedia.click();
        });
        elements.detailsReplyMedia.addEventListener('change', () => {
          const totalFiles = getPendingMediaFiles(elements.detailsReplyMedia).length;
          updateDetailsPendingMediaTrigger(totalFiles);
          updateDetailsPendingMediaPreview();
        });
      }

      if (elements.detailsReplyMediaPreview && elements.detailsReplyMedia) {
        elements.detailsReplyMediaPreview.addEventListener('click', (event) => {
          const removeButton = event.target.closest('[data-pending-media-remove]');
          if (!removeButton) {
            return;
          }
          const totalFiles = removePendingMediaFile(elements.detailsReplyMedia, removeButton.dataset.pendingMediaRemove);
          updateDetailsPendingMediaTrigger(totalFiles);
          updateDetailsPendingMediaPreview();
        });
      }

      if (elements.replyTargetClear) {
        elements.replyTargetClear.addEventListener('click', () => {
          resetReplyTarget();
          if (elements.detailsReplyText) {
            elements.detailsReplyText.focus();
          }
        });
      }

      if (elements.mediaPreviewModalEl) {
        elements.mediaPreviewModalEl.addEventListener('hidden.bs.modal', () => {
          resetMediaPreview();
        });
      }
    }

    return {
      resetReplyTarget,
      setReplyTarget,
      getActiveReplyToTelegramId,
      resetMediaPreview,
      showImagePreview,
      showVideoPreview,
      adjustMediaPreviewZoom,
      handleMediaPreviewEscape,
      buildMediaMarkup,
      messageToHtml,
      historyMessagesToHtml,
      filterDialogHistoryMessages,
      resetPreviousDialogHistoryState,
      renderPreviousDialogHistoryControls,
      renderArchivedHistoryBatch,
      renderDialogHistory,
      renderHistory,
      appendHistoryMessage,
      isHistoryPinnedToBottom,
      scrollHistoryToBottom,
      historyMarker,
      loadPreviousDialogHistory,
      refreshHistory,
      startHistoryPolling,
      stopHistoryPolling,
      sendMediaFiles,
      stageMediaFilesInInput,
      getPendingMediaFiles,
      clearPendingMediaFiles,
      renderPendingMediaPreview,
      removePendingMediaFile,
      extractClipboardImageFiles,
      sendWorkspaceMediaFiles,
      hydrateMediaRoot,
      handleMediaSurfaceClick,
      bindHistoryInteractionEvents,
    };
  }

  window.DialogsDetailsHistoryRuntime = {
      createRuntime,
    };
})();
