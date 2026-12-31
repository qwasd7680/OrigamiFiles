(() => {
  const { reduced, play, spring, outline, contour } = OrigamiMotion;
  const home = document.querySelector('#home');
  const node = selector => home.querySelector(selector);
  const all = selector => [...home.querySelectorAll(selector)];
  const pin = node('.pin');
  const cover = node('.cover');
  const art = node('.art');
  const root = document.documentElement;
  const phone = node('.phone');
  const intro = node('.intro');
  const text = node('.player-copy');
  const steps = all('.steps button');
  const info = all('.moment');
  const alternate = node('.alternate');
  const replay = node('.replay');
  const screens = all('[data-screen]');
  const stops = ['home', 'player', 'lyrics', 'video'];
  const views = ['audio', 'player', 'lyrics', 'fullscreen'];
  const options = ['audio', 'album', 'audio', 'video'];
  const labels = [
    [],
    [['看专辑曲目', 'View album'], ['返回媒体库', 'Back to library']],
    [['看专辑封面', 'Show artwork'], ['返回逐字歌词', 'Show lyrics']],
    [['竖屏选集', 'Browse episodes'], ['横屏看剧', 'Watch in landscape']]
  ];
  let index = 0;
  let other = false;
  let sample = '';
  let stride = 0;
  let origin = 0;
  let occupied = false;

  const backdrop = node('.paper-shape path');
  const poses = [outline(6, 6, .45), outline(4, 11, 2.5), outline(12, 4), outline(5, 9, 1)];
  const sleeve = node('.sleeve');
  const record = node('.record');
  const pocket = node('.pocket');
  const back = node('.case');
  const ticket = node('.ticket');
  const flare = node('.flare');
  const mark = node('.fold-mark');
  const grooves = node('.grooves');
  const turn = node('.turn');
  const unit = x => Math.min(1, Math.max(0, x));
  const move = (x,y,r,s=1) => 'translate(' + x + '%, ' + y + '%) rotate(' + r + 'deg) scale(' + s + ')';
  const camera = node('.paper-shape');
  const glyphs = all('.word g g path');
  const wave = node('.sound-line path');
  const cue = node('.scroll-cue');
  const smooth = n => {const t = unit(n); return t * t * (3 - 2 * t);};
  // The record, folder and letters share a damped trajectory. Scroll supplies
  // a small amount of anticipation, and the selected chapter supplies the pose.
  let advance = 0;
  const place = spring([0,0,0,0,0], (library, music, movie, landscape, roll) => {
    const player = library + music + movie;
    const front = 1 - player;
    contour(backdrop, poses, [front, library, music, movie]);
    const cross = smooth((player - .18) / .81);
    const leave = smooth(player * 2.55);
    const progress = roll * front;
    art.style.setProperty('--rock', (roll * 4).toFixed(3));
    art.style.setProperty('--cross', (-50 * cross) + 'cqw');
    art.style.setProperty('--reveal', unit(player).toFixed(4));
    intro.style.opacity = 1 - leave;
    text.style.opacity = smooth((player - .67) * 3.3);
    intro.style.translate = -leave * 19 + '% 0';
    text.style.translate = (1 - cross) * 18 + '% 0';
    cue.style.opacity = unit(1 - roll * 2);
    // Alternate the fold origins by line, as if the letters were on the two
    // faces of the cover. Each stroke holds its final shape when motion stops.
    glyphs.forEach((glyph, i) => {
      const phase = i < 7 ? i : i - 6;
      const fold = smooth((player - (6 - phase) * .032) * 3.7);
      const lift = progress * (6 + 5 * Math.cos(i * 1.3 - progress * 3));
      glyph.style.transform = 'translateY(' + (-lift - fold * (28 + phase * 4)) + 'px) rotate(' + (fold * -18 + progress * (i % 2 ? 5 : -5)) + 'deg) scaleY(' + (1 - fold * .74) + ')';
    });
    wave.style.transform = 'scaleX(' + (1 - leave) + ') translateY(' + (-progress * 9) + 'px)';
    camera.style.transform = move(-5 * player, 0, -12 + 47 * library + 101 * music + 159 * movie + roll * 11, .98 - .24 * player + .06 * progress);
    const t = unit(player);
    sleeve.style.rotate = -8 * (1 - t) + 5 * progress + 'deg';
    back.style.transform = move(0, 9 * t, -5 * t, 1 - .51 * t);
    pocket.style.transform = move(0, 6 * t + 7 * progress, 4 * t - 5 * progress, 1 - .46 * t) + ' perspective(700px) rotateX(' + (86 * t + 17 * progress) + 'deg)';
    back.style.opacity = pocket.style.opacity = unit(1.34 - 1.82 * t);
    record.style.transform = move(17 * library - 42 * music, 24 * library + 28 * music - progress * 7, 153 * library + 395 * music + 488 * movie + 38 * roll, 1 - .26 * library - .2 * music - .5 * movie);
    record.style.opacity = unit(1 - 2 * movie);
    ticket.style.transform = move(-230 * library - 37 * music - 6 * movie + 10 * progress, -67 * library - 163 * music - 198 * movie, -38 * library - 28 * music, 1 - .16 * t);
    ticket.style.opacity = unit(1 - 2 * (music + movie));
    flare.style.transform = move(25 * library + 480 * music + 60 * movie, 10 * library - 32 * music - 45 * movie - 23 * progress, 105 * roll + 170 * library + 140 * music, 1 - .34 * t);
    mark.style.transform = move(-43 * library - 18 * music - 60 * movie, 98 * library + 543 * music + 10 * movie, 19 * library + 65 * music + 20 * roll);
    phone.style.transform = move(-3 * library + 15 * music, 42 * front, -17 * front - 5 * music + 90 * landscape,
      .4 * front + 1.09 * library + 1.06 * music + movie + .15 * landscape);
    // Below one 8-bit color step, the panel stays rasterized while stowed.
    // A fully transparent layer would incur a cold upload mid-transition.
    phone.style.opacity = Math.max(.002, unit(player * 2.4 - .28));
  }, 200);

  function introduce() {
    if (reduced.matches) return;
    glyphs.forEach((path,i) => {
      play(path, {translate:['0 38px','0 0'],scale:['.9 .48','1 1'], rotate:[(i % 2 ? -10 : 6)+'deg','0deg']}, 'move', i * 28);
      play(path, {opacity:[0,1]}, 'fade', i * 28);
    });
    play(wave, {strokeDashoffset:[1,0]}, 'move', 300);
    for (const [n, element] of all('.pitch,.cta,.meta').entries()) {
      play(element, {translate:['0 1.7rem','0 0']}, 'move', 180 + n * 60);
      play(element, {opacity:[0,1]}, 'fade', 180 + n * 60);
    }
    play(sleeve, [{translate:'0 13%',scale:.64},{}],'slow');
    play(record, {translate:['-8% 43%','0 0'],scale:[.58,1]},'slow',135);
    play(grooves, {rotate:['-190deg','0deg']},'slow',125);
    play(pocket, {transform:['perspective(800px) rotateX(68deg)','perspective(800px) rotateX(0deg)']},'move');
    play(camera, {scale:[.4,1],rotate:['-32deg','0deg']},'slow');
    for (const [n, part] of [ticket,flare,mark].entries()) {
      play(part, {scale:[0,1]}, 'fast', 280 + n * 55);
    }
  }
  // The accent is drawn as a travelling wave in the lettering's own coordinates.
  const flow = spring([0], phase => {
    const point = x => {
      const t = x / 176;
      return 162 + (18 - 5 * phase) * Math.cos(Math.PI * (4*t - phase));
    };
    let path = 'M321 ' + point(0);
    for (let x = 0; x < 176; x += 4) {
      path += 'Q' + (323+x) + ' ' + point(x+2).toFixed(2) + ' ' + (325+x) + ' ' + point(x+4).toFixed(2);
    }
    wave.setAttribute('d', path);
  });
  const pointer = spring([0,0], (x,y) => {
    art.style.setProperty('--dx', x.toFixed(3));
    art.style.setProperty('--dy', y.toFixed(3));
  });
  function pose(instant = false) {
    const wide = ['fullscreen','film'].includes(home.dataset.view);
    place([Number(index === 1), Number(index === 2), Number(index === 3), Number(wide), advance], instant);
  }
  cover.addEventListener('pointermove', event => {
    if (event.pointerType !== 'mouse' || reduced.matches) return;
    const box = art.getBoundingClientRect();
    const x = (event.clientX - box.left) / box.width - .5;
    const y = (event.clientY - box.top) / box.height - .5;
    if (index === 0) flow([Math.min(1, Math.max(-1,x+.51))]);
    pointer(Math.abs(x) > .5 || Math.abs(y) > .5 ? [0,0] : [x,y]);
  });
  cover.addEventListener('pointerleave', () => {pointer([0,0]); flow([0]);});

  // Only load the real screen recording when lyrics are in view.
  const lyrics = node('[data-screen="lyrics"] img');
  let recordDelay;
  function recording() {
    clearTimeout(recordDelay);
    const animate = index === 2 && !sample && !other && !reduced.matches && !document.hidden && occupied;
    if (!animate) {
      if (!lyrics.src.endsWith('lyrics-poster.webp')) lyrics.src = 'images/lyrics-poster.webp';
    } else if (!lyrics.src.endsWith('lyrics.gif')) {
      // The still is the exact first frame. Let the phone settle before decoding the loop.
      recordDelay = setTimeout(() => { lyrics.src = 'images/screenshots/lyrics.gif'; }, 400);
    }
  }
  document.addEventListener('visibilitychange', recording);
  new IntersectionObserver(entries => {
    occupied = entries[0].isIntersecting;
    home.classList.toggle('onstage',occupied);
    recording();
  }).observe(pin);

  function caption() {
    if (!index) return;
    replay.hidden = sample !== 'music';
    const localized = sample === 'film' ? ['看应用播放界面', 'See video controls'] : labels[index][Number(other)];
    alternate.querySelector('span').textContent = localized[document.documentElement.lang === 'en' ? 1 : 0];
    alternate.setAttribute('aria-pressed', String(other));
  }
  function screen(instant) {
    const id = other ? options[index] : sample || views[index];
    home.dataset.view = id;
    pose(instant);
    for (const view of screens) view.classList.toggle('current', view.dataset.screen === id);
    caption();
    recording();
  }

  function splitHeadings() {
    for (const item of info) {
      const h2 = item.querySelector('h2');
      const lines = h2.textContent.split('\n');
      if (lines.length < 2) continue;
      h2.setAttribute('aria-label', lines.join(root.lang === 'en' ? ' ' : ''));
      h2.replaceChildren(...lines.map(line => {
        const span = document.createElement('span');
        span.textContent = line;
        return span;
      }));
    }
  }
  function show(next, instant = false, demo = '') {
    if (next === index && !instant && !other && demo === sample) return;
    const old = index;
    const active = document.activeElement;
    const oldField = getComputedStyle(pin).backgroundColor;
    index = next;
    other = false;
    sample = demo;
    home.dataset.step = String(next);
    intro.inert = next !== 0;
    root.dataset.scene = String(next);
    sleeve.inert = next !== 0;
    node('.player-copy').inert = next === 0;
    steps.forEach((tab,i) => {
      tab.setAttribute('aria-pressed', String(next === i + 1));
      info[i].inert = next !== i + 1;
    });
    const selected = info[next - 1];
    if (next !== old && !instant) {
      const from = next > old ? '112%' : '-112%';
      if (selected) {
        const lag = old === 0 ? 120 : 0;
        const lines = selected.querySelectorAll('h2 span');
        lines.forEach((line,i) => {
          play(line, {translate:['0 ' + from, '0 0'],rotate:[(i ? 3 : -3)+'deg','0deg']}, 'move', lag + i * 45);
          play(line, {opacity:[0,1]},'fade',lag + i * 45);
        });
        play(selected.querySelector('p'), {opacity:[0,1]}, 'dissolve', lag + 70);
        play(steps[next - 1].querySelector('svg'), {scale:[.52,1],rotate:['-28deg','0deg']}, 'fast', lag);
      }
      if (!reduced.matches) {
        // A sheet peels back in the direction of travel to uncover the new color.
        turn.getAnimations().forEach(a => a.cancel());
        turn.style.backgroundColor = oldField;
        const edge = next > old ? 'polygon(0 0,0 0,-38% 100%,-38% 100%)' : 'polygon(138% 0,138% 0,100% 100%,100% 100%)';
        play(turn, {clipPath:['polygon(0 0,138% 0,100% 100%,-38% 100%)',edge]},'dissolve');
      }
    }
    if (active === node('.scroll-cue')) {
      steps[next - 1]?.focus({preventScroll: true});
    } else if (next === 0 && node('.player-copy').contains(active)) {
      node('.listen').focus({preventScroll: true});
    }
    screen(instant);
    window.dispatchEvent(new Event('origami:step'));
  }
  alternate.onclick = () => {
    // Swapping artwork and lyrics must not interrupt the playing excerpt.
    other = sample !== 'film' && !other;
    if (sample === 'film') sample = '';
    play(alternate.querySelector('svg'), {rotate: ['-180deg','0deg']}, 'fast');
    screen(false);
    if (index !== 2) window.dispatchEvent(new Event('origami:step'));
  };

  // No wheel or touch interception. A small gap between the forward and reverse
  // thresholds keeps a trackpad at the edge of two chapters from flickering.
  let scheduled = false;
  function follow() {
    scheduled = false;
    if (!stride) return;
    const distance = (scrollY - origin) / stride;
    const position = Math.min(3, Math.max(0, distance));
    const previous = advance;
    advance = .8 * Math.sin(Math.PI * position);
    let target = index;
    while (target < 3 && distance > target + .53) target++;
    while (target > 0 && distance < target - .53) target--;
    if (!index && target === 0) flow([advance * 1.25]);
    if (target !== index) show(target, distance > 4);
    else if (advance !== previous) pose(distance > 4);
  }
  function schedule() {
    if (!scheduled) {
      scheduled = true;
      requestAnimationFrame(follow);
    }
  }
  addEventListener('scroll', schedule, {passive: true});

  function measure() {
    const top = document.querySelector('header').offsetHeight;
    // Keep the illustration large, but don't let it push the controls off a short phone.
    const textHeight = cover.offsetHeight - art.offsetHeight;
    if (getComputedStyle(art).position === 'absolute') {
      const space = textHeight + 3 + 'px';
      if (cover.style.getPropertyValue('--space') !== space) cover.style.setProperty('--space',space);
      const gap = parseFloat(getComputedStyle(cover).getPropertyValue('--gap-above')) || 0;
      const from = intro.offsetTop + node('.word').offsetHeight + gap;
      const to = text.offsetTop;
      art.style.setProperty('--origin-y',from + 'px');
      art.style.setProperty('--travel-y',(to - from) + 'px');
    }
    else {
      cover.style.removeProperty('--space');
      art.style.removeProperty('--origin-y');
      art.style.removeProperty('--travel-y');
    }
    const fits = cover.offsetHeight <= innerHeight - top + 2;
    const live = fits && !reduced.matches;
    const previous = stride;
    const wasHere = previous
      ? scrollY >= origin - 1 && scrollY <= origin + previous * 3.25
      : index > 0 && Math.abs(scrollY - origin) < cover.offsetHeight / 2;
    home.classList.toggle('story', live);
    origin = home.offsetTop;
    stride = live ? node('#player').offsetTop : 0;
    if (wasHere && stride !== previous) {
      window.scrollTo({top: origin + stride * index, behavior: 'instant'});
    }
    schedule();
  }
  function go(i, instant = false, demo = '') {
    advance = 0;
    show(i, instant, demo);
    window.scrollTo({top: origin + i * stride, behavior: 'instant'});
  }
  function anchor() {
    const hash = location.hash.slice(1);
    if (hash === 'preview') return go(1, true);
    if (hash === 'explore' || hash === 'files') return document.getElementById('nas').scrollIntoView({behavior:'instant'});
    const i = stops.indexOf(hash);
    if (i >= 0) go(i, true);
  }
  steps.forEach((step,i) => {
    step.onclick = () => {
      go(i + 1);
      history.replaceState(null, '', '#' + stops[i+1]);
    };
    step.onkeydown = event => {
      const direction = {ArrowLeft: -1, ArrowRight: 1}[event.key];
      if (!direction) return;
      event.preventDefault();
      const next = steps[(i + direction + steps.length) % steps.length];
      next.focus({preventScroll: true});
      next.click();
    };
  });
  window.OrigamiTour = {
    preview(kind) {
      const i = kind === 'music' ? 2 : 3;
      if (i === 2 && index === 2 && other) {
        sample = kind;
        screen(false);
      } else go(i, false, kind);
      history.replaceState(null, '', '#' + stops[i]);
    }
  };
  for (const link of document.querySelectorAll('a[href="#player"], a[href="#home"], a[href="#lyrics"], a[href="#video"]')) {
    link.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      go(stops.indexOf(link.hash.slice(1)));
      history.replaceState(null, '', link.hash);
    });
  }
  reduced.addEventListener('change', () => {
    pointer([0,0], true);
    advance = 0;
    measure();
    screen(true);
  });
  addEventListener('languagechange', () => {splitHeadings(); caption(); measure();});
  addEventListener('hashchange', anchor);
  new ResizeObserver(measure).observe(cover);
  addEventListener('resize', measure);
  const beats = node('.beats');
  for (let i = 0; i < 41; i++) {
    const h = 5 + Math.pow(Math.sin(i * .74) * Math.cos(i * .4), 2) * 50;
    const part = document.createElementNS('http://www.w3.org/2000/svg','path');
    part.setAttribute('d', 'M' + (10 + i * 14.5) + ' ' + (84 - h) + 'v' + (h * 2));
    part.style.setProperty('--offset', -(i % 7) * 95 + 'ms');
    beats.append(part);
  }
  wave.setAttribute('pathLength','1');
  measure();
  show(0, true);
  anchor();
  if ((!location.hash || location.hash === '#home') && scrollY < 12) introduce();
})();
