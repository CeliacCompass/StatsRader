using System;
using System.IO;

// Compiled together with packaging/Portable.cs by tools/package.ps1; writes only into the given test folder.
internal static class ShortcutTest
{
    private static int Main(string[] args)
    {
        string folder = args[0], exe = args[1], moved = args[2];
        string link = Path.Combine(folder, "StatsRader.lnk");
        if (!Taskbar.EnsureShortcut(link, exe, "CeliacCompass.StatsRader")) return Fail("new shortcut was not written");
        if (Taskbar.EnsureShortcut(link, exe, "CeliacCompass.StatsRader")) return Fail("unchanged shortcut was rewritten");
        if (!Taskbar.EnsureShortcut(link, moved, "CeliacCompass.StatsRader")) return Fail("moved EXE did not update the shortcut");
        Console.WriteLine("PASS: Start menu shortcut is created once, kept when unchanged and repaired after the EXE moves");
        return 0;
    }
    private static int Fail(string message) { Console.Error.WriteLine("FAIL: " + message); return 1; }
}
