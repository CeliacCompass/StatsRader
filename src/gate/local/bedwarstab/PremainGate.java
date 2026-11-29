package local.bedwarstab;

import java.lang.instrument.Instrumentation;

/**
 * Premain-Class of agent.jar, compiled for Java 8 on purpose.
 *
 * With "always start Badlion with StatsRader", JAVA_TOOL_OPTIONS loads agent.jar into every Java program of the
 * Windows account, including Java 8 ones (e.g. Forge 1.8.9). The real agent (Boot) is Java 17 bytecode; a Java 8 JVM
 * that tried to load it would abort with "processing of -javaagent failed". This gate keeps every older JVM untouched
 * and never lets an exception escape, because a failing premain stops the whole program.
 */
public final class PremainGate {
    private PremainGate() { }

    public static void premain(String options, Instrumentation instrumentation) {
        try {
            if (!supported(System.getProperty("java.specification.version"))) return;
            Class.forName("local.bedwarstab.Boot").getMethod("premain", String.class, Instrumentation.class)
                .invoke(null, options, instrumentation);
        } catch (Throwable ignored) {
            // Never stop the host program.
        }
    }

    /** Java 17 or newer; "1.8" style versions are older. */
    static boolean supported(String specification) {
        if (specification == null || specification.startsWith("1.")) return false;
        try { return Integer.parseInt(specification.split("\\.")[0]) >= 17; }
        catch (NumberFormatException e) { return false; }
    }
}
