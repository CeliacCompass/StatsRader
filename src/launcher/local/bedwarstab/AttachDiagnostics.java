package local.bedwarstab;

/** Translate native Attach errors without confusing them with agent failures. */
public final class AttachDiagnostics {
    private AttachDiagnostics() { }
    public static String explain(Throwable failure) {
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 8; depth++, cause = cause.getCause()) {
            if (cause instanceof InternalError && String.valueOf(cause.getMessage()).matches(
                "(?s).*Remote thread failed for unknown reason \\(100\\).*")) {
                return "Dieses Minecraft wurde ohne StatsRader gestartet und lässt sich nachträglich nicht verbinden "
                    + "(Fehler 100: Badlion sperrt das mit -XX:+DisableAttachMechanism). Erneutes Inject ändert daran nichts.\n"
                    + "• Ist „Badlion immer mit StatsRader starten“ an: nur Minecraft schließen und im Badlion-Launcher neu starten, dann Inject. "
                    + "Klappt es dann immer noch nicht, lief der Badlion-Launcher schon vor dem Einschalten: Badlion einmal komplett beenden "
                    + "(auch das Symbol im Infobereich) und neu öffnen.\n"
                    + "• Sonst: den Schalter einschalten oder Badlion über „Badlion starten“ in StatsRader öffnen.";
            }
        }
        return "Verbindung fehlgeschlagen: " + failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage());
    }
}
