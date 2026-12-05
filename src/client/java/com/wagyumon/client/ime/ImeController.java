package com.wagyumon.client.ime;

import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.wagyumon.client.mixin.KeyboardHandlerInvoker;
import java.lang.ref.WeakReference;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 한/영(IME) 개선 (Windows 전용, 다른 OS 에서는 아무것도 하지 않음).
 *
 * <ol>
 *   <li><b>게임 중 자동 영문</b>: 글자 입력칸이 없을 때는 창의 IME 를 꺼서, 한글 상태여도 WASD·단축키가 그대로 동작한다.</li>
 *   <li><b>한글 상태 기억</b>: 입력칸을 닫을 때의 한/영 상태를 기억했다가 다음에 입력칸을 열면 복원한다.</li>
 *   <li><b>조합 중인 글자 표시</b>: EditBox(채팅, 모루, 검색창 등)에서 'ㅎ→하→한' 조합 과정을 입력칸 안에 밑줄로 그린다.
 *       창 메시지(WM_IME_COMPOSITION)를 가로채 조합 문자열을 읽고, 완성된 글자는 직접 입력으로 넘긴다.
 *       표지판·책처럼 EditBox 가 아닌 입력은 Windows 기본 조합 창을 그대로 쓴다.</li>
 *   <li><b>한/영 표시</b>: 한국어 자판일 때 입력칸 옆에 '한' / 'A' 를 표시한다 (EditBoxImeMixin).</li>
 * </ol>
 *
 * 모든 메서드는 렌더 스레드(= 창 메시지를 처리하는 스레드)에서 호출된다.
 */
public final class ImeController {
    private static final Logger LOGGER = LoggerFactory.getLogger("wagyumon/ime");

    private static boolean available;
    private static Pointer hwnd;
    private static Pointer previousProc;
    /** 네이티브 쪽에서 호출되는 콜백. GC 되면 게임이 죽으므로 반드시 강한 참조로 들고 있는다. */
    @SuppressWarnings("FieldCanBeLocal")
    private static Win32.WndProc windowProc;

    /** 현재 IME 를 켠 상태(입력칸 모드)인지. null = 아직 적용 전. */
    private static Boolean textMode;
    private static boolean rememberedHangul;
    private static boolean hangul;
    private static boolean korean;

    /** 이번 조합을 Wagyumon 이 직접 그리는 중인지 (아니면 Windows 기본 조합 창이 그림). */
    private static boolean ownComposition;
    private static String preedit = "";

    private static WeakReference<EditBox> focusedBox = new WeakReference<>(null);
    private static Screen focusedBoxScreen;

    private ImeController() {}

    /** 창이 만들어진 뒤(CLIENT_STARTED)에 한 번 호출한다. */
    public static void init(Minecraft minecraft) {
        if (available || Util.getPlatform() != Util.OS.WINDOWS) return;
        try {
            hwnd = new Pointer(GLFWNativeWin32.glfwGetWin32Window(minecraft.getWindow().getWindow()));
            if (Pointer.nativeValue(hwnd) == 0) return;
            windowProc = ImeController::handleMessage;
            previousProc = Win32.User32.INSTANCE.SetWindowLongPtrW(hwnd, Win32.GWLP_WNDPROC, windowProc);
            if (previousProc == null) {
                LOGGER.warn("IME: 창 프로시저를 교체하지 못했습니다. 한/영 개선 기능을 끕니다.");
                return;
            }
            available = true;
            rememberedHangul = readHangul();
            update(minecraft);
            LOGGER.info("IME 개선 활성화 (한국어 자판: {})", korean);
        } catch (Throwable t) {
            available = false;
            LOGGER.warn("IME 개선을 초기화하지 못했습니다", t);
        }
    }

    // ---------------------------------------------------------------- 상태 갱신

    /** 화면 전환, 입력칸 포커스 변경, 매 틱마다 호출. 입력칸 여부가 바뀔 때만 IME 를 켜고 끈다. */
    public static void update(Minecraft minecraft) {
        if (!available) return;
        try {
            korean = isKoreanLayout();
            boolean wanted = wantsTextInput(minecraft);
            if (textMode != null && textMode == wanted) {
                if (wanted) hangul = readHangul(); // 이벤트를 안 보내는 IME 대비
                return;
            }
            if (wanted) {
                Win32.Imm32.INSTANCE.ImmAssociateContextEx(hwnd, null, Win32.IACE_DEFAULT);
                if (korean) setHangul(rememberedHangul);
                forceHalfShape();
                hangul = readHangul();
            } else {
                if (Boolean.TRUE.equals(textMode)) {
                    rememberedHangul = readHangul();
                    cancelComposition();
                }
                Win32.Imm32.INSTANCE.ImmAssociateContextEx(hwnd, null, 0); // 컨텍스트 해제 = IME 끔
                ownComposition = false;
                preedit = "";
            }
            textMode = wanted;
        } catch (Throwable t) {
            available = false;
            LOGGER.warn("IME 상태를 바꾸지 못했습니다. 한/영 개선 기능을 끕니다.", t);
        }
    }

