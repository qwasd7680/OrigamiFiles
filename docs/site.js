(() => {
const $ = selector => document.querySelector(selector);
const all = selector => [...document.querySelectorAll(selector)];
const root = document.documentElement;
const theme = $('#theme');
const home = $('#home');
const {play, outline, contour} = OrigamiMotion;
const nav = $('#nav');
const toggle = $('#toggle');
const links = all('#nav a');
const sections = links.map(link => $(link.hash));
const en = () => root.lang === 'en';
const tr = (zh, english) => en() ? english : zh;

function describeControls() {
  const dark = root.dataset.theme === 'dark';
  theme.title = dark ? tr('切换浅色模式', 'Use light mode') : tr('切换深色模式', 'Use dark mode');
  theme.setAttribute('aria-label', theme.title);
  $('meta[name="theme-color"]').content = getComputedStyle(root).getPropertyValue('--page').trim();
}
theme.onclick = () => {
  root.dataset.theme = root.dataset.theme === 'dark' ? 'light' : 'dark';
  try { localStorage.setItem('theme', root.dataset.theme); } catch {}
  describeControls();
  play(theme.querySelector(root.dataset.theme === 'dark' ? '.dark' : '.light'),
    {rotate: ['-90deg','0deg'], scale: [.4,1]}, 'fast');
};
function setMenu(open) {
  nav.classList.toggle('expanded', open);
  toggle.setAttribute('aria-expanded', String(open));
  $('#toggle use').setAttribute('href', 'images/icons.svg#' + (open ? 'close' : 'menu'));
  if (open) {
    play(nav, {translate: ['0 -1rem','0 0']});
    play(nav, {opacity: [0,1]}, 'fade');
  }
}
toggle.onclick = () => {
  setMenu(!nav.classList.contains('expanded'));
  if (nav.classList.contains('expanded')) links[0].focus();
};
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && nav.classList.contains('expanded')) {
    setMenu(false);
    toggle.focus();
  }
});
document.addEventListener('click', event => {
  if (nav.classList.contains('expanded') && !toggle.contains(event.target)) setMenu(false);
});
document.addEventListener('focusin', event => {
  if (nav.classList.contains('expanded') && !event.target.closest('header')) setMenu(false);
});
let previousSection;
function highlightSection() {
  const offset = $('header').offsetHeight + Math.min(innerHeight * .25, 200);
  let current = Number(home.dataset.step) - 2;
  for (let i = 2; i < sections.length; i++) {
    if (sections[i].getBoundingClientRect().top <= offset) current = i;
  }
  if (innerHeight + scrollY >= root.scrollHeight - 3) current = links.length - 1;
  const header = $('header');
  header.classList.toggle('scrolled', scrollY > 4);
  header.classList.toggle('floating', home.getBoundingClientRect().bottom < offset);
  if (current === previousSection) return;
  previousSection = current;
  links.forEach((link, i) => {
    if (i === current) link.setAttribute('aria-current', 'location');
    else link.removeAttribute('aria-current');
  });
}
addEventListener('origami:step', highlightSection);
addEventListener('scroll', highlightSection, { passive: true });
new ResizeObserver(highlightSection).observe(document.body);

