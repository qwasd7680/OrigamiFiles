(() => {
  const repo = 'qwasd7680/OrigamiFiles';
  const releases = `https://github.com/${repo}/releases`;
  const tag = 'v1.5.2';
  const sizes = {
    lite: { 'arm64-v8a': 11977403, universal: 20372264, 'armeabi-v7a': 11507967, x86: 12003575, x86_64: 12080983 },
    full: { 'arm64-v8a': 27154982, universal: 52016343, 'armeabi-v7a': 16674767, x86: 17596343, x86_64: 30240438 }
  };
  const fallback = {
    tag,
    url: `${releases}/tag/${tag}`,
    checksums: `${releases}/download/${tag}/SHA256SUMS.txt`,
    minAndroid: '9.0',
    assets: Object.entries(sizes).flatMap(([edition, packages]) =>
      Object.entries(packages).map(([abi, size]) => ({
        edition, abi, size,
        url: `${releases}/download/${tag}/OrigamiFiles-${tag}-${edition}-${abi}.apk`
      }))
    )
  };

  // Only list signed packages in the format produced by release.yml.
  const apk = /^OrigamiFiles-v\d+\.\d+\.\d+-(lite|full)-(arm64-v8a|universal|armeabi-v7a|x86|x86_64)\.apk$/;

  async function latest() {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 5000);
    try {
      const response = await fetch(`https://api.github.com/repos/${repo}/releases/latest`, {
        signal: controller.signal
      });
      if (!response.ok) return fallback;
      const data = await response.json();
      const version = data.tag_name;
      if (typeof version !== 'string' || !/^v[\w.-]+$/.test(version) || data.draft || data.prerelease) return fallback;

      const assets = [];
      let checksums;
      for (const { name, size, browser_download_url: url } of data.assets) {
        if (name === 'SHA256SUMS.txt' && url === `${releases}/download/${version}/${name}`) checksums = url;
        const match = apk.exec(name);
        if (!match || !Number.isSafeInteger(size) || size <= 0) continue;
        if (url !== `${releases}/download/${version}/${name}`) continue;
        assets.push({ edition: match[1], abi: match[2], size, url });
      }
      if (!assets.length) return fallback;
      return {
        tag: version,
        checksums,
        url: `${releases}/tag/${version}`,
        minAndroid: fallback.minAndroid,
        assets
      };
    } catch {
      return fallback;
    } finally {
      clearTimeout(timeout);
    }
  }

  window.OrigamiReleases = { fallback, latest };
})();
