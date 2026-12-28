(function (routerId, portalOrigin) {
  'use strict';

  const libraryPath = '/media/library';
  const playerPath = '/media/play';
  const pageUrl = new URL(location.href);
  if (pageUrl.origin !== portalOrigin ||
      (pageUrl.pathname !== '/media' && !pageUrl.pathname.startsWith('/media/')) ||
      document.documentElement.hasAttribute('data-shizzi-plus-media-ready')) {
    return;
  }
  document.documentElement.setAttribute('data-shizzi-plus-media-ready', '');

  const collator = new Intl.Collator('fr', { numeric: true, sensitivity: 'base' });

  function episodeInfo(title) {
    const name = title.normalize('NFKC').trim();
    const seasonCode = /^(.*?)(?:^|[\s._(\[–—-])s(\d{1,3})[\s._-]*e(?:p)?[\s._-]*(\d{1,4})(?!\d)/i.exec(name);
    const episodeLabel = /^(.*?)(?:^|[\s._(\[–—-])(?:[eé]pisodes?|[eé]ps?\.?)[\s._#–—-]*(\d{1,4})(?!\d)/i.exec(name) ||
      /^(.*?)第\s*(\d{1,4})\s*[集话話]/.exec(name);
    const leadingNumber = /^(\d{1,3})(?=$|[\s._):–—-])/.exec(name);
    if (!seasonCode && !episodeLabel && !leadingNumber) return null;

    const prefix = seasonCode ? seasonCode[1] : episodeLabel ? episodeLabel[1] : '';
    const group = prefix.toLowerCase().replace(/[\s._–—-]+/g, ' ').trim();
    return {
      group,
      season: seasonCode ? Number(seasonCode[2]) : 0,
      number: Number(seasonCode ? seasonCode[3] : episodeLabel ? episodeLabel[2] : leadingNumber[1]),
      explicit: Boolean(seasonCode || episodeLabel),
    };
  }

  function cardsInGrid(grid) {
    return Array.from(grid.children)
      .filter(link => link.matches('a.catalog-card'))
      .map(link => {
        const label = link.querySelector('strong');
        const title = link.dataset.title || (label ? label.textContent : link.textContent).trim();
        const player = localUrl(link.getAttribute('href'), playerPath);
        const badge = link.querySelector('.badge');
        return {
          link,
          title,
          id: player ? player.searchParams.get('id') : null,
          episode: player ? episodeInfo(title) : null,
          series: badge && badge.textContent.trim() === 'Série',
        };
      });
  }

  function sameNumberedSeries(a, b) {
    return a && b && a.group === b.group && a.season === b.season;
  }

  function isSeriesList(cards, library) {
    return Boolean(library.searchParams.get('series')) ||
      (library.searchParams.has('folder') && cards.length > 0 && cards.every(card => card.series));
  }

  function sortCards(cards, seriesList) {
    const first = cards.length ? cards[0].episode : null;
    const orderByEpisode = first && cards.every(card => card.episode &&
      (seriesList || sameNumberedSeries(card.episode, first)));
    return cards.sort((a, b) => {
      if (orderByEpisode) {
        const episodeOrder = a.episode.season - b.episode.season || a.episode.number - b.episode.number;
        if (episodeOrder) return episodeOrder;
      }
      return collator.compare(a.title, b.title);
    });
  }

  function localUrl(value, path) {
    if (!value) return null;
    try {
      const url = new URL(value, pageUrl);
      return url.origin === pageUrl.origin && url.pathname === path ? url : null;
    } catch (_) {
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
    document.querySelectorAll('.folder-grid, .poster-grid').forEach(grid => {
      const cards = cardsInGrid(grid);
      const seriesList = isSeriesList(cards, pageUrl);
      const numberedFolder = pageUrl.searchParams.has('folder') &&
        cards.filter(card => card.episode && !card.episode.group && !card.episode.season).length > 1;
      sortCards(cards, seriesList).forEach(card => {
        const isEpisode = card.episode && (card.episode.explicit || numberedFolder);
        if (pageUrl.pathname === libraryPath && card.id && (seriesList || isEpisode)) {
          const url = episodeUrl(card.link, pageUrl);
          if (url) card.link.href = url.href;
        }
        grid.appendChild(card.link);
      });
    });
  }

  async function findNextEpisode(library, id) {
    const response = await fetch(library, { cache: 'no-store', redirect: 'error' });
    if (!response.ok) return null;

    // Read the current account's list without loading its thumbnails or scripts.
    const template = document.createElement('template');
    template.innerHTML = await response.text();
    const grid = Array.from(template.content.querySelectorAll('.poster-grid'))
      .map(cardsInGrid).find(cards => cards.some(card => card.id === id));
    if (!grid) return null;

    const current = grid.find(card => card.id === id);
    const seriesList = isSeriesList(grid, library);
    const candidates = seriesList ? grid : grid.filter(card => sameNumberedSeries(card.episode, current.episode));
    const cards = sortCards(candidates, seriesList);
    const index = cards.indexOf(current);
    if (index < 0) return null;
    const next = cards.slice(index + 1).find(card => {
      if (!card.episode || !current.episode) return true;
      return card.episode.season !== current.episode.season ||
        card.episode.number !== current.episode.number;
    });
    if (!next) return null;
    if (next.episode && current.episode &&
        next.episode.season && current.episode.season &&
        next.episode.season !== current.episode.season) return null;

    const url = episodeUrl(next.link, library);
    return url ? { url, title: next.title } : null;
  }

  function offerEpisodeChoice(video, library, id) {
    const back = document.querySelector('a.back');
    if (back) {
      back.href = library.href;
      back.textContent = '← Liste des épisodes';
    }

    const dialog = document.createElement('dialog');
    dialog.hidden = true;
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

    async function onEnd() {
      try {
        if (document.fullscreenElement && document.exitFullscreen) {
          const exit = document.exitFullscreen();
          if (exit && exit.catch) exit.catch(() => {});
        } else if (video.webkitDisplayingFullscreen && video.webkitExitFullscreen) {
          video.webkitExitFullscreen();
        }
      } catch (_) {
        // The playback choices remain available if fullscreen has already closed.
      }

      nextLink.hidden = true;
      dialog.hidden = false;
      if (!dialog.hasAttribute('open')) {
        if (dialog.showModal) {
          dialog.showModal();
        } else {
          dialog.setAttribute('open', '');
        }
      }

      const next = await findNextEpisode(library, id).catch(() => null);
      if (next && dialog.hasAttribute('open') && video.ended) {
        nextLink.href = next.url.href;
        nextLink.textContent = next.title
          ? 'Lire l’épisode suivant · ' + next.title
          : 'Lire l’épisode suivant';
        nextLink.hidden = false;
      }
    }
    video.addEventListener('ended', onEnd);
    if (video.ended) onEnd();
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
      } catch (_) {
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

  function followVideoPlayback(video) {
    let port = null;
    function report() {
      // A video waiting for more data is still playing from the viewer's perspective.
      const active = video.isConnected && !video.paused && !video.ended && !video.error;
      if (port) port.postMessage(active ? 'playing' : 'idle');
    }
    window.addEventListener('message', event => {
      if (event.data !== 'shizzi-video-screen' || event.ports.length !== 1) return;
      if (port) port.close();
      port = event.ports[0];
      report(); // Autoplay can start before Android connects.
    });
    ['play', 'playing', 'waiting', 'stalled', 'pause', 'ended', 'emptied', 'error']
      .forEach(type => video.addEventListener(type, report));
    window.addEventListener('pagehide', () => { if (port) port.postMessage('idle'); });
    window.addEventListener('pageshow', report);
  }

  if (pageUrl.pathname !== playerPath) {
    sortCatalog();
    return;
  }

  const video = document.querySelector('.player video');
  if (video) followVideoPlayback(video);
  const id = pageUrl.searchParams.get('id');
  if (!video || !id) return;
  rememberPosition(video, id).catch(() => {});

  const source = new URLSearchParams(pageUrl.hash.slice(1)).get('liste');
  const selectedList = localUrl(source, libraryPath);
  const back = document.querySelector('a.back');
  const library = selectedList || localUrl(document.referrer, libraryPath) ||
    localUrl(back && back.getAttribute('href'), libraryPath);
  const title = document.querySelector('h1');
  const episode = title && episodeInfo(title.textContent);
  if (library && (selectedList || library.searchParams.get('series') || (episode && episode.explicit))) {
    offerEpisodeChoice(video, library, id);
  }
})
