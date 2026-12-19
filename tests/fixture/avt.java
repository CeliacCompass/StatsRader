public class avt {
    /** Messages shown in the chat window (printChatMessage). */
    public final java.util.List<String> messages = new java.util.ArrayList<>();
    /** Arrow-key history of the player's own input (addToSentMessages); alerts must never land here. */
    public final java.util.List<String> sentHistory = new java.util.ArrayList<>();
    public void a(eu message) { messages.add(message.d()); }
    public void a(String message) { sentHistory.add(message); }
}
