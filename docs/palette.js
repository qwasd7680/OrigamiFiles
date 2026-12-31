(() => {
  const panel = document.querySelector('#palette');
  const root = document.documentElement;
  const system = matchMedia('(prefers-color-scheme: dark)');
  const defaults = { color: 0, style: 'vivid', mode: 'auto' };
  const state = { ...defaults };

  // ThemeSettings.kt preset order. Darker and lighter tones keep the controls legible.
  const seeds = [
    ['#f44847', '#ac202a', '#ffaaa1'],
    ['#007aff', '#0055ac', '#90caff'],
    ['#cb30e0', '#89249a', '#eaa8ff'],
    ['#ff2d55', '#b11143', '#ffabc5'],
    ['#ff8d28', '#914400', '#ffb878'],
    ['#ffcc00', '#765600', '#ffdb50'],
    ['#34c759', '#006c36', '#87e99d'],
    ['#8e8e93', '#515159', '#ccccd4']
  ];

  const { play, reduced, outline, contour, spring } = OrigamiMotion;
  const stamps = [outline(12,4), outline(6,7), outline(4,10,3), outline(1,0)];
  const stamp = spring([1,0,0,0], (...weights) => {
    contour(panel.querySelector('.pa-scan > svg path'), stamps, weights);
  });

  const paths = {
    search: 'M16 16l5 5 M18 10a8 8 0 1 1-16 0 8 8 0 1 1 16 0',
    edit: 'M3 21l1-5L17 3q1.5-1.5 3 0l1 1q1.5 1.5 0 3L8 20zM15 5l4 4',
    storage: 'M3 4h18v5H3z M3 15h18v5H3z M7 6.5h.1M7 17.5h.1',
    radar: 'M20.7 14a9 9 0 1 0-4.5 6M16.7 13a5 5 0 1 0-3.7 4M12 12l8 8',
    chart: 'M3 19v-3m5 3v-7m5 7V9m5 10V5',
    grid: 'M3 4h7v7H3zM14 4h7v7h-7zM3 15h7v6H3zM14 15h7v6h-7z',
    home: 'M3 11l9-8 9 8h-2v10h-5v-6h-4v6H5V11z',
    folder: 'M2 6q0-2 2-2h6l2 3h8q2 0 2 2v10q0 1-2 1H4q-2 0-2-2z',
    categories: 'M12 2l4 7H8zM3 14h7v7H3zM22 17.5a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
    settings: 'M10 3h4l1 2 2 1 2-.2 2 3-1.4 2v2L21 15l-2 3-2-.2-2 1-1 2h-4l-1-2-2-1-2 .2-2-3 1.4-2v-2L3 9l2-3 2 .2 2-1zM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
    image: 'M3 4h18v16H3zM3 18l5-5 3 3 4-5 6 7M8 9h.1',
    video: 'M2 5h20v15H2zM2 10h20M6 5l3 5m3-5 3 5m3-5 3 5',
    audio: 'M15 15V3l6 2v4l-6-2v10a5 4 0 1 1-1.5-3z',
    pdf: 'M6 3h8l4 4v14H6zM13 3v5h5M9 13h6m-6 4h4',
    check: 'M5 12l4.3 4.3L19 7',
    reset: 'M3 4v6h6M3 10a9 9 0 1 1 .8 6',
    auto: 'M3 4h18v13H3ZM12 17v3m-4 0h8',
    light: 'M16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.3 1.3m11.4 11.4L19 19M5 19l1.3-1.3M17.7 6.3L19 5',
    dark: 'M20.8 13A9 9 0 0 1 11 3.2 9 9 0 1 0 20.8 13z'
  };
  function icon(name) {
    const fill = name === 'home' || name === 'audio' ? 'currentColor' : 'none';
    return `<svg aria-hidden="true" viewBox="0 0 24 24" fill="${fill}" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"><path d="${paths[name]}"/></svg>`;
  }

  function render() {
    const en = root.lang.startsWith('en');
    const t = (zh, english) => en ? english : zh;
    const names = t(['品牌红','蓝色','紫色','粉色','橙色','黄色','绿色','灰色'],
      ['Origami Red','Blue','Purple','Pink','Orange','Yellow','Green','Gray']);
    const styles = { vivid: t('鲜明','Vivid'), tinted: t('沉浸','Tinted'), soft: t('柔和','Soft'), mono: t('单色','Mono') };
    const modes = { auto: t('跟随系统','Auto'), light: t('浅色','Light'), dark: t('深色','Dark') };
    const categories = t(['图片','视频','音频','PDF'], ['Images','Videos','Audio','PDF']);
    const nav = t(['首页','文件','分类','设置'], ['Home','Files','Categories','Settings']);
    const input = (key, value) => `<input type="radio" name="sample-${key}" value="${value}" ${String(state[key]) === value ? 'checked' : ''}>`;
    const group = (key, title, values) => `
      <div role="group" aria-label="${title}">
        <div class="pa-label">${title}</div>
        <div class="pa-segment" style="--tabs:${Object.keys(values).length}">
          ${Object.entries(values).map(([v, text]) => `
            <label>${input(key, v)}<span>${key === 'mode' ? icon(v) : ''}${text}</span></label>
          `).join('')}
        </div>
      </div>`;

    panel.setAttribute('aria-label', t('主题','Themes'));
    panel.querySelector('.editor').innerHTML = `
      <div class="pa-controls">
        <div class="pa-head">
          <strong>${t('外观设置','Appearance')}</strong>
          <button type="button">${icon('reset')}${t('恢复默认','Reset')}</button>
        </div>
        <div role="group" aria-label="${t('主题色','Theme color')}">
          <div class="pa-label">${t('主题色','Theme color')}<output></output></div>
          <div class="pa-colors">
            ${seeds.map(([seed], i) => `
              <label title="${names[i]}">
                ${input('color', String(i))}
                <span style="--swatch:${seed}">${icon('check')}</span>
                <span class="pa-sr">${names[i]}</span>
              </label>`).join('')}
          </div>
        </div>
        ${group('style', t('配色风格','Color style'), styles)}
        ${group('mode', t('明暗模式','Brightness'), modes)}
      </div>
      <div class="pa-canvas">
      <div class="pa-tablet" role="img">
        <div class="pa-dashboard" aria-hidden="true">
          <div class="pa-top">
            <div><strong>Origami Files</strong>${t('内部存储剩余 28.9 GB','28.9 GB free on internal storage')}</div>
            <span>${icon('search')}</span><span>${icon('edit')}</span>
          </div>
          <div class="pa-card pa-storage">
            <div class="pa-title">${icon('storage')}${t('内部存储','Internal Storage')}<span>● &nbsp;${t('健康','Healthy')}</span></div>
            <div class="pa-space"><b>190</b> GB ${t('已用','used')}</div>
            ${t('共 219 GB · 剩余 28.9 GB','219 GB total · 28.9 GB free')}
            <div class="pa-bar"><i></i><i></i><i></i><i></i></div>
            <div class="pa-legend">${[...categories.slice(0, 3), t('其他','Other')].map(x => `<span>${x}</span>`).join('')}</div>
            <div class="pa-scan"><svg viewBox="0 0 100 100" fill="currentColor"><path/></svg><span>${icon('radar')}</span></div>
          </div>
          <div class="pa-card">
            <div class="pa-title">${icon('chart')}${t('存储分析','Storage Analysis')}<span>${t('扫描','Scan')}</span></div>
            <div class="pa-insights">
              <span>${t('大文件','Large Files')}<b>24.8 <small>GB</small></b></span>
              <span>${t('可清理 / APK','Cleanable')}<b>5.2 <small>GB</small></b></span>
            </div>
          </div>
          <div class="pa-card">
            <div class="pa-title">${icon('grid')}${t('分类','Categories')}</div>
            <div class="pa-types">${['image','video','audio','pdf'].map((key,i) =>
              `<span>${icon(key)}${categories[i]}</span>`).join('')}</div>
          </div>
          <div class="pa-nav">${['home','folder','categories','settings'].map((key,i) =>
            `<span>${icon(key)}${nav[i]}</span>`).join('')}</div>
        </div>
      </div>
      </div>`;
    panel.querySelector('.pa-tablet').setAttribute('aria-label', t('Origami Files 首页配色预览','Origami Files home screen theme preview'));
    panel.querySelector('.pa-head button').onclick = () => {
      Object.assign(state, defaults);
      for (const key in state) panel.querySelector(`[name="sample-${key}"][value="${state[key]}"]`).checked = true;
      animateChange();
    };
    apply(true);
  }

  function apply(initial = false) {
    const [color, lightInk, darkInk] = seeds[state.color];
    const dark = state.mode === 'auto' ? root.dataset.theme === 'dark' || (!root.dataset.theme && system.matches) : state.mode === 'dark';
    panel.dataset.tone = dark ? 'dark' : 'light';
    panel.dataset.style = state.style;
    panel.style.setProperty('--pa-color', color);
    panel.style.setProperty('--pa-contrast', dark ? darkInk : lightInk);
    for (const group of panel.querySelectorAll('.pa-segment')) {
      const selected = [...group.children].findIndex(label => label.querySelector('input').checked);
      group.style.setProperty('--selected', selected);
    }
    stamp(['vivid','tinted','soft','mono'].map(name => Number(name === state.style)), initial === true);
    const current = panel.querySelector('.pa-colors input:checked').parentElement.title;
    panel.querySelector('output').textContent = current + ' · ' + color.toUpperCase();
    panel.querySelector('.pa-head button').disabled = Object.keys(defaults).every(key => defaults[key] === state[key]);
  }

  function animateChange() {
    apply();
    if (reduced.matches) return;
    const canvas = panel.querySelector('.pa-canvas');
    const seed = panel.querySelector('.pa-colors input:checked').getBoundingClientRect();
    const box = canvas.getBoundingClientRect();
    // Project the swatch onto the closest edge of the preview.
    const x = Math.min(box.width, seed.left + seed.width / 2 - box.left);
    const y = Math.min(box.height, seed.top + seed.height / 2 - box.top);
    canvas.querySelector('.wash')?.remove();
    const wash = document.createElement('div');
    wash.className = 'wash';
    canvas.append(wash);
    const center = ' at ' + x + 'px ' + y + 'px)';
    play(wash, {clipPath:['circle(0px' + center,'circle(150%' + center]}, 'slow');
    const fade = play(wash, {opacity:[1,0]}, 'dissolve', 145);
    if (fade) fade.finished.then(() => wash.remove(), () => wash.remove());
    else wash.remove();
    play(panel.querySelector('.pa-scan > svg'), {rotate:['-45deg','0deg']}, 'move');
    play(panel.querySelector('.pa-scan span'), {scale:[.67,1]}, 'fast');
  }

  panel.addEventListener('change', event => {
    const input = event.target;
    if (!input.matches('input[type=radio]')) return;
    const key = input.name.slice('sample-'.length);
    state[key] = key === 'color' ? Number(input.value) : input.value;
    animateChange();
  });
  new MutationObserver(apply).observe(root, { attributes: true, attributeFilter: ['data-theme'] });
  system.addEventListener('change', apply);
  window.addEventListener('languagechange', render);
  render();
})();