// Both editions follow one architecture selector, so their actual sizes stay comparable.
let release = window.OrigamiReleases.fallback;
const picker = $('.abi');
const trigger = $('#abi-trigger');
const list = $('#abi-list');
const choices = all('#abi-list [role="option"]');
let selected = choices[0];
let active;
let prefix = '';
let lastKey = 0;
const cards = all('.edition');
function describeArchitecture() {
  $('#abi-value').textContent = selected.dataset.abi + ' · ' + selected.querySelector('small').textContent;
}
function updatePackages() {
  describeArchitecture();
  for (const choice of choices) choice.setAttribute('aria-selected', String(choice === selected));
  for (const card of cards) {
    const asset = release.assets.find(a => a.edition === card.dataset.edition && a.abi === selected.dataset.abi);
    const link = card.querySelector('.package');
    link.href = asset ? asset.url : release.url;
    link.querySelector('small').textContent = asset ? (asset.size / 1e6).toFixed(1) + ' MB' : 'GitHub ↗';
    card.hidden = !release.assets.some(a => a.edition === card.dataset.edition);
  }
}
const enabled = choice => choice.getAttribute('aria-disabled') !== 'true';
const viewport = window.visualViewport;
const menuResize = new ResizeObserver(positionList);
function closeList() {
  if (list.hidden) return;
  list.getAnimations().forEach(run => run.cancel());
  list.hidden = true;
  trigger.setAttribute('aria-expanded', 'false');
  trigger.removeAttribute('aria-activedescendant');
  active?.classList.remove('focused');
  removeEventListener('resize', positionList);
  removeEventListener('scroll', positionList);
  viewport?.removeEventListener('resize', positionList);
  viewport?.removeEventListener('scroll', positionList);
  menuResize.disconnect();
}
function positionList() {
  if (list.hidden) return;
  const box = trigger.getBoundingClientRect();
  const start = viewport?.offsetTop ?? 0;
  const top = Math.max(start, $('header').getBoundingClientRect().bottom);
  const bottom = start + (viewport?.height ?? innerHeight);
  if (box.bottom <= top || box.top >= bottom) return closeList();
  // Leave 8px by the button and 8px by the viewport edge. CSS anchors the
  // menu to the picker even while the mobile toolbar or the page is moving.
  const below = bottom - box.bottom - 16;
  const above = box.top - top - 16;
  const up = below < list.scrollHeight && above > below;
  list.classList.toggle('above', up);
  list.style.maxHeight = Math.max(0, up ? above : below) + 'px';
}
function highlight(choice, keyboard = true) {
  active?.classList.remove('focused');
  active = choice;
  active.classList.toggle('focused', keyboard);
  trigger.setAttribute('aria-activedescendant', active.id);
  // Scroll inside the popup only, leaving the underlying chapter in place.
  const y = active.offsetTop;
  const end = y + active.offsetHeight;
  if (y < list.scrollTop + 6) list.scrollTop = y - 6;
  else if (end > list.scrollTop + list.clientHeight - 6) list.scrollTop = end - list.clientHeight + 6;
}
function openList(keyboard) {
  prefix = '';
  trigger.focus({preventScroll:true});
  trigger.setAttribute('aria-expanded', 'true');
  list.hidden = false;
  positionList();
  if (list.hidden) return;
  highlight(selected, keyboard);
  addEventListener('resize', positionList);
  addEventListener('scroll', positionList, {passive:true});
  viewport?.addEventListener('resize', positionList);
  viewport?.addEventListener('scroll', positionList, {passive:true});
  menuResize.observe(trigger);
  menuResize.observe($('header'));
  menuResize.observe(document.body);
  play(list, {scale:['.91 .8', '1 1']}, 'move');
  play(list, {opacity:[0,1]}, 'fade');
  play(selected.querySelector('.icon'), {scale:[.5,1]}, 'fast', 50);
}
function choose(choice) {
  if (!enabled(choice)) return;
  closeList();
  if (choice === selected) return;
  selected = choice;
  updatePackages();
  play($('#abi-value'), {translate:['0 .48rem','0 0']}, 'fast');
  cards.forEach((card,i) => play(card.querySelector('small'), {translate: ['0 .7rem','0 0']}, 'fast', i * 45));
}
// The button already emits a click for Space and Enter. Using that one event
// avoids toggling twice when a touch selection is followed by a key press.
trigger.onclick = event => {
  const keyboard = event.detail === 0;
  if (list.hidden) openList(keyboard);
  else if (keyboard) choose(active);
  else closeList();
};
// WebKit can blur a focused button on mousedown, closing the list before
// the same tap's click handler runs. Keep focus until that click is handled.
picker.onmousedown = event => {
  if (!list.hidden && event.button === 0) event.preventDefault();
};
list.onclick = event => {
  const choice = event.target.closest('[role="option"]');
  if (choice) choose(choice);
};
document.addEventListener('pointerdown', event => {
  if (!list.hidden && !picker.contains(event.target)) closeList();
});
trigger.onblur = closeList;
trigger.onkeydown = event => {
  const key = event.key;
  if (key === 'Tab') {
    if (!list.hidden) choose(active);
    return;
  }
  if (key === 'Escape') return closeList();
  if (event.ctrlKey || event.metaKey || event.altKey) return;
  if (key === 'Enter' || key === ' ') {
    if (event.repeat) event.preventDefault();
    return;
  }
  const direction = {ArrowDown:1, ArrowUp:-1}[key];
  if (!direction && key !== 'Home' && key !== 'End' && key.length !== 1) return;
  event.preventDefault();
  const closed = list.hidden;
  if (closed) openList(true);
  const available = choices.filter(enabled);
  if (direction) {
    if (!closed) highlight(available[available.indexOf(active) + direction] || active);
  } else if (key === 'Home' || key === 'End') {
    highlight(available[key === 'Home' ? 0 : available.length - 1]);
  } else {
    prefix = (event.timeStamp - lastKey < 600 ? prefix : '') + key.toLowerCase();
    lastKey = event.timeStamp;
    const match = available.find(choice => choice.dataset.abi.startsWith(prefix));
    if (match) highlight(match);
  }
};

