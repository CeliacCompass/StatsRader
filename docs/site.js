// Points the download buttons straight at the newest files. Without JavaScript, or if GitHub's API is
// unreachable, the buttons keep linking to the Releases page.
(async () => {
  const repo = "CeliacCompass/StatsRader";
  let releases;
  try {
    const response = await fetch(`https://api.github.com/repos/${repo}/releases?per_page=30`, { headers: { Accept: "application/vnd.github+json" } });
    if (!response.ok) return;
    releases = await response.json();
  } catch { return; }

  const pick = (match, asset) => {
    for (const release of releases) {
      if (release.draft || !match(release)) continue;
      const file = release.assets.find((a) => asset.test(a.name));
      if (file) return { url: file.browser_download_url, version: release.tag_name.replace(/^forge-v|^v/, "") };
    }
    return null;
  };
  const app = pick((r) => r.tag_name.startsWith("v") && !r.prerelease, /_x64-setup\.exe$/);
  const forge = pick((r) => r.tag_name.startsWith("forge-v"), /^StatsRader-Forge-.*\.jar$/);

  const set = (selector, file) => { if (file) document.querySelectorAll(selector).forEach((a) => { a.href = file.url; }); };
  set("#download-app, [data-download='app']", app);
  set("#download-forge, [data-download='forge']", forge);
  if (app) document.getElementById("app-version").textContent = `Windows app ${app.version}`;
  if (forge) document.getElementById("forge-version").textContent = `Forge mod ${forge.version} (beta)`;
})();
