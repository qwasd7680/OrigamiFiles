(() => {
  const home = document.getElementById('home');
  // One playback clock drives the excerpt and its 208 lyric frames.
  const song = home.querySelector('[data-screen="music"] video');
  const film = home.querySelector('[data-screen="film"] video');
  const filmTitle = document.querySelector('.media-file[data-demo="film"] strong');
  const panel = home.querySelector('.playback');
  const transport = panel.querySelector('.transport');
  const mute = panel.querySelector('.silence');
  const seek = panel.querySelector('#seek');
  const track = panel.querySelector('.seek-bar');
  const title = panel.querySelector('.sample-title');
  const elapsed = panel.querySelector('.elapsed');
  const albumTime = home.querySelector('.album-time');
  const albumPlayed = home.querySelector('.album-played');
  const albumHead = home.querySelector('.album-head');
  const message = panel.querySelector('.error');
  const tr = (zh, en) => document.documentElement.lang === 'en' ? en : zh;
  const current = () => home.dataset.step === '2' ? song : film;
  const isPreview = () => ['film','music'].includes(home.dataset.view);
  const time = seconds => '0:' + Math.floor(seconds).toString().padStart(2, '0');
  let request = 0;
  let frame = 0;

  function progress() {
    const media = current();
    const value = media.currentTime;
    const total = Number.isFinite(media.duration) ? media.duration : Number(media.dataset.seconds);
    if (Number(seek.max) !== total) seek.max = total;
    seek.value = value;
    track.style.setProperty('--through', (100 * value / total) + '%');
    const label = time(value) + ' / ' + time(total);
    if (label !== elapsed.textContent) {
      elapsed.textContent = label;
      seek.setAttribute('aria-valuetext', label);
      // The supplied lyric recording begins two minutes into the 4:49 track.
      if (media === song) {
        const width = (120 + value) / 289 * 370;
        albumTime.textContent = '2:' + time(value).slice(2);
        albumPlayed.setAttribute('width', width);
        albumHead.setAttribute('x', 31 + width - 2.5);
      }
    }
  }
  function paint() {
    cancelAnimationFrame(frame);
    progress();
    if (!current().paused && !OrigamiMotion.reduced.matches && !document.hidden) {
      frame = requestAnimationFrame(paint);
    }
  }

  function update() {
    const media = current();
    const playing = !media.paused;
    panel.hidden = Number(home.dataset.step) < 2;
    home.classList.toggle('is-playing', playing);
    panel.classList.toggle('muted', media.muted);
    seek.step = media === song ? '0.04' : '0.1';
    title.textContent = media === song ? 'more than words' : filmTitle.textContent;
    title.title = media === song ? '羊文学 · more than words' : title.textContent;
    transport.title = playing ? tr('暂停','Pause') : tr('播放示例','Play sample');
    mute.title = media.muted ? tr('取消静音','Unmute') : tr('静音','Mute');
    transport.setAttribute('aria-label', transport.title);
    mute.setAttribute('aria-label', mute.title);
    paint();
  }
  function stop() {
    request++;
    song.pause();
    film.pause();
    update();
  }

  // Sample media is local to Pages. Browsing the app tour never calls play().
  async function preview(kind, restart = false) {
    const wasButton = document.activeElement?.hasAttribute('data-demo');
    OrigamiTour.preview(kind);
    if (wasButton) transport.focus({preventScroll:true});
    const media = current();
    const token = ++request;
    message.textContent = '';
    if (restart || media.ended) media.currentTime = 0;
    try {
      await media.play();
    } catch (error) {
      if (token !== request || error.name === 'AbortError') return;
      message.textContent = tr('播放失败，请重试。','Playback failed. Please try again.');
      update();
    }
  }
  for (const button of document.querySelectorAll('[data-demo]')) {
    button.onclick = () => preview(button.dataset.demo, button.dataset.demo === 'music');
  }
  transport.onclick = () => {
    if (!current().paused) current().pause();
    else preview(current() === song ? 'music' : 'film');
  };
  home.querySelector('.replay').onclick = () => preview('music', true);
  mute.onclick = () => {
    const muted = !current().muted;
    song.muted = film.muted = muted;
    update();
  };
  seek.addEventListener('input', () => {
    const value = Number(seek.value);
    if (!isPreview()) OrigamiTour.preview(current() === song ? 'music' : 'film');
    const media = current();
    if (!media.readyState && media.networkState !== HTMLMediaElement.NETWORK_LOADING) media.load();
    media.currentTime = value;
    progress();
  });

  for (const media of [song,film]) {
    for (const name of ['play','pause','ended','loadedmetadata','volumechange']) media.addEventListener(name, update);
    media.addEventListener('timeupdate', () => {
      if (media === current() && (media.paused || OrigamiMotion.reduced.matches)) progress();
    });
  }

  addEventListener('origami:step', () => {
    stop();
    message.textContent = '';
  });
  addEventListener('languagechange', update);
  addEventListener('pagehide', stop);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) stop();
  });
  new IntersectionObserver(entries => {
    if (entries[0].intersectionRatio < .18) stop();
  }, {threshold:.18}).observe(home.querySelector('.pin'));
  update();
})();