function setRelease(data) {
  release = data;
  for (const el of all('[data-version]')) el.textContent = data.tag;
  for (const el of all('[data-android]')) el.textContent = data.minAndroid ? 'Android ' + data.minAndroid + '+' : 'Android';
  $('.version').href = data.url;
  $('#checksums').hidden = !data.checksums;
  if (data.checksums) $('#checksums').href = data.checksums;
  window.dispatchEvent(new CustomEvent('origami:release', { detail: data }));
  for (const choice of choices) {
    choice.setAttribute('aria-disabled', String(!data.assets.some(a => a.abi === choice.dataset.abi)));
  }
  if (!enabled(selected)) selected = choices.find(enabled);
  if (!list.hidden && !enabled(active)) highlight(selected);
  updatePackages();
  picker.hidden = false;
}

const translations = all('[data-en]').map(el => [el, [...el.childNodes].map(node =>
  node.nodeName === 'BR' ? '\n' : node.textContent).join(''), el.dataset.en]);
const labels = all('[data-label]').map(el => [el, el.getAttribute('aria-label'), el.dataset.label]);
const title = document.title;
const language = $('#language');
function translate(lang) {
  root.lang = lang === 'en' ? 'en' : 'zh-CN';
  document.title = tr(title, 'Origami Files · Play music and video from your NAS on Android');
  for (const [el, zh, english] of translations) el.textContent = tr(zh, english);
  for (const [el, zh, english] of labels) el.setAttribute('aria-label', tr(zh, english));
  language.textContent = tr('EN','中');
  language.title = tr('English','简体中文');
  language.setAttribute('aria-label', language.title);
  describeArchitecture();
  describeControls();
  window.dispatchEvent(new Event('languagechange'));
}
language.onclick = () => {
  translate(en() ? 'zh-CN' : 'en');
  const url = new URL(location.href);
  if (en()) url.searchParams.set('lang', 'en');
  else url.searchParams.delete('lang');
  window.history.replaceState(null, '', url);
};
setRelease(release);
translate(new URLSearchParams(location.search).get('lang'));
highlightSection();
const badges = [outline(8,5,.5),outline(5,10)];
all('.stamp > path').forEach((path,i) => contour(path, [badges[i]], [1]));
// These animations start only on the first visit. With no JS the content is already visible.
const arrival = new IntersectionObserver(entries => {
  for (const entry of entries) {
    if (!entry.isIntersecting) continue;
    const item = entry.target;
    arrival.unobserve(item);
    if (entry.boundingClientRect.top < 0) continue;
    play(item, {translate:['0 2.6rem','0 0']}, 'slow');
    play(item, {opacity:[.28,1]}, 'dissolve');
    if (item.matches('.library-demo')) {
      play($('.share'), {rotate:['-6deg','0deg'],scale:[.88,1]}, 'slow');
      all('.media-file').forEach((row, i) => play(row, {translate:['1.8rem 0','0 0']}, 'move', i * 55));
    }
    if (item.matches('.edition')) {
      play(item.querySelector('.stamp'),{scale:[.44,1],rotate:['-88deg','-10deg']},'slow',50);
    }
    if (item.matches('.pa-canvas')) {
      play($('.pa-tablet'), {scale:[.76,1],rotate:['-9deg','0deg']}, 'slow');
    }
    if (item.matches('.pa-controls')) {
      all('.pa-colors input + span').forEach((swatch, i) => play(swatch, {scale:[.4,1]}, 'fast', i * 38));
    }
  }
}, {threshold:.12});
all('.instructions, .library-demo, .palette-title, .pa-canvas, .pa-controls, .edition, .history-top, #history-list, .answers').forEach(node => arrival.observe(node));
window.OrigamiReleases.latest().then(data => {
  if (data !== release) setRelease(data);
});
})();
