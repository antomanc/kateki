// An illustrative recipe, not an estimate from the image. One position scales both totals.
const grams = document.querySelector('#grams');
const portion = document.querySelector('#portion');
const weight = document.querySelector('#weight');
grams.disabled = false;
document.querySelector('#hint').hidden = false;
grams.addEventListener('input', () => {
  const g = grams.valueAsNumber;
  const kcal = Math.round(g * 1200 / 800);
  weight.textContent = g;
  portion.textContent = kcal + ' kcal';
  grams.setAttribute('aria-valuetext', g + ' grams, ' + kcal + ' kilocalories');
});

// On a phone the controls sit above the screen they change, not a long scroll beneath it.
// Without JavaScript the same text remains available as native disclosures.
const book = document.querySelector('#features');
const chapters = Array.from(book.querySelectorAll('[data-image]'));
const screenShot = document.querySelector('#screen');
const picker = document.createElement('div');
picker.className = 'picker';
picker.setAttribute('role', 'group');
picker.setAttribute('aria-label', 'App screenshots');
const caption = document.createElement('p');
caption.className = 'caption';
caption.setAttribute('aria-live', 'polite');

function show(chapter) {
  const prefix = 'screenshots/' + chapter.dataset.image;
  screenShot.parentNode.querySelector('source').srcset = prefix + '_sumi.png';
  screenShot.src = prefix + '_washi.png';
  screenShot.alt = chapter.dataset.alt;
  caption.textContent = chapter.querySelector('p').textContent;
  for (const [i, button] of Array.from(picker.children).entries()) {
    button.setAttribute('aria-pressed', String(chapter === chapters[i]));
  }
}

for (const chapter of chapters) {
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = chapter.dataset.tab;
  button.setAttribute('aria-controls', 'screen');
  button.addEventListener('click', () => {
    chapter.open = true;
    show(chapter);
  });
  picker.append(button);
  chapter.addEventListener('toggle', () => { if (chapter.open) show(chapter); });
}
book.prepend(picker);
book.append(caption);
show(chapters[0]);
book.classList.add('interactive');

// With JS off, unsupported CORS, or unavailable metadata, GitHub's latest stable release is the fallback.
// Do not contact a third party before the user explicitly asks for a download. Never open an arbitrary URL.
const apk = document.querySelector('#apk');
const statusText = document.querySelector('#download-status');
apk.addEventListener('click', async event => {
  if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  event.preventDefault();
  if (apk.hasAttribute('aria-busy')) return;
  apk.setAttribute('aria-busy', 'true');
  statusText.textContent = 'Checking the latest stable APK on GitHub…';
  try {
    const response = await fetch('https://api.github.com/repos/antomanc/kateki/releases/latest', {
      credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer', signal: AbortSignal.timeout(4500)
    });
    if (!response.ok) throw new Error();
    const {tag_name: tag, draft, prerelease, assets} = await response.json();
    if (draft !== false || prerelease !== false || !/^v[1-9]\d*\.\d+\.\d+$/.test(tag)) throw new Error();
    const name = 'kateki-' + tag.slice(1) + '.apk';
    const url = 'https://github.com/antomanc/kateki/releases/download/' + tag + '/' + name;
    const matches = assets.filter(asset => asset.name === name);
    if (matches.length !== 1 || matches[0].state !== 'uploaded' || matches[0].browser_download_url !== url ||
      !/^sha256:[a-f0-9]{64}$/.test(matches[0].digest) || !(matches[0].size > 0 && matches[0].size < 100663296)) throw new Error();
    statusText.textContent = 'Kateki ' + tag + ' · ' + (matches[0].size / 1e6).toFixed(1) + ' MB · GitHub';
    location.assign(url);
  } catch {
    statusText.textContent = 'Choose the APK under Assets on GitHub.';
    location.assign(apk.href);
  } finally {
    apk.removeAttribute('aria-busy');
  }
});
