package local.bedwarstab;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import jdk.incubator.foreign.*;

/**
 * Gives this Java process the same Windows AppUserModelID as StatsRader.exe. Windows then shows the
 * starter and the app window as one taskbar button, and pinning it pins the StatsRader shortcut
 * instead of the bundled javaw.exe.
 *
 * The portable EXE passes the ID as -Dstatsrader.appId and starts Java with
 * --add-modules jdk.incubator.foreign --enable-native-access=ALL-UNNAMED. Without those, this class
 * is never loaded successfully and the caller simply continues without taskbar grouping.
 */
final class WindowsTaskbar {
    static final String PROPERTY = "statsrader.appId";
    private WindowsTaskbar() { }

    /** Must run before the first window is created. Returns the ID Windows now reports, or null if skipped. */
    static String register() throws Throwable {
        String id = System.getProperty(PROPERTY);
        if (id == null || id.isBlank() || !System.getProperty("os.name", "").startsWith("Windows")) return null;
        System.loadLibrary("shell32");
        CLinker linker = CLinker.getInstance();
        MethodHandle set = linker.downcallHandle(SymbolLookup.loaderLookup().lookup("SetCurrentProcessExplicitAppUserModelID").orElseThrow(),
            MethodType.methodType(int.class, MemoryAddress.class), FunctionDescriptor.of(CLinker.C_INT, CLinker.C_POINTER));
        MethodHandle get = linker.downcallHandle(SymbolLookup.loaderLookup().lookup("GetCurrentProcessExplicitAppUserModelID").orElseThrow(),
            MethodType.methodType(int.class, MemoryAddress.class), FunctionDescriptor.of(CLinker.C_INT, CLinker.C_POINTER));
        try (ResourceScope scope = ResourceScope.newConfinedScope()) {
            MemorySegment text = MemorySegment.allocateNative((id.length() + 1) * 2L, scope);
            for (int i = 0; i < id.length(); i++) MemoryAccess.setCharAtIndex(text, i, id.charAt(i));
            MemoryAccess.setCharAtIndex(text, id.length(), '\0');
            int result = (int) set.invokeExact(text.address());
            if (result != 0) throw new IllegalStateException("SetCurrentProcessExplicitAppUserModelID: 0x" + Integer.toHexString(result));
            // Read it back so the self-check proves Windows accepted the ID.
            MemorySegment pointer = MemorySegment.allocateNative(CLinker.C_POINTER, scope);
            if ((int) get.invokeExact(pointer.address()) != 0) return null;
            MemorySegment reported = MemoryAccess.getAddress(pointer).asSegment(1024, scope);
            StringBuilder value = new StringBuilder();
            for (int i = 0; i < 512; i++) { char c = MemoryAccess.getCharAtIndex(reported, i); if (c == 0) break; value.append(c); }
            return value.toString();
        }
    }
}
