package com.wagyumon.client.mixin;

import com.wagyumon.client.ime.ImeController;
import java.util.function.BiFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 조합 중인 한글을 입력칸 안에 그리고, 입력칸 옆에 한/영 상태를 표시한다.
 *
 * 조합 문자열은 렌더링하는 동안만 value 에 끼워 넣었다가 RETURN 에서 되돌린다.
 * 필드를 직접 바꾸므로 responder(채팅 자동완성 등)나 filter 는 호출되지 않는다.
 */
@Mixin(EditBox.class)
public abstract class EditBoxImeMixin extends AbstractWidget {
    @Unique
    private static final BiFunction<String, Integer, FormattedCharSequence> PLAIN = (text, start) -> FormattedCharSequence.forward(text, Style.EMPTY);

    @Shadow @Final private Font font;
    @Shadow private String value;
    @Shadow private int displayPos;
    @Shadow private int cursorPos;
    @Shadow private int highlightPos;
    @Shadow private String suggestion;
    @Shadow private boolean bordered;
    @Shadow private int textColor;
    @Shadow private BiFunction<String, Integer, FormattedCharSequence> formatter;

    @Shadow public abstract boolean canConsumeInput();
    @Shadow public abstract int getInnerWidth();
    @Shadow private void scrollTo(int position) {}

    @Unique private boolean wagyumon$composing;
    @Unique private String wagyumon$value;
    @Unique private int wagyumon$displayPos;
    @Unique private int wagyumon$cursorPos;
    @Unique private int wagyumon$highlightPos;
    @Unique private String wagyumon$suggestion;
    @Unique private BiFunction<String, Integer, FormattedCharSequence> wagyumon$formatter;
    @Unique private int wagyumon$preeditStart;
    @Unique private int wagyumon$preeditEnd;

    private EditBoxImeMixin(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    @Inject(method = "setFocused", at = @At("TAIL"))
    private void wagyumon$onFocus(boolean focused, CallbackInfo ci) {
        if (focused) ImeController.onEditBoxFocused((EditBox) (Object) this);
        ImeController.update(Minecraft.getInstance());
    }

    @Inject(method = "renderWidget", at = @At("HEAD"))
    private void wagyumon$beginPreedit(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        String preedit = ImeController.preeditFor((EditBox) (Object) this);
        if (preedit.isEmpty()) return;

        wagyumon$composing = true;
        wagyumon$value = value;
        wagyumon$displayPos = displayPos;
        wagyumon$cursorPos = cursorPos;
        wagyumon$highlightPos = highlightPos;
        wagyumon$suggestion = suggestion;
        wagyumon$formatter = formatter;

        // 선택 영역이 있으면 조합 글자가 그 자리를 대신한다 (확정되면 insertText 가 실제로 그렇게 처리).
        int start = Mth.clamp(Math.min(cursorPos, highlightPos), 0, value.length());
        int end = Mth.clamp(Math.max(cursorPos, highlightPos), 0, value.length());
        value = value.substring(0, start) + preedit + value.substring(end);
        wagyumon$preeditStart = start;
        wagyumon$preeditEnd = start + preedit.length();
        cursorPos = highlightPos = wagyumon$preeditEnd;
        displayPos = Math.min(displayPos, value.length());
        suggestion = null;
        formatter = PLAIN; // 명령어 색칠은 원래 문자열 기준이라 조합 중에는 평문으로 그린다
        scrollTo(cursorPos);
    }

    @Inject(method = "renderWidget", at = @At("RETURN"))
    private void wagyumon$endPreedit(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (!visible) return;
        int textX = bordered ? getX() + 4 : getX();
        int textY = bordered ? getY() + (height - 8) / 2 : getY();

        if (wagyumon$composing) {
            // 조합 중인 글자 밑줄
            int from = Math.max(wagyumon$preeditStart, displayPos);
            int to = Math.max(wagyumon$preeditEnd, from);
            int x1 = textX + font.width(value.substring(displayPos, from));
            int x2 = Math.min(textX + font.width(value.substring(displayPos, to)), textX + getInnerWidth());
            if (x2 > x1) graphics.fill(x1, textY + 9, x2, textY + 10, 0xFF000000 | textColor);

            value = wagyumon$value;
            displayPos = wagyumon$displayPos;
            cursorPos = wagyumon$cursorPos;
            highlightPos = wagyumon$highlightPos;
            suggestion = wagyumon$suggestion;
            formatter = wagyumon$formatter;
            wagyumon$composing = false;
            wagyumon$value = null;
            wagyumon$suggestion = null;
            wagyumon$formatter = null;
        }

        if (ImeController.showIndicator((EditBox) (Object) this)) {
            boolean hangul = ImeController.isHangul();
            String label = hangul ? "한" : "A";
            int labelWidth = font.width(label);
            // 오른쪽 바깥에 자리가 있으면 바깥에, 없으면(채팅창처럼 화면 끝까지 닿는 칸) 안쪽 오른쪽 끝에
            int x = getX() + getWidth() + 4;
            if (x + labelWidth + 2 > graphics.guiWidth()) x = getX() + getWidth() - labelWidth - (bordered ? 5 : 3);
            graphics.fill(x - 2, textY - 1, x + labelWidth + 2, textY + 9, 0xB0000000);
            graphics.drawString(font, label, x, textY, hangul ? 0xFFFFD25A : 0xFFB0B0B0, false);
        }
    }
}