    /** EditBox 가 포커스를 얻었을 때 (EditBoxImeMixin). 자식 목록에 없는 입력칸도 잡기 위해 기록한다. */
    public static void onEditBoxFocused(EditBox box) {
        focusedBox = new WeakReference<>(box);
        focusedBoxScreen = Minecraft.getInstance().screen;
    }

    private static boolean wantsTextInput(Minecraft minecraft) {
        Screen screen = minecraft.screen;
        if (screen == null) return false;
        if (screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen) return true;
        return focusedEditBox(minecraft) != null || findFocused(screen, MultiLineEditBox.class, 0) != null;
    }

    private static EditBox focusedEditBox(Minecraft minecraft) {
        Screen screen = minecraft.screen;
        if (screen == null) return null;
        EditBox box = focusedBox.get();
        if (box != null && focusedBoxScreen == screen && box.canConsumeInput()) return box;
        return findFocused(screen, EditBox.class, 0);
    }

    private static <T extends GuiEventListener> T findFocused(ContainerEventHandler parent, Class<T> type, int depth) {
        for (GuiEventListener child : parent.children()) {
            if (type.isInstance(child) && child.isFocused()) {
                if (!(child instanceof EditBox box) || box.canConsumeInput()) return type.cast(child);
            }
            if (depth < 8 && child instanceof ContainerEventHandler container) {
                T found = findFocused(container, type, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 렌더링용 조회

    /** 이 입력칸에 그릴 조합 중인 글자. 없으면 빈 문자열. */
    public static String preeditFor(EditBox box) {
        if (!available || !ownComposition || preedit.isEmpty() || !box.canConsumeInput()) return "";
        return preedit;
    }

    /** 입력칸 옆에 '한' / 'A' 를 표시할지. */
    public static boolean showIndicator(EditBox box) {
        return available && korean && Boolean.TRUE.equals(textMode) && box.canConsumeInput();
    }

    public static boolean isHangul() {
        return hangul;
    }

    // ---------------------------------------------------------------- 창 메시지

    private static long handleMessage(Pointer window, int msg, long wParam, long lParam) {
        try {
            switch (msg) {
                case Win32.WM_IME_STARTCOMPOSITION -> {
                    ownComposition = focusedEditBox(Minecraft.getInstance()) != null;
                    preedit = "";
                    if (ownComposition) return 0; // 기본 조합 창을 띄우지 않음
                }
                case Win32.WM_IME_COMPOSITION -> {
                    if (ownComposition) {
                        readComposition(window, lParam);
                        return 0;
                    }
                }
                case Win32.WM_IME_ENDCOMPOSITION -> {
                    if (ownComposition) {
                        ownComposition = false;
                        preedit = "";
                        return 0;
                    }
                }
                case Win32.WM_IME_NOTIFY -> {
                    if (wParam == Win32.IMN_SETCONVERSIONMODE || wParam == Win32.IMN_SETOPENSTATUS) {
                        forceHalfShape();
                        hangul = readHangul();
                    }
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            LOGGER.error("IME 메시지 처리 중 오류", t);
        }
        return Win32.User32.INSTANCE.CallWindowProcW(previousProc, window, msg, wParam, lParam);
    }

    private static void readComposition(Pointer window, long flags) {
        Pointer context = Win32.Imm32.INSTANCE.ImmGetContext(window);
        if (context == null) return;
        try {
            if ((flags & Win32.GCS_RESULTSTR) != 0) {
                String result = compositionString(context, Win32.GCS_RESULTSTR);
                if (!result.isEmpty()) typeText(result);
            }
            preedit = (flags & Win32.GCS_COMPSTR) != 0 ? compositionString(context, Win32.GCS_COMPSTR) : "";
        } finally {
            Win32.Imm32.INSTANCE.ImmReleaseContext(window, context);
        }
    }

    private static String compositionString(Pointer context, int index) {
        int bytes = Win32.Imm32.INSTANCE.ImmGetCompositionStringW(context, index, null, 0);
        if (bytes <= 0) return "";
        char[] buffer = new char[bytes / 2];
        int read = Win32.Imm32.INSTANCE.ImmGetCompositionStringW(context, index, buffer, bytes);
        return read <= 0 ? "" : new String(buffer, 0, read / 2);
    }

    /** 완성된 글자를 일반 글자 입력(GLFW char 콜백)과 같은 경로로 넘긴다. */
    private static void typeText(String text) {
        Minecraft minecraft = Minecraft.getInstance();
        long window = minecraft.getWindow().getWindow();
        KeyboardHandlerInvoker keyboard = (KeyboardHandlerInvoker) minecraft.keyboardHandler;
        text.codePoints().forEach(codePoint -> minecraft.execute(() -> keyboard.wagyumon$charTyped(window, codePoint, 0)));
    }

    // ---------------------------------------------------------------- IME 상태

    private static boolean readHangul() {
        Pointer context = Win32.Imm32.INSTANCE.ImmGetContext(hwnd);
        if (context == null) return false;
        try {
            IntByReference conversion = new IntByReference();
            IntByReference sentence = new IntByReference();
            if (!Win32.Imm32.INSTANCE.ImmGetOpenStatus(context)) return false;
            if (!Win32.Imm32.INSTANCE.ImmGetConversionStatus(context, conversion, sentence)) return false;
            return (conversion.getValue() & Win32.IME_CMODE_NATIVE) != 0;
        } finally {
            Win32.Imm32.INSTANCE.ImmReleaseContext(hwnd, context);
        }
    }

    private static void setHangul(boolean on) {
        Pointer context = Win32.Imm32.INSTANCE.ImmGetContext(hwnd);
        if (context == null) return;
        try {
            IntByReference conversion = new IntByReference();
            IntByReference sentence = new IntByReference();
            Win32.Imm32.INSTANCE.ImmSetOpenStatus(context, true);
            if (Win32.Imm32.INSTANCE.ImmGetConversionStatus(context, conversion, sentence)) {
                int mode = on ? conversion.getValue() | Win32.IME_CMODE_NATIVE : conversion.getValue() & ~Win32.IME_CMODE_NATIVE;
                mode &= ~Win32.IME_CMODE_FULLSHAPE;
                Win32.Imm32.INSTANCE.ImmSetConversionStatus(context, mode, sentence.getValue());
            }
        } finally {
            Win32.Imm32.INSTANCE.ImmReleaseContext(hwnd, context);
        }
    }

    /**
     * 전각 모드(Shift+Space, Alt+= 등으로 켜짐)를 끈다. 켜진 채로 두면 영문·숫자·기호가 'ｗｈａｔ' 처럼
     * 전각 문자로 입력되어 명령어도 인식되지 않는다. 마인크래프트 입력에서 전각은 쓸 일이 없으므로 항상 반각으로 고정한다.
     * 바꾼 뒤 다시 오는 IMN_SETCONVERSIONMODE 에서는 비트가 이미 꺼져 있으므로 반복되지 않는다.
     */
    private static void forceHalfShape() {
        Pointer context = Win32.Imm32.INSTANCE.ImmGetContext(hwnd);
        if (context == null) return;
        try {
            IntByReference conversion = new IntByReference();
            IntByReference sentence = new IntByReference();
            if (Win32.Imm32.INSTANCE.ImmGetConversionStatus(context, conversion, sentence)
                    && (conversion.getValue() & Win32.IME_CMODE_FULLSHAPE) != 0) {
                Win32.Imm32.INSTANCE.ImmSetConversionStatus(context, conversion.getValue() & ~Win32.IME_CMODE_FULLSHAPE, sentence.getValue());
            }
        } finally {
            Win32.Imm32.INSTANCE.ImmReleaseContext(hwnd, context);
        }
    }

    private static void cancelComposition() {
        Pointer context = Win32.Imm32.INSTANCE.ImmGetContext(hwnd);
        if (context == null) return;
        try {
            Win32.Imm32.INSTANCE.ImmNotifyIME(context, Win32.NI_COMPOSITIONSTR, Win32.CPS_CANCEL, 0);
        } finally {
            Win32.Imm32.INSTANCE.ImmReleaseContext(hwnd, context);
        }
    }

    private static boolean isKoreanLayout() {
        Pointer layout = Win32.User32.INSTANCE.GetKeyboardLayout(0);
        return layout != null && (Pointer.nativeValue(layout) & 0x3FF) == Win32.LANG_KOREAN;
    }
}
