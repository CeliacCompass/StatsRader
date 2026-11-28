// No console window next to the app in release builds.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod autostart;
mod badlion;
mod control;
mod games;
mod hosts;
mod payload;
mod properties;
mod settings;
mod update;
mod win;

use std::path::PathBuf;

use tauri::State;
use tauri_plugin_dialog::DialogExt;

use settings::AppSettings;

/// Data folder and this version's in-game files; a failure is kept and shown instead of crashing the window.
struct App {
    data: Result<PathBuf, String>,
    root: Result<PathBuf, String>,
}

impl App {
    fn data(&self) -> Result<PathBuf, String> { self.data.clone() }
    fn root(&self) -> Result<PathBuf, String> { self.root.clone() }
}

const WITHOUT_HINT_ON: &str = "Dieses Minecraft lief schon, bevor StatsRader geladen werden konnte, deshalb ist Inject hier nicht möglich. Minecraft im Badlion-Launcher schließen und neu starten, dann Inject. Hilft das nicht, Badlion einmal komplett beenden (auch das Symbol im Infobereich) und neu öffnen.";
const WITHOUT_HINT_OFF: &str = "Dieses Minecraft wurde ohne StatsRader gestartet, deshalb ist Inject hier nicht möglich. Schalte „Badlion immer mit StatsRader starten“ ein und starte Minecraft neu, oder öffne Badlion über „Badlion starten“.";

#[tauri::command]
fn load_settings(app: State<App>) -> Result<AppSettings, String> { settings::load(&app.data()?) }

#[tauri::command]
fn save_settings(app: State<App>, values: AppSettings) -> Result<String, String> {
    settings::save(&app.data()?, &values)?;
    Ok("Gespeichert. Die aktive StatsRader-Version übernimmt Keys und Modus automatisch nach laufenden API-Anfragen. Zusätzliche Serveradressen werden beim nächsten Aktivieren geladen.".into())
}

#[tauri::command]
fn list_games(app: State<App>) -> Result<Vec<games::Game>, String> { Ok(games::list(&app.data()?)) }

#[tauri::command]
fn without_hint(always: bool) -> &'static str { if always { WITHOUT_HINT_ON } else { WITHOUT_HINT_OFF } }

/// Inject ("attach") or deactivate ("detach"). Inject saves the shown settings first, like the Java app.
#[tauri::command]
async fn game_action(app: State<'_, App>, pid: u32, action: String, values: Option<AppSettings>, always: bool) -> Result<String, String> {
    let (data, root) = (app.data()?, app.root()?);
    if action == "attach" {
        if games::link_now(&data, pid) == games::Link::WithoutStatsRader { return Err(without_hint(always).into()); }
        if let Some(values) = values { settings::save(&data, &values)?; }
    }
    tauri::async_runtime::spawn_blocking(move || control::request(&data, &root, pid, &action)).await.map_err(|e| e.to_string())?
        .and_then(|message| message.ok_or_else(|| without_hint(always).to_string()))
}

#[tauri::command]
async fn start_badlion(handle: tauri::AppHandle, app: State<'_, App>) -> Result<String, String> {
    let (data, root) = (app.data()?, app.root()?);
    let executable = match badlion::find(&data) {
        Some(found) => found,
        None => {
            let picked = handle.dialog().file().set_title("Badlion Client.exe auswählen")
                .add_filter("Badlion Client.exe", &["exe"]).blocking_pick_file();
            let Some(path) = picked.and_then(|p| p.into_path().ok()) else { return Ok("Kein Badlion ausgewählt.".into()) };
            if !badlion::valid_executable(&path) { return Err("Bitte die installierte Datei Badlion Client.exe auswählen.".into()); }
            path
        }
    };
    settings::set(&data, "badlionLauncher", &executable.to_string_lossy())?;
    badlion::start(&executable, &root)?;
    Ok("Badlion-Start aufgerufen. Jetzt Minecraft 1.8.9 im Launcher starten und danach hier Inject anklicken.".into())
}

#[tauri::command]
async fn get_autostart(app: State<'_, App>) -> Result<bool, String> {
    let root = app.root()?;
    tauri::async_runtime::spawn_blocking(move || { autostart::refresh(&root).ok(); autostart::enabled() }).await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn set_autostart(app: State<'_, App>, enabled: bool) -> Result<bool, String> {
    let root = app.root()?;
    tauri::async_runtime::spawn_blocking(move || autostart::set(enabled, &root)).await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn check_update(handle: tauri::AppHandle, pending: State<'_, update::Pending>) -> Result<Option<update::Available>, String> {
    update::check(&handle, &pending).await
}

#[tauri::command]
async fn install_update(pending: State<'_, update::Pending>) -> Result<(), String> { update::install(&pending).await }

fn main() {
    win::set_app_user_model_id("CeliacCompass.StatsRader");
    let data = settings::data_dir();
    let root = data.clone().and_then(|d| payload::ensure(&d));
    // Mailboxes of ended games pile up otherwise; cleaning never delays the window.
    if let Ok(dir) = data.clone() { std::thread::spawn(move || { control::cleanup(&dir); }); }
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .manage(update::Pending::default())
        .manage(App { data, root })
        .invoke_handler(tauri::generate_handler![load_settings, save_settings, list_games, without_hint, game_action, start_badlion, get_autostart, set_autostart, check_update, install_update])
        .run(tauri::generate_context!())
        .expect("StatsRader konnte nicht starten");
}
