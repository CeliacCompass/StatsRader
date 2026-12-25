// StatsRader desktop UI. All game and Windows work happens on the Rust side; this file only shows state
// and forwards clicks. Without Tauri (plain browser preview) only the layout is shown.
const tauri = window.__TAURI__;
const invoke = tauri ? tauri.core.invoke : null;
const appWindow = tauri ? tauri.window.getCurrentWindow() : null;
const $ = (id) => document.getElementById(id);

// ---------- window controls ----------
if (appWindow) {
  $("close").addEventListener("click", () => appWindow.close());
  $("minimize").addEventListener("click", () => appWindow.minimize());
  $("zoom").addEventListener("click", () => appWindow.toggleMaximize());
  appWindow.onFocusChanged(({ payload: focused }) => document.querySelector(".window").classList.toggle("inactive", !focused));
  const syncMaximized = async () => document.querySelector(".window").classList.toggle("maximized", await appWindow.isMaximized());
  appWindow.onResized(syncMaximized);
  syncMaximized();
}

const setStatus = (text) => { $("status").textContent = text; };
const message = (error) => (typeof error === "string" ? error : (error && error.message) || String(error));
const FIELDS = ["hypixel", "urchin", "xadia", "mode", "aliases"];
const values = () => Object.fromEntries(FIELDS.map((id) => [id, $(id).value]));
// Keys can also be entered in game (/config). Fields that were not edited here take over the saved value,
// so saving or Inject never overwrites a newer key with an old one.
let loaded = {};
async function syncSettings() {
  const saved = await invoke("load_settings");
  for (const id of FIELDS) if (!(id in loaded) || $(id).value === loaded[id]) $(id).value = saved[id];
  loaded = saved;
}

// ---------- games ----------
let games = [];
let explainedPid = null;
const LINK_TEXT = {
  ready: ["Connected · ready for Inject", "ready"],
  starting: ["Minecraft is starting · preparing StatsRader", ""],
  without_stats_rader: ["Started without StatsRader · restart Minecraft", "warn"],
};

function selectedGame() {
  const pid = Number($("games").value);
  return games.find((g) => g.pid === pid) || null;
}

function renderGames() {
  const select = $("games");
  const previous = Number(select.value);
  const wanted = games.map((g) => String(g.pid)).join(",");
  if (select.dataset.pids !== wanted) {
    select.innerHTML = "";
    if (games.length === 0) select.add(new Option("Minecraft is not running yet", ""));
    for (const g of games) select.add(new Option(`Badlion Minecraft · PID ${g.pid}`, String(g.pid), false, g.pid === previous));
    select.dataset.pids = wanted;
  }
  const game = selectedGame();
  const line = $("connection");
  const [text, kind] = game ? LINK_TEXT[game.link] : ["Waiting for Minecraft 1.8.9", ""];
  line.className = "status-line " + kind;
  line.innerHTML = '<span class="dot"></span>';
  line.append(text);
  // Explain once per game instead of letting Inject fail.
  if (game && game.link === "without_stats_rader" && game.pid !== explainedPid) {
    explainedPid = game.pid;
    invoke("without_hint", { always: $("always").checked }).then(setStatus);
  }
}

async function refreshGames() {
  if (!invoke) return;
  try { games = await invoke("list_games"); } catch (e) { games = []; setStatus(message(e)); }
  renderGames();
}

// ---------- actions ----------
async function busy(buttons, task) {
  buttons.forEach((b) => (b.disabled = true));
  try { await task(); } finally { buttons.forEach((b) => (b.disabled = false)); }
}

async function gameAction(action) {
  const game = selectedGame();
  if (!game) { setStatus("Start Badlion with Minecraft 1.8.9 first."); return; }
  await busy([$("inject"), $("detach")], async () => {
    setStatus(`Connecting to Badlion, PID ${game.pid} …`);
    try {
      if (action === "attach") await syncSettings();
      setStatus(await invoke("game_action", { pid: game.pid, action, values: action === "attach" ? values() : null, always: $("always").checked }));
    } catch (e) { setStatus(message(e)); }
    if (action === "attach") syncSettings().catch(() => {});
    refreshGames();
  });
}

async function init() {
  if (!invoke) {
    for (const id of ["refresh", "start-badlion", "inject", "detach", "save"]) $(id).addEventListener("click", () => setStatus("Preview without the app: functions only work in StatsRader.exe."));
    return;
  }
  try {
    await syncSettings();
  } catch (e) { setStatus(message(e)); }

  $("always").disabled = true;
  invoke("get_autostart").then((on) => { $("always").checked = on; }).catch((e) => setStatus(message(e))).finally(() => { $("always").disabled = false; });

  $("refresh").addEventListener("click", refreshGames);
  $("games").addEventListener("change", renderGames);
  $("inject").addEventListener("click", () => gameAction("attach"));
  $("detach").addEventListener("click", () => gameAction("detach"));
  $("save").addEventListener("click", () => busy([$("save")], async () => {
    try { await syncSettings(); setStatus(await invoke("save_settings", { values: values() })); loaded = values(); await syncSettings(); } catch (e) { setStatus("Settings could not be saved: " + message(e)); }
  }));
  $("start-badlion").addEventListener("click", () => busy([$("start-badlion")], async () => {
    setStatus("Starting Badlion with the app connection. A running game is not closed.");
    try { setStatus(await invoke("start_badlion")); } catch (e) { setStatus("Starting Badlion failed: " + message(e)); }
    refreshGames();
  }));
  $("always").addEventListener("change", async () => {
    const wanted = $("always").checked;
    $("always").disabled = true;
    setStatus(wanted ? "Turning on start from Badlion's own shortcut …" : "Turning off start from Badlion's own shortcut …");
    try {
      const on = await invoke("set_autostart", { enabled: wanted });
      $("always").checked = on;
      setStatus(on
        ? "Turned on. Quit Badlion completely once (including its icon in the notification area at the bottom right), then start it as usual. As soon as Minecraft is running, click Inject here."
        : "Turned off. Java programs start without StatsRader again. From now on, open Badlion with StatsRader via “Start Badlion”.");
    } catch (e) {
      $("always").checked = !wanted;
      setStatus("The setting could not be changed: " + message(e));
    } finally { $("always").disabled = false; }
  });

  appWindow.onFocusChanged(({ payload: focused }) => { if (focused) syncSettings().catch(() => {}); });
  refreshGames();
  setInterval(refreshGames, 2000);
  // Look for a signed update shortly after start; a failed check (e.g. offline) stays silent.
  setTimeout(checkUpdate, 1500);
}

// ---------- updates ----------
async function checkUpdate() {
  let available;
  try { available = await invoke("check_update"); } catch { return; }
  if (!available) return;
  $("update-text").textContent = `Update ${available.version} available (you have ${available.current})`;
  $("update").hidden = false;
}
if (invoke) {
  $("update-later").addEventListener("click", () => { $("update").hidden = true; });
  $("update-install").addEventListener("click", () => busy([$("update-install"), $("update-later")], async () => {
    $("update-text").textContent = "Downloading and verifying the update … StatsRader will restart.";
    try { await invoke("install_update"); }
    catch (e) { $("update-text").textContent = message(e); }
  }));
}

init();
