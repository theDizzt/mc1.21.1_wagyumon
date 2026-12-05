package com.wagyumon.client.mixin;

import com.wagyumon.client.font.SmoothGlyph;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BakedGlyph.class)
public abstract class BakedGlyphMixin implements SmoothGlyph {
    @Unique private boolean wagyumon$smooth;

    @Override public boolean wagyumon$isSmooth() { return wagyumon$smooth; }
    @Override public void wagyumon$setSmooth(boolean smooth) { wagyumon$smooth = smooth; }
}
