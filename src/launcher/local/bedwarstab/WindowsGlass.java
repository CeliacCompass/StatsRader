package local.bedwarstab;

import java.awt.Frame;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.UUID;
import jdk.incubator.foreign.*;

/**
 * Asks Windows to blur whatever lies behind the (per-pixel translucent) app window, so the glass surfaces
 * frost the desktop like Apple's Liquid Glass. Uses the window composition "blur behind" accent of Windows 10/11.
 *
 * Needs the same Java flags as {@link WindowsTaskbar} (the portable EXE passes them). Without them, or on
 * failure, {@link #blurBehind} returns false and the caller keeps an opaque background for readability.
 */
final class WindowsGlass {
    private static final int WCA_ACCENT_POLICY = 19, ACCENT_ENABLE_BLURBEHIND = 3;
    private WindowsGlass() { }

    static boolean blurBehind(Frame frame) {
        try { return apply(frame); } catch (Throwable unavailable) { return false; }
    }

    private static boolean apply(Frame frame) throws Throwable {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return false;
        System.loadLibrary("user32");
        CLinker linker = CLinker.getInstance();
        SymbolLookup user32 = SymbolLookup.loaderLookup();
        MethodHandle findWindow = linker.downcallHandle(user32.lookup("FindWindowW").orElseThrow(),
            MethodType.methodType(MemoryAddress.class, MemoryAddress.class, MemoryAddress.class),
            FunctionDescriptor.of(CLinker.C_POINTER, CLinker.C_POINTER, CLinker.C_POINTER));
        MethodHandle composition = linker.downcallHandle(user32.lookup("SetWindowCompositionAttribute").orElseThrow(),
            MethodType.methodType(int.class, MemoryAddress.class, MemoryAddress.class),
            FunctionDescriptor.of(CLinker.C_INT, CLinker.C_POINTER, CLinker.C_POINTER));

        // Find exactly this window: give it a unique title for the lookup, then restore the real title.
        String title = frame.getTitle(), marker = "StatsRader-" + UUID.randomUUID();
        frame.setTitle(marker);
        try (ResourceScope scope = ResourceScope.newConfinedScope()) {
            MemorySegment text = MemorySegment.allocateNative((marker.length() + 1) * 2L, scope);
            for (int i = 0; i < marker.length(); i++) MemoryAccess.setCharAtIndex(text, i, marker.charAt(i));
            MemoryAccess.setCharAtIndex(text, marker.length(), '\0');
            MemoryAddress window = (MemoryAddress) findWindow.invokeExact(MemoryAddress.NULL, text.address());
            if (window.equals(MemoryAddress.NULL)) return false;

            // ACCENT_POLICY { int state, flags, gradientColor, animationId }
            MemorySegment accent = MemorySegment.allocateNative(16, scope);
            MemoryAccess.setIntAtOffset(accent, 0, ACCENT_ENABLE_BLURBEHIND);
            MemoryAccess.setIntAtOffset(accent, 4, 0);
            MemoryAccess.setIntAtOffset(accent, 8, 0);
            MemoryAccess.setIntAtOffset(accent, 12, 0);
            // WINDOWCOMPOSITIONATTRIBDATA { int attribute; (pad) void* data; size_t size } on 64-bit Windows
            MemorySegment data = MemorySegment.allocateNative(24, scope);
            MemoryAccess.setIntAtOffset(data, 0, WCA_ACCENT_POLICY);
            MemoryAccess.setAddressAtOffset(data, 8, accent.address());
            MemoryAccess.setLongAtOffset(data, 16, 16);
            return (int) composition.invokeExact(window, data.address()) != 0;
        } finally { frame.setTitle(title); }
    }
}
