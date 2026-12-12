package com.wagyumon.feature.gatedisplay;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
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
    /** Automatic information slides, in display order: road (region), weather, a tip, an information-security notice. */
    public static final List<String> INFO_KINDS = List.of("road", "weather", "tip", "security");
    public static final int MIN_INTERVAL = 3, MAX_INTERVAL = 60, DEFAULT_INTERVAL = 8;
    /** Separates the server-made information slides in [live]. */
    public static final String SLIDE_SEPARATOR = "\u001F";
    /** Panels loaded in server levels (GateDisplayInfoModule refreshes their information slides). Server thread only. */
    private static final Set<GateDisplayEntity> SERVER_LOADED = Collections.newSetFromMap(new WeakHashMap<>());

    private String text = DEFAULT_TEXT;
    private int color = 0xFFB020;
    /** LED dots per second (16 dots = 1 block). */
    private int speed = 24;
    private String scroll = "auto";
    /** Enabled [INFO_KINDS], comma separated; empty = only the fixed text (no slides). */
    private String info = "";
    /** Seconds a slide that does not scroll stays on the display. */
    private int interval = DEFAULT_INTERVAL;
    /** Information slides made by the server (not saved, sent to clients only). */
    private String live = "";

    public GateDisplayEntity(BlockPos pos, BlockState state) { super(GateDisplays.ENTITY, pos, state); }

    public String text() { return text; }
    public int color() { return color; }
    public int speed() { return speed; }
    public String scroll() { return scroll; }
    public String info() { return info; }
    public int interval() { return interval; }
    public String live() { return live; }
    public boolean showsInfo(String kind) { return !info.isEmpty() && List.of(info.split(",")).contains(kind); }

    public static List<GateDisplayEntity> serverLoaded() { return new ArrayList<>(SERVER_LOADED); }

    /** Only known kinds, in [INFO_KINDS] order. */
    public static String cleanInfo(String value) {
        List<String> parts = List.of(value == null ? new String[0] : value.split(","));
        List<String> kept = new ArrayList<>();
        for (String kind : INFO_KINDS) if (parts.contains(kind)) kept.add(kind);
        return String.join(",", kept);
    }

    public void applyInfo(String info, int interval) {
        this.info = cleanInfo(info);
        this.interval = Math.clamp(interval, MIN_INTERVAL, MAX_INTERVAL);
        if (this.info.isEmpty()) live = "";
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Server: new information slides; sent to clients only when they changed (not saved with the chunk). */
    public void setLive(String value) {
        String next = value == null ? "" : value;
        if (next.equals(live)) return;
        live = next;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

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
    public void copyFrom(GateDisplayEntity other) {
        live = other.live;
        applyInfo(other.info, other.interval);
        apply(other.text, other.color, other.speed, other.scroll);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Text", text);
        tag.putInt("Color", color);
        tag.putInt("Speed", speed);
        tag.putString("Scroll", scroll);
        tag.putString("Info", info);
        tag.putInt("Interval", interval);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        text = tag.contains("Text") ? clean(tag.getString("Text")) : DEFAULT_TEXT;
        color = tag.contains("Color") ? tag.getInt("Color") & 0xFFFFFF : 0xFFB020;
        speed = tag.contains("Speed") ? Math.clamp(tag.getInt("Speed"), MIN_SPEED, MAX_SPEED) : 24;
        String saved = tag.getString("Scroll");
        scroll = SCROLLS.contains(saved) ? saved : "auto";
        info = cleanInfo(tag.getString("Info"));
        interval = tag.contains("Interval") ? Math.clamp(tag.getInt("Interval"), MIN_INTERVAL, MAX_INTERVAL) : DEFAULT_INTERVAL;
        // "Live" is only in the client update tag; a chunk loaded from disk starts empty until the server refreshes it.
        live = tag.getString("Live");
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        if (!live.isEmpty()) tag.putString("Live", live);
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    // Panels appearing or disappearing change the shape of displays: drop cached layouts.
    @Override public void setLevel(Level level) {
        super.setLevel(level);
        GateDisplayLayout.changed();
        if (!level.isClientSide) SERVER_LOADED.add(this);
    }
    @Override public void setRemoved() { super.setRemoved(); GateDisplayLayout.changed(); SERVER_LOADED.remove(this); }
}
