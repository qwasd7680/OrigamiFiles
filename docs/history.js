(() => {
  const section = document.getElementById('history');
  const releases = 'https://github.com/qwasd7680/OrigamiFiles/releases';
  // Release tag, publication date (UTC), then bilingual highlights from GitHub Releases.
  const versions = [
    ['v1.5.3', '2027-01-01',
      ['快速共享与分卷解压',
        '用蓝牙发现设备，通过同一 WLAN 或 WLAN 直连加密传输文件，短暂断线后可尝试续传。',
        '普通解压取消 2 GiB 固定上限，支持 RAR 分卷。Full 新增边解压边删除。远程下载后可从底部浮窗直接打开本地文件。',
        '改进 DOCX 字体、换行和分页。支持预览 IPA 签名、证书和描述文件。设置中可分类清理缓存。'],
      ['Quick Share and multi-volume archives',
        'Discover devices over Bluetooth and transfer files over a shared Wi-Fi network or Wi-Fi Direct. Transfers are encrypted and can resume after brief interruptions.',
        'Extract RAR volumes and archives larger than 2 GiB. Full can free space as it extracts. Open local copies from the download panel.',
        'Improved DOCX typography, line breaks and pagination. Inspect IPA signatures, certificates and provisioning profiles. Clear selected caches from Settings.']],
    ['v1.5.2', '2026-12-31',
      ['字体预览与分包安装',
        '直接试写 TTF、OTF、TTC、OTC、WOFF 和 WOFF2，切换字体集中的字体，在字符表查找和复制字形。',
        '支持 APKS、XAPK 和未加密的 APKM。安装成功后自动解压 OBB，写入失败可单独重试。',
        '可在「设置 → 文件与权限」选择系统安装器、Shizuku / Sui、Dhizuku 或 Root。'],
      ['Font preview and split APK installation',
        'Try TTF, OTF, TTC, OTC, WOFF and WOFF2 fonts. Compare faces in a collection, then search and copy characters.',
        'Install APKS, XAPK and unencrypted APKM files. OBB files are extracted after installation and can be retried separately.',
        'Choose the system installer, Shizuku / Sui, Dhizuku or Root under Settings → Files & permissions.']],
    ['v1.5.1', '2026-12-31',
      ['Lite 与 Full',
        '两个版本都能管理文件、听歌和看剧。Full 另含 APK 工具箱和设备端自动逐字打轴。两个版本均需 Android 9 或更高版本。',
        '输入路径即可打开文件或文件夹。EPUB 支持离线阅读和自动续读，PDF 可以切换翻页方向。',
        'WebDAV 默认使用 HTTPS。使用账号登录时，请检查服务器的 HTTPS 设置和端口。'],
      ['Lite and Full',
        'Both editions manage files and play music and video. Full adds the APK toolkit and on-device lyric timing. Both require Android 9 or later.',
        'Type a path to open a file or folder. Read EPUB books offline, resume where you left off and choose a page direction for PDFs.',
        'WebDAV now defaults to HTTPS. Check the HTTPS setting and port if you sign in with an account.']],
    ['v1.5.0', '2026-12-26',
      ['逐字打轴与跨设备传输',
        '兼容的 64 位设备可下载模型，为已有歌词自动匹配逐字时间。支持普通话、粤语、日语和英语。',
        '可一次上传多个文件，也能在手机与服务器之间、两台服务器之间复制或移动整个文件夹。'],
      ['Lyric timing and file transfers',
        'On compatible 64-bit devices, download a model to align existing lyrics to vocals in Mandarin, Cantonese, Japanese or English.',
        'Upload multiple files at once. Copy or move entire folders between your phone and a server, or between two servers.']],
    ['v1.4.4', '2026-12-25',
      ['滑动快进与后台更新',
        '竖屏和全屏播放时，左右滑动就能预览并跳到想看的位置。',
        '应用更新可以在后台下载，锁屏后也能继续。修复了 APK 预览误报「未安装」的问题。'],
      ['Swipe to seek and update in the background',
        'Swipe horizontally in portrait or full screen to preview a target time, then release to jump there.',
        'Updates keep downloading when the screen locks. APK previews now recognize installed apps more reliably.']],
    ['v1.4.3', '2026-12-25',
      ['播放与远程连接修复',
        '画中画保留原始宽高比。切换网络时重新建立远程连接，修正 WebDAV 路径中特殊字符的处理。'],
      ['Playback and connection fixes',
        'Picture-in-picture preserves the video’s aspect ratio. Remote connections reset when you switch networks, and WebDAV handles special characters in paths correctly.']],
    ['v1.4.2', '2026-12-24',
      ['在线歌词与对唱',
        '新增 LrcShare 歌词来源。对唱时，两行重叠的歌词可以同时逐字点亮。'],
      ['Lyrics and duets',
        'Search LrcShare for lyrics. Overlapping lines in duets can now light up at the same time.']],
    ['v1.4.1', '2026-12-24',
      ['歌词同步修复',
        '修复蓝牙播放时逐字高亮偶尔回跳、闪烁的问题，让英文单词的多个音节连续点亮。'],
      ['Lyric synchronization',
        'Fixed occasional flickering over Bluetooth and smoothed the transition between syllables in English lyrics.']],
    ['v1.4.0', '2026-12-23',
      ['影视海报墙与 APK 工具箱',
        '播放器可以自动匹配影视海报和分集资料，也能读取本地 NFO 文件。新增 APK 分析、签名和优化工具。'],
      ['Movie posters and APK tools',
        'The player looks up artwork and episode details or reads local NFO files. New tools analyze, sign and optimize APKs.']],
    ['v1.3.1', '2026-12-22',
      ['离线阅读 Markdown',
        '随时在 Markdown 预览和源码编辑之间切换。日文歌词的罗马音可以逐字对齐，应用启动时可自动检查更新。'],
      ['Offline Markdown',
        'Switch between a Markdown preview and its source editor. Align romanization to Japanese lyrics and check for updates on startup.']],
    ['v1.3.0', '2026-12-22',
      ['逐字歌词与在线匹配',
        '自动匹配在线歌词，长音随演唱浮起。改进 SMB 播放缓存，减少切歌和点按歌词跳转时的等待。'],
      ['Synced lyrics and online matching',
        'Find lyrics online and watch sustained notes rise. Improved SMB caching reduces the wait when skipping tracks or jumping to a line.']],
    ['v1.2.0', '2026-12-21',
      ['Origami Player',
        '在设置里切换到播放器模式，把手机和服务器上的媒体文件夹加入同一个媒体库。支持歌单、后台播放和迷你播放条。'],
      ['Origami Player',
        'Switch to player mode in Settings and build one library from local and remote folders. Create playlists and control background audio from the mini player.']],
    ['v1.1.2', '2026-12-21',
      ['视频手势',
        '双击画面两侧快进或后退 10 秒，上下滑动调整亮度和音量，双指缩放查看细节。'],
      ['Video gestures',
        'Double-tap either side to skip 10 seconds, swipe vertically for brightness and volume, or pinch to zoom.']],
    ['v1.1.1', '2026-12-21',
      ['WebDAV 远程访问',
        '新增 WebDAV 连接。切换网络后，SMB 和 SFTP 可以自动重连。'],
      ['WebDAV access',
        'Connect to WebDAV servers. SMB and SFTP can reconnect automatically after a network change.']],
    ['v1.1.0', '2026-12-21',
      ['远程文件夹与视频续播',
        '通过 SMB、FTP 或 SFTP 批量下载文件夹。视频支持断点续播、长按加速和小窗播放。'],
      ['Remote folders and video playback',
        'Download folders in batches over SMB, FTP or SFTP. Resume videos, hold to speed up playback or watch in a floating window.']],
    ['1.0.0', '2026-12-20', ['首次发布'], ['Initial release']]
  ];

  let expanded = false;
  const initialCount = 3;
  const english = () => document.documentElement.lang.startsWith('en');
  const text = (zh, en) => english() ? en : zh;
  const date = value => new Date(value).toLocaleDateString(english() ? 'en-US' : 'zh-CN', {
    dateStyle: 'long', timeZone: 'UTC'
  });
  section.innerHTML = `
    <div class="history-top">
      <div class="history-heading">
        <h2></h2>
        <span role="status"></span>
      </div>
      <label>
        <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
          <circle cx="10.5" cy="10.5" r="7.5"/><path d="m16 16 5 5"/>
        </svg>
        <input type="search" aria-controls="history-list" aria-keyshortcuts="/" autocomplete="off" enterkeyhint="search">
        <kbd aria-hidden="true">/</kbd>
      </label>
    </div>
    <div id="history-list"></div>
    <div class="history-actions">
      <button type="button" aria-controls="history-list"></button>
      <a href="${releases}" target="_blank" rel="noopener"></a>
    </div>`;

  const input = section.querySelector('input');
  const list = section.querySelector('#history-list');
  const button = section.querySelector('button');
  function render(reset = false) {
    const open = new Set([...list.querySelectorAll('details[open]')].map(row => row.dataset.tag));
    const query = input.value.trim().toLowerCase();
    const matches = versions.filter(version => version.flat().join(' ').replace(/^v?/, 'v').toLowerCase().includes(query));
    const entries = query || expanded ? matches : matches.slice(0, initialCount);
    const total = versions.length;
    section.querySelector('[role=status]').textContent = query
      ? text(`找到 ${matches.length} 个版本`, `${matches.length} matching release${matches.length === 1 ? '' : 's'}`)
      : text(`共 ${total} 个版本`, `${total} releases`);
    // Only local notes and validated numeric tags enter this template. Search text stays in the input.
    list.innerHTML = entries.map(([tag, published, zh, en], index) => {
      const [title, ...notes] = text(zh, en);
      const visible = reset ? index === 0 : open.has(tag);
      return `<details data-tag="${tag}" ${visible ? 'open' : ''}>
        <summary>
          <span class="history-version">v${tag.replace(/^v/, '')}</span>
          <span class="history-subject">${title}${tag === versions[0][0] ? `<small>${text('最新', 'Latest')}</small>` : ''}</span>
          ${published ? `<time datetime="${published}">${date(published)}</time>` : ''}
        </summary>
        <div class="history-notes">
          ${notes.map(line => `<p>${line}</p>`).join('')}
          <a href="${releases}/tag/${tag}" target="_blank" rel="noopener" aria-label="${text('查看发布页', 'View release')} ${tag}">${text('查看发布页', 'View release')} <span aria-hidden="true">↗</span></a>
        </div>
      </details>`;
    }).join('');
    if (!entries.length) {
      const empty = document.createElement('p');
      empty.textContent = text('没有符合条件的版本。试试搜索「歌词」或「1.5」。', 'No releases found. Try “lyrics” or “1.5”.');
      list.append(empty);
    }
    button.hidden = Boolean(query) || total <= initialCount;
    button.setAttribute('aria-expanded', String(expanded));
    button.textContent = expanded ? text('收起早期版本', 'Show fewer releases')
      : text(`展开更早的 ${total - initialCount} 个版本`, `Show ${total - initialCount} older releases`);
  }
  function translate() {
    const title = text('更新日志', 'Changelog');
    section.setAttribute('aria-label', title);
    section.querySelector('h2').textContent = title;
    input.placeholder = text('搜索版本号或更新内容', 'Search versions or changes');
    input.setAttribute('aria-label', input.placeholder);
    section.querySelector('.history-actions a').textContent = text('在 GitHub 查看全部版本 ↗', 'All releases on GitHub ↗');
    render(!list.childElementCount);
  }
  button.onclick = () => {
    expanded = !expanded;
    render();
    if (!expanded) button.scrollIntoView({ block: 'nearest' });
  };
  input.addEventListener('input', () => render(true));
  window.addEventListener('keydown', event => {
    if (event.key !== '/' || event.ctrlKey || event.altKey || event.metaKey || event.defaultPrevented ||
        event.target.isContentEditable || event.target.closest?.('input, textarea, select') || document.querySelector('dialog[open]')) return;
    event.preventDefault();
    input.focus();
  });
  window.addEventListener('languagechange', translate);
  window.addEventListener('origami:release', ({ detail }) => {
    const tag = detail?.tag;
    if (typeof tag !== 'string' || !/^v\d+\.\d+\.\d+$/.test(tag) || versions.some(item => item[0] === tag)) return;
    versions.unshift([tag, '', ['新版已发布，完整更新内容见发布页。'], ['A new version is available. See the release page for details.']]);
    render(true);
  });
  translate();
})();
