(function (routerId) {
  'use strict';

  const libraryPath = '/media/library';
  const playerPath = '/media/play';
  const pageUrl = new URL(location.href);
  if (!pageUrl.pathname.startsWith('/media/') || !document.getElementById('media-search') ||
      document.documentElement.hasAttribute('data-shizzi-plus-media-ready')) {
    return;
  }
  document.documentElement.setAttribute('data-shizzi-plus-media-ready', '');

  const collator = new Intl.Collator('fr', { numeric: true, sensitivity: 'base' });

  function sortedCards(grid) {
    return Array.from(grid.children)
      .filter(card => card.matches('a.catalog-card'))
      .sort((a, b) => collator.compare(a.dataset.title || '', b.dataset.title || ''));
  }

  function localUrl(value, path) {
    if (!value) return null;
    try {
      const url = new URL(value, pageUrl);
      return url.origin === pageUrl.origin && url.pathname === path ? url : null;
    } catch {
      return null;
    }
  }

  function episodeUrl(link, library) {
    const url = localUrl(link.getAttribute('href'), playerPath);
    if (url) {
      // The fragment records which list the user opened. It stays in the WebView.
      url.hash = new URLSearchParams({ liste: library.pathname + library.search }).toString();
    }
    return url;
  }

  function sortCatalog() {
    const isSeries = pageUrl.pathname === libraryPath && pageUrl.searchParams.has('series');
    document.querySelectorAll('.folder-grid, .poster-grid').forEach(grid => {
      sortedCards(grid).forEach(card => {
        if (isSeries && card.classList.contains('poster')) {
          const url = episodeUrl(card, pageUrl);
          if (url) card.href = url.href;
        }
        grid.appendChild(card);
      });
    });
  }

  async function findNextEpisode(library, id) {
    const response = await fetch(library, { cache: 'no-store', redirect: 'error' });
    if (!response.ok) return null;

    // Read the current account's list without loading its thumbnails or scripts.
    const template = document.createElement('template');
    template.innerHTML = await response.text();
    const grid = template.content.querySelector('.poster-grid');
    if (!grid) return null;

    const cards = sortedCards(grid);
    const index = cards.findIndex(card =>
      localUrl(card.getAttribute('href'), playerPath)?.searchParams.get('id') === id,
    );
    const next = index >= 0 ? cards[index + 1] : null;
    if (!next) return null;

    const url = episodeUrl(next, library);
    return url ? { url, title: next.dataset.title } : null;
  }

  function offerEpisodeChoice(video, library, id) {
    const back = document.querySelector('a.back');
    if (back) {
      back.href = library.href;
      back.textContent = '← Liste des épisodes';
    }

    const dialog = document.createElement('dialog');
    dialog.setAttribute('aria-labelledby', 'shizzi-episode-finished');
    dialog.style.cssText = 'width:min(420px,calc(100% - 32px));padding:22px;' +
      'border:1px solid #334155;border-radius:18px;background:#101a2b;color:#f8fafc;';
    dialog.innerHTML = '<h2 id="shizzi-episode-finished" style="margin:0 0 16px">Épisode terminé</h2>' +
      '<div style="display:grid;gap:8px">' +
      '<a data-next hidden style="padding:12px;border-radius:10px;background:#2563eb;color:#fff"></a>' +
      '<a data-back style="padding:12px;color:#c4b5fd">Retour à la liste des épisodes</a></div>';
    const nextLink = dialog.querySelector('[data-next]');
    dialog.querySelector('[data-back]').href = library.href;
    document.body.appendChild(dialog);

    video.addEventListener('ended', async () => {
      if (document.fullscreenElement) {
        document.exitFullscreen().catch(() => {});
      } else if (video.webkitDisplayingFullscreen) {
        video.webkitExitFullscreen();
      }

      nextLink.hidden = true;
      if (!dialog.open) dialog.showModal();

      const next = await findNextEpisode(library, id).catch(() => null);
      if (next && dialog.open && video.ended) {
        nextLink.href = next.url.href;
        nextLink.textContent = next.title
          ? 'Lire l’épisode suivant · ' + next.title
          : 'Lire l’épisode suivant';
        nextLink.hidden = false;
      }
    });
  }

  async function rememberPosition(video, id) {
    if (!routerId) return;
    const response = await fetch('/status.json', { cache: 'no-store', redirect: 'error' });
    if (!response.ok) return;
    const status = await response.json();
    if (status.authenticated !== true || !status.accountNumber) return;

    const key = 'shizzi-plus-progress:' + JSON.stringify([routerId, status.accountNumber, id]);
    const storage = window.localStorage;
    const saved = Number(storage.getItem(key));
    let lastSavedPosition = saved;
    let previousInterval = -1;

    function restorePosition() {
      if (Number.isFinite(video.duration) && saved > video.currentTime && saved < video.duration) {
        video.currentTime = saved;
      }
    }

    function savePosition() {
      if (!Number.isFinite(video.duration)) return;
      const position = video.ended ? 0 : Math.floor(video.currentTime);
      if (position === lastSavedPosition) return;
      try {
        if (position > 0) {
          storage.setItem(key, String(position));
        } else {
          storage.removeItem(key);
        }
        lastSavedPosition = position;
      } catch {
        // Playback can continue when storage is unavailable.
      }
    }

    if (video.readyState >= 1) {
      restorePosition();
    } else {
      video.addEventListener('loadedmetadata', restorePosition, { once: true });
    }
    video.addEventListener('timeupdate', () => {
      const interval = Math.floor(video.currentTime / 5);
      if (interval !== previousInterval) {
        previousInterval = interval;
        savePosition();
      }
    });
    ['pause', 'seeked', 'ended'].forEach(event => video.addEventListener(event, savePosition));
    window.addEventListener('pagehide', savePosition);
  }

  if (pageUrl.pathname !== playerPath) {
    sortCatalog();
    return;
  }

  const video = document.querySelector('.player video');
  const id = pageUrl.searchParams.get('id');
  if (!video || !id) return;
  rememberPosition(video, id).catch(() => {});

  const source = new URLSearchParams(pageUrl.hash.slice(1)).get('liste');
  const library = localUrl(source, libraryPath);
  if (library?.searchParams.has('series')) offerEpisodeChoice(video, library, id);
})
