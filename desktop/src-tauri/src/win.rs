//! The few Windows functions StatsRader needs, wrapped safely.

use std::fs::File;
use std::os::windows::io::AsRawHandle;
use std::path::PathBuf;

use windows_sys::Win32::Foundation::{CloseHandle, FILETIME, INVALID_HANDLE_VALUE, STILL_ACTIVE};
use windows_sys::Win32::Storage::FileSystem::{LockFileEx, UnlockFileEx, LOCKFILE_EXCLUSIVE_LOCK, LOCKFILE_FAIL_IMMEDIATELY};
use windows_sys::Win32::System::Diagnostics::ToolHelp::{CreateToolhelp32Snapshot, Process32FirstW, Process32NextW, PROCESSENTRY32W, TH32CS_SNAPPROCESS};
use windows_sys::Win32::System::IO::OVERLAPPED;
use windows_sys::Win32::System::Threading::{GetExitCodeProcess, GetProcessTimes, OpenProcess, QueryFullProcessImageNameW, PROCESS_QUERY_LIMITED_INFORMATION};
use windows_sys::Win32::UI::WindowsAndMessaging::{SendMessageTimeoutW, HWND_BROADCAST, SMTO_ABORTIFHUNG, WM_SETTINGCHANGE};

/// A running process with its full executable path.
#[derive(Debug, Clone)]
pub struct ProcessInfo {
    pub pid: u32,
    pub path: PathBuf,
}

pub fn processes() -> Vec<ProcessInfo> {
    let mut found = Vec::new();
    unsafe {
        let snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
        if snapshot == INVALID_HANDLE_VALUE { return found; }
        let mut entry: PROCESSENTRY32W = std::mem::zeroed();
        entry.dwSize = std::mem::size_of::<PROCESSENTRY32W>() as u32;
        let mut ok = Process32FirstW(snapshot, &mut entry) != 0;
        while ok {
            if let Some(path) = image_path(entry.th32ProcessID) { found.push(ProcessInfo { pid: entry.th32ProcessID, path }); }
            ok = Process32NextW(snapshot, &mut entry) != 0;
        }
        CloseHandle(snapshot);
    }
    found
}

fn image_path(pid: u32) -> Option<PathBuf> {
    unsafe {
        let process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid);
        if process.is_null() { return None; }
        let mut buffer = [0u16; 1024];
        let mut size = buffer.len() as u32;
        let ok = QueryFullProcessImageNameW(process, 0, buffer.as_mut_ptr(), &mut size) != 0;
        CloseHandle(process);
        ok.then(|| PathBuf::from(String::from_utf16_lossy(&buffer[..size as usize])))
    }
}

/// Start time in epoch milliseconds, computed exactly like Java's `ProcessHandle.info().startInstant()`
/// on Windows, so it matches the `started` value the in-game agent publishes. `None` if not running.
pub fn process_start_millis(pid: u32) -> Option<i64> {
    unsafe {
        let process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid);
        if process.is_null() { return None; }
        let mut exit_code = 0u32;
        let alive = GetExitCodeProcess(process, &mut exit_code) != 0 && exit_code == STILL_ACTIVE as u32;
        let zero = FILETIME { dwLowDateTime: 0, dwHighDateTime: 0 };
        let (mut created, mut exited, mut kernel, mut user) = (zero, zero, zero, zero);
        let ok = GetProcessTimes(process, &mut created, &mut exited, &mut kernel, &mut user) != 0;
        CloseHandle(process);
        if !alive || !ok { return None; }
        let ticks = ((created.dwHighDateTime as i64) << 32) | created.dwLowDateTime as i64;
        Some(ticks / 10_000 - 11_644_473_600_000)
    }
}

/// Exclusive lock on the whole file, compatible with Java's `FileChannel.tryLock()` (same region overlap).
pub struct FileLock { file: File }

impl FileLock {
    pub fn try_lock(file: File) -> Option<FileLock> {
        unsafe {
            let mut overlapped: OVERLAPPED = std::mem::zeroed();
            let ok = LockFileEx(file.as_raw_handle() as _, LOCKFILE_EXCLUSIVE_LOCK | LOCKFILE_FAIL_IMMEDIATELY, 0,
                u32::MAX, 0x7FFF_FFFF, &mut overlapped) != 0;
            ok.then_some(FileLock { file })
        }
    }
}

impl Drop for FileLock {
    fn drop(&mut self) {
        unsafe {
            let mut overlapped: OVERLAPPED = std::mem::zeroed();
            UnlockFileEx(self.file.as_raw_handle() as _, 0, u32::MAX, 0x7FFF_FFFF, &mut overlapped);
        }
    }
}

/// Same taskbar identity as the former Java app: an existing pinned StatsRader icon or Start menu
/// shortcut keeps grouping with this app. Must run before the first window is created.
pub fn set_app_user_model_id(id: &str) {
    let wide: Vec<u16> = id.encode_utf16().chain(std::iter::once(0)).collect();
    unsafe { windows_sys::Win32::UI::Shell::SetCurrentProcessExplicitAppUserModelID(wide.as_ptr()); }
}

/// Tells running programs (Explorer, launchers) that user environment variables changed.
pub fn broadcast_environment_change() {
    let name: Vec<u16> = "Environment\0".encode_utf16().collect();
    unsafe {
        let mut result = 0usize;
        SendMessageTimeoutW(HWND_BROADCAST, WM_SETTINGCHANGE, 0, name.as_ptr() as isize, SMTO_ABORTIFHUNG, 3000, &mut result);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn own_process_is_listed_with_a_plausible_start_time() {
        let me = std::process::id();
        assert!(processes().iter().any(|p| p.pid == me));
        let started = process_start_millis(me).expect("own process start time");
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis() as i64;
        assert!(started <= now && now - started < 600_000, "started {started}, now {now}");
    }

    /// Cross-check: prints the start time of STATSRADER_PID so tools can compare it with Java's value.
    #[test]
    #[ignore]
    fn start_time_of_env_pid() {
        let pid: u32 = std::env::var("STATSRADER_PID").unwrap().parse().unwrap();
        println!("RUST_START_MILLIS={}", process_start_millis(pid).unwrap());
    }

    #[test]
    fn lock_is_exclusive_until_dropped() {
        let dir = std::env::temp_dir().join(format!("statsrader-lock-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("settings.lock");
        let open = || std::fs::OpenOptions::new().create(true).write(true).open(&path).unwrap();
        let first = FileLock::try_lock(open()).expect("first lock");
        assert!(FileLock::try_lock(open()).is_none(), "second lock must fail while the first is held");
        drop(first);
        assert!(FileLock::try_lock(open()).is_some(), "lock is released on drop");
        std::fs::remove_dir_all(dir).ok();
    }
}
