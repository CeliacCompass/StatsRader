// StatsRader desktop UI. All game and Windows work happens on the Rust side; this file only shows state
// and forwards clicks. Without Tauri (plain browser preview) only the layout is shown.
const tauri = window.__TAURI__;
const invoke = tauri ? tauri.core.invoke : null;
const appWindow = tauri ? tauri.window.getCurrentWindow() : null;
const $ = (id) => document.getElementById(id);

// ---------- Apple-style window controls ----------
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
const values = () => ({ hypixel: $("hypixel").value, urchin: $("urchin").value, mode: $("mode").value, aliases: $("aliases").value });

// ---------- games ----------
let games = [];
let explainedPid = null;
const LINK_TEXT = {
  ready: ["Verbunden · bereit für Inject", "ready"],
  starting: ["Minecraft startet · StatsRader wird vorbereitet", ""],
  without_stats_rader: ["Ohne StatsRader gestartet · Minecraft neu starten", "warn"],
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
    if (games.length === 0) select.add(new Option("Minecraft noch nicht gestartet", ""));
    for (const g of games) select.add(new Option(`Badlion Minecraft · PID ${g.pid}`, String(g.pid), false, g.pid === previous));
    select.dataset.pids = wanted;
  }
  const game = selectedGame();
  const line = $("connection");
  const [text, kind] = game ? LINK_TEXT[game.link] : ["Warte auf Minecraft 1.8.9", ""];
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
  if (!game) { setStatus("Zuerst Badlion mit Minecraft 1.8.9 starten."); return; }
  await busy([$("inject"), $("detach")], async () => {
    setStatus(`Verbinde mit Badlion, PID ${game.pid} …`);
    try {
      setStatus(await invoke("game_action", { pid: game.pid, action, values: action === "attach" ? values() : null, always: $("always").checked }));
    } catch (e) { setStatus(message(e)); }
    refreshGames();
  });
}

async function init() {
  if (!invoke) {
    for (const id of ["refresh", "start-badlion", "inject", "detach", "save"]) $(id).addEventListener("click", () => setStatus("Vorschau ohne App: Funktionen nur in StatsRader.exe."));
    return;
  }
  try {
    const s = await invoke("load_settings");
    $("hypixel").value = s.hypixel; $("urchin").value = s.urchin; $("mode").value = s.mode; $("aliases").value = s.aliases;
  } catch (e) { setStatus(message(e)); }

  $("always").disabled = true;
  invoke("get_autostart").then((on) => { $("always").checked = on; }).catch((e) => setStatus(message(e))).finally(() => { $("always").disabled = false; });

  $("refresh").addEventListener("click", refreshGames);
  $("games").addEventListener("change", renderGames);
  $("inject").addEventListener("click", () => gameAction("attach"));
  $("detach").addEventListener("click", () => gameAction("detach"));
  $("save").addEventListener("click", () => busy([$("save")], async () => {
    try { setStatus(await invoke("save_settings", { values: values() })); } catch (e) { setStatus("Einstellungen konnten nicht gespeichert werden: " + message(e)); }
  }));
  $("start-badlion").addEventListener("click", () => busy([$("start-badlion")], async () => {
    setStatus("Starte Badlion mit App-Verbindung. Ein laufendes Spiel wird nicht geschlossen.");
    try { setStatus(await invoke("start_badlion")); } catch (e) { setStatus("Badlion-Start fehlgeschlagen: " + message(e)); }
    refreshGames();
  }));
  $("always").addEventListener("change", async () => {
    const wanted = $("always").checked;
    $("always").disabled = true;
    setStatus(wanted ? "Aktiviere den Start über Badlions eigene Verknüpfung …" : "Schalte den Start über Badlions eigene Verknüpfung aus …");
    try {
      const on = await invoke("set_autostart", { enabled: wanted });
      $("always").checked = on;
      setStatus(on
        ? "Aktiviert. Badlion jetzt einmal vollständig beenden (auch das Symbol im Infobereich unten rechts) und danach ganz normal starten. Sobald Minecraft läuft, hier Inject klicken."
        : "Ausgeschaltet. Java-Programme starten wieder ohne StatsRader. Badlion mit StatsRader ab jetzt über „Badlion starten“ öffnen.");
    } catch (e) {
      $("always").checked = !wanted;
      setStatus("Einstellung konnte nicht geändert werden: " + message(e));
    } finally { $("always").disabled = false; }
  });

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
  $("update-text").textContent = `Update ${available.version} verfügbar (du hast ${available.current})`;
  $("update").hidden = false;
}
if (invoke) {
  $("update-later").addEventListener("click", () => { $("update").hidden = true; });
  $("update-install").addEventListener("click", () => busy([$("update-install"), $("update-later")], async () => {
    $("update-text").textContent = "Update wird geladen und geprüft … StatsRader startet danach neu.";
    try { await invoke("install_update"); }
    catch (e) { $("update-text").textContent = message(e); }
  }));
}

init();
