const assert = require('node:assert/strict');
const fs = require('node:fs');
const { chromium } = require('playwright');

const work = 'conso/src/main/';
const script = fs.readFileSync(work + 'assets/shizzi-media.js', 'utf8');
const kotlin = fs.readFileSync(work + 'java/dev/shizzi/conso/LocalMediaWebSupport.kt', 'utf8');
const fullscreen = kotlin.split('"""')[1];
const clip = fs.readFileSync(process.argv[2]);
const site = 'https://192.0.2.1';
const library = '/media/library?kind=series&series=drame&season=season-1';
const pin = 'test-router';
const episode = (no) => 'play?id=ep' + no;
const card = (title, href, type) =>
  '<a class="catalog-card ' + type + '" data-title="' + title + '" href="' + href + '">' + title + '</a>';
const grid = (type, cards) => '<div class="' + type + '-grid">' + cards.join('') + '</div>';
const html = body => '<!doctype html><html lang="fr"><head><title>Shizzi Media</title></head>' +
  '<body><input type="search" id="media-search">' + body + '</body></html>';
const progressKey = (account, id) => 'shizzi-plus-progress:' + JSON.stringify([pin, account, id]);

(async () => {
  const browser = await chromium.launch({
    args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required'],
  });
  try {
    const page = await browser.newPage();
    const errors = [];
    const requests = [];
    let currentAccount = 'A';
    let failLibrary = false;
    page.on('pageerror', error => errors.push(error.message));
    await page.addInitScript({
      content: 'window.addEventListener("load", () => {\n' + fullscreen + '\n' +
        script + '(' + JSON.stringify(pin) + ');\n});',
    });
    await page.route('**/*', async route => {
      const request = route.request();
      const url = new URL(request.url());
      assert.equal(url.origin, site);
      requests.push(url.pathname + url.search);
      const sendHtml = (body, status = 200) => route.fulfill({ status, contentType: 'text/html; charset=utf-8', body: html(body) });
      if (url.pathname === '/media/') {
        return sendHtml(grid('folder', [
          card('Série 10', library, 'folder-card'),
          card('Série 2', library, 'folder-card'),
          card('Émissions', library, 'folder-card'),
          card('Documentaires', library, 'folder-card'),
        ]));
      }
      if (url.pathname === '/media/library') {
        if (failLibrary) return sendHtml('Service indisponible', 503);
        const numbers = url.searchParams.has('series') ? [101, 10, 1, 2, 99] : [7, 4];
        return sendHtml(grid('poster', numbers.map(i => card('Épisode ' + i, episode(i), 'poster'))));
      }
      if (url.pathname === '/media/play') {
        return sendHtml('<a class="back" href="library?folder=drame">← Drame</a>' +
          '<div class="player"><video controls autoplay playsinline preload="metadata" src="stream"></video></div>');
      }
      if (url.pathname === '/media/stream') {
        const range = request.headers().range?.match(/^bytes=(\d+)-(\d*)$/);
        if (range) {
          const start = Number(range[1]);
          const end = Math.min(range[2] ? Number(range[2]) : clip.length - 1, clip.length - 1);
          return route.fulfill({
            status: 206,
            contentType: 'video/webm',
            headers: {
              'accept-ranges': 'bytes',
              'content-range': 'bytes ' + start + '-' + end + '/' + clip.length,
            },
            body: clip.subarray(start, end + 1),
          });
        }
        return route.fulfill({ status: 200, contentType: 'video/webm', body: clip });
      }
      if (url.pathname === '/status.json') {
        return route.fulfill({ json: { authenticated: true, authorized: false, accountNumber: currentAccount } });
      }
      return route.fulfill({ status: 404 });
    });

    const dialog = page.getByRole('dialog', { name: 'Épisode terminé' });
    const video = page.locator('video');
    const next = page.getByRole('link', { name: /Lire l’épisode suivant/ });
    const back = page.getByRole('link', { name: 'Retour à la liste des épisodes' });
    async function endEpisode() {
      await page.waitForFunction(() => Number.isFinite(document.querySelector('video').duration));
      await video.evaluate(el => {
        el.currentTime = el.duration - 0.12;
        return el.play();
      });
      await dialog.waitFor();
    }

    await page.goto(site + '/media/');
    assert.deepEqual(await page.locator('.folder-grid a').allTextContents(), ['Documentaires', 'Émissions', 'Série 2', 'Série 10']);
    await page.goto(site + library);
    assert.deepEqual(await page.locator('.poster-grid a').allTextContents(),
      ['Épisode 1', 'Épisode 2', 'Épisode 10', 'Épisode 99', 'Épisode 101']);
    await page.getByRole('link', { name: 'Épisode 2', exact: true }).click();
    await page.getByRole('button', { name: 'Plein écran' }).click();
    await page.waitForFunction(() => Boolean(document.fullscreenElement));
    await endEpisode();
    await page.waitForFunction(() => !document.fullscreenElement);
    await next.waitFor();
    assert.match(await next.textContent(), /Épisode 10$/);
    assert.equal(new URL(page.url()).searchParams.get('id'), 'ep2');
    assert.ok(!requests.some(request => request === '/media/play?id=ep10'));
    await next.click();
    assert.equal(new URL(page.url()).searchParams.get('id'), 'ep10');
    await endEpisode();
    await next.waitFor();
    assert.match(await next.textContent(), /Épisode 99$/);
    await back.click();
    assert.equal(page.url(), site + library);

    await page.getByRole('link', { name: 'Épisode 101', exact: true }).click();
    const finalLookup = page.waitForResponse(response => response.url() === site + library);
    await endEpisode();
    await finalLookup;
    assert.equal(await next.count(), 0);
    await back.click();
    assert.equal(page.url(), site + library);

    await page.getByRole('link', { name: 'Épisode 2', exact: true }).click();
    failLibrary = true;
    const offlineLookup = page.waitForResponse(response => response.status() === 503);
    await endEpisode();
    await offlineLookup;
    assert.equal(await next.count(), 0);
    failLibrary = false;
    await back.click();

    let statusReceived = page.waitForResponse(response => response.url() === site + '/status.json');
    await page.getByRole('link', { name: 'Épisode 1', exact: true }).click();
    await statusReceived;
    await page.waitForFunction(() => document.querySelector('video').readyState >= 1);
    await video.evaluate(el => {
      el.pause();
      el.currentTime = 6.4;
    });
    await page.waitForFunction(key => localStorage.getItem(key) === '6', progressKey('A', 'ep1'));
    await page.reload();
    await page.waitForFunction(() => document.querySelector('video').currentTime >= 6);
    currentAccount = 'B';
    statusReceived = page.waitForResponse(response => response.url() === site + '/status.json');
    await page.reload();
    await statusReceived;
    await page.waitForFunction(() => document.querySelector('video').readyState >= 1);
    assert.ok(await video.evaluate(el => el.currentTime < 2));
    currentAccount = 'A';
    await page.reload();
    await page.waitForFunction(() => document.querySelector('video').currentTime >= 6);
    await endEpisode();
    await page.waitForFunction(key => localStorage.getItem(key) === null, progressKey('A', 'ep1'));

    await page.goto(site + '/media/library?kind=films');
    assert.deepEqual(await page.locator('.poster-grid a').allTextContents(), ['Épisode 4', 'Épisode 7']);
    assert.match(await page.locator('.poster-grid a').first().getAttribute('href'), /^play\?id=ep4$/);
    assert.deepEqual(errors, []);
    console.log('Passed in Chromium: natural order and accents; fullscreen; next episode by choice; last episode; lookup failure; per-account resume and reset; film list.');
  } finally {
    await browser.close();
  }
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
