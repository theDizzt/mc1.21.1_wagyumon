package com.wagyumon.feature.gatedisplay;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Settings of one panel. Every panel of a display holds the same settings (the editor writes all of them, and a new
 * panel copies its neighbour); the client draws the display from its leader panel (see GateDisplayLayout.leader).
 */
public final class GateDisplayEntity extends BlockEntity {
    public static final String DEFAULT_TEXT = "회화 지방 ▶ 1번 도로 방면";
    public static final int MAX_TEXT = 256, MAX_LINES = 8, MIN_SPEED = 1, MAX_SPEED = 120;
    /** auto: scroll only when the text is wider than the display | always | off (centred, cut off when too long). */
    public static final List<String> SCROLLS = List.of("auto", "always", "off");

    private String text = DEFAULT_TEXT;
    private int color = 0xFFB020;
    /** LED dots per second (16 dots = 1 block). */
    private int speed = 24;
    private String scroll = "auto";

    public GateDisplayEntity(BlockPos pos, BlockState state) { super(GateDisplays.ENTITY, pos, state); }

    public String text() { return text; }
    public int color() { return color; }
    public int speed() { return speed; }
    public String scroll() { return scroll; }

    /** Keeps printable characters and line breaks, at most [MAX_LINES] lines and [MAX_TEXT] characters. */
    public static String clean(String value) {
        StringBuilder out = new StringBuilder();
        int lines = 1;
        for (int i = 0; i < value.length() && out.length() < MAX_TEXT; i++) {
            char c = value.charAt(i);
            if (c == '\n') { if (++lines > MAX_LINES) break; out.append(c); }
            else if (c == '\t') out.append(' ');
            else if (!Character.isISOControl(c)) out.append(c);
        }
        return out.toString();
    }

    public void apply(String text, int color, int speed, String scroll) {
        this.text = clean(text);
        this.color = color & 0xFFFFFF;
        this.speed = Math.clamp(speed, MIN_SPEED, MAX_SPEED);
        this.scroll = SCROLLS.contains(scroll) ? scroll : "auto";
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    public void copyFrom(GateDisplayEntity other) { apply(other.text, other.color, other.speed, other.scroll); }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Text", text);
        tag.putInt("Color", color);
        tag.putInt("Speed", speed);
        tag.putString("Scroll", scroll);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        text = tag.contains("Text") ? clean(tag.getString("Text")) : DEFAULT_TEXT;
        color = tag.contains("Color") ? tag.getInt("Color") & 0xFFFFFF : 0xFFB020;
        speed = tag.contains("Speed") ? Math.clamp(tag.getInt("Speed"), MIN_SPEED, MAX_SPEED) : 24;
        String saved = tag.getString("Scroll");
        scroll = SCROLLS.contains(saved) ? saved : "auto";
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    // Panels appearing or disappearing change the shape of displays: drop cached layouts.
    @Override public void setLevel(Level level) { super.setLevel(level); GateDisplayLayout.changed(); }
    @Override public void setRemoved() { super.setRemoved(); GateDisplayLayout.changed(); }
}
