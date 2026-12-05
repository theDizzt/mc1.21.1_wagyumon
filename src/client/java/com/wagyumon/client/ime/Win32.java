package com.wagyumon.client.ime;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * IME 제어에 필요한 Win32 함수 (JNA). Minecraft 가 JNA 를 기본 포함하므로 추가 의존성이 없다.
 * Windows 에서만 로드해야 한다 (다른 OS 에서 클래스를 건드리면 라이브러리 로드에 실패).
 */
final class Win32 {
    private Win32() {}

    static final int GWLP_WNDPROC = -4;

    static final int WM_IME_STARTCOMPOSITION = 0x010D;
    static final int WM_IME_ENDCOMPOSITION = 0x010E;
    static final int WM_IME_COMPOSITION = 0x010F;
    static final int WM_IME_NOTIFY = 0x0282;

    static final int GCS_COMPSTR = 0x0008;
    static final int GCS_RESULTSTR = 0x0800;
    static final int IMN_SETCONVERSIONMODE = 0x0006;
    static final int IMN_SETOPENSTATUS = 0x0008;
    static final int IACE_DEFAULT = 0x0010;
    static final int IME_CMODE_NATIVE = 0x0001; // 한국어 IME 에서는 한글 모드
    static final int IME_CMODE_FULLSHAPE = 0x0008; // 전각(ａｂｃ) 모드
    static final int NI_COMPOSITIONSTR = 0x0015;
    static final int CPS_CANCEL = 0x0004;
    static final int LANG_KOREAN = 0x12;

    interface WndProc extends StdCallLibrary.StdCallCallback {
        long callback(Pointer hwnd, int msg, long wParam, long lParam);
    }

    interface User32 extends StdCallLibrary {
        User32 INSTANCE = Native.load("user32", User32.class);

        Pointer SetWindowLongPtrW(Pointer hwnd, int index, WndProc proc);

        long CallWindowProcW(Pointer prevProc, Pointer hwnd, int msg, long wParam, long lParam);

        Pointer GetKeyboardLayout(int threadId);
    }

    interface Imm32 extends StdCallLibrary {
        Imm32 INSTANCE = Native.load("imm32", Imm32.class);

        Pointer ImmGetContext(Pointer hwnd);

        boolean ImmReleaseContext(Pointer hwnd, Pointer himc);

        boolean ImmAssociateContextEx(Pointer hwnd, Pointer himc, int flags);

        boolean ImmGetOpenStatus(Pointer himc);

        boolean ImmSetOpenStatus(Pointer himc, boolean open);

        boolean ImmGetConversionStatus(Pointer himc, IntByReference conversion, IntByReference sentence);

        boolean ImmSetConversionStatus(Pointer himc, int conversion, int sentence);

        /** 반환값과 bufferBytes 는 바이트 단위 (UTF-16 이므로 글자 수 x2). */
        int ImmGetCompositionStringW(Pointer himc, int index, char[] buffer, int bufferBytes);

        boolean ImmNotifyIME(Pointer himc, int action, int index, int value);
    }
}
