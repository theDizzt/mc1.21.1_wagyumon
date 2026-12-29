package com.wagyumon.feature.signboard;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class SignBoardEntity extends BlockEntity {
    /** auto = the design as written; horizontal/vertical pick the re-shaped variant the server generates. */
    public static final java.util.List<String> ORIENTATIONS = java.util.List.of("auto", "horizontal", "vertical");
    private String design = "default";
    private SignBoardLibrary.Spec local;
    private CompoundTag template;
    private String localId;
    private float offsetX, offsetY, offsetZ;
    public float offsetX() { return offsetX; }
    public float offsetY() { return offsetY; }
    public float offsetZ() { return offsetZ; }
    private static float offset(float value) {
        return Float.isFinite(value) && Math.abs(value) <= 1f ? value : 0f;
    }
    public void setLocal(SignBoardLibrary.Spec spec, String direction, String mode, int color,
                         float x, float y, float z) {
        offsetX = offset(x);
        offsetY = offset(y);
        offsetZ = offset(z);
        setLocal(spec, direction, mode, color);
    }
    public SignBoardLibrary.Spec localSpec() { return local; }
    public void setLocal(SignBoardLibrary.Spec spec, String direction, String mode, int color) {
        local = spec;
        design = spec.getId();
        orientation = direction;
        localId = null;
        setBoard(mode, color);
    }
    private String orientation = "auto";
    /** Per-block backing board: design = as the design says, on / off override it. */
    public static final java.util.List<String> BOARD_MODES = java.util.List.of("design", "on", "off");
    private String board = "design";
    /** Per-block board colour 0xRRGGBB, or -1 to use the design's. */
    private int boardColor = -1;
    public SignBoardEntity(BlockPos pos, BlockState state) { super(SignBoards.ENTITY, pos, state); }
    public String design() { return design; }
    public String orientation() { return orientation; }
    public String board() { return board; }
    public int boardColor() { return boardColor; }
    public void setBoard(String mode, int color) {
        board = BOARD_MODES.contains(mode) ? mode : "design";
        boardColor = color < 0 ? -1 : color & 0xFFFFFF;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    /** Catalog id of the design shown in this block's orientation (clients fall back to the base design). */
    public String visualId() {
        if (local == null) return variantId(design, orientation);
        if (localId == null) localId = SignBoardData.INSTANCE.visualKey(local, orientation);
        return localId;
    }
    public static String variantId(String design, String orientation) {
        return switch (orientation) { case "horizontal" -> design + "~h"; case "vertical" -> design + "~v"; default -> design; };
    }
    public void setOrientation(String value) {
        localId = null;
        orientation = ORIENTATIONS.contains(value) ? value : "auto"; setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    public void setDesign(String id) {
        local = null; localId = null;
        design = id; setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries); tag.putString("Design", design); tag.putString("Orientation", orientation);
        tag.putString("Board", board); tag.putInt("BoardColor", boardColor);
        tag.putFloat("OffsetX", offsetX);
        tag.putFloat("OffsetY", offsetY);
        tag.putFloat("OffsetZ", offsetZ);
        if (local != null) {
            tag.put("Style", SignBoardData.INSTANCE.style(local));
            tag.putString("Text", local.getText());
        }
    }
    @Override public void removeComponentsFromTag(CompoundTag tag) {
        super.removeComponentsFromTag(tag);
        if (local == null && template != null) tag.put("Template", template.copy());
        SignBoardData.pick(tag);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        offsetX = offset(tag.getFloat("OffsetX"));
        offsetY = offset(tag.getFloat("OffsetY"));
        offsetZ = offset(tag.getFloat("OffsetZ"));
        String id = tag.getString("Design");
        design = id.isEmpty() || id.length() > 64 ? "default" : id;
        localId = null;
        template = tag.contains("Template") ? tag.getCompound("Template").copy() : null;
        local = tag.contains("Style") ? SignBoardData.INSTANCE.read(design, tag.getString("Text"), tag.getCompound("Style")) : null;
        String saved = tag.getString("Orientation");
        orientation = ORIENTATIONS.contains(saved) ? saved : "auto";
        String savedBoard = tag.getString("Board");
        board = BOARD_MODES.contains(savedBoard) ? savedBoard : "design";
        boardColor = tag.contains("BoardColor") ? tag.getInt("BoardColor") : -1;
        if (boardColor < -1) boardColor = -1;
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = saveWithoutMetadata(registries);
        if (local == null) {
            var spec = SignBoardLibrary.INSTANCE.spec(design);
            if (spec != null) tag.put("Template", SignBoardData.INSTANCE.template(spec));
        }
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
