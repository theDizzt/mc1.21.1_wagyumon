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
    private String orientation = "auto";
    public SignBoardEntity(BlockPos pos, BlockState state) { super(SignBoards.ENTITY, pos, state); }
    public String design() { return design; }
    public String orientation() { return orientation; }
    /** Catalog id of the design shown in this block's orientation (clients fall back to the base design). */
    public String visualId() { return variantId(design, orientation); }
    public static String variantId(String design, String orientation) {
        return switch (orientation) { case "horizontal" -> design + "~h"; case "vertical" -> design + "~v"; default -> design; };
    }
    public void setOrientation(String value) {
        orientation = ORIENTATIONS.contains(value) ? value : "auto"; setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    public void setDesign(String id) {
        design = id; setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries); tag.putString("Design", design); tag.putString("Orientation", orientation);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        String id = tag.getString("Design");
        design = id.isEmpty() || id.length() > 64 ? "default" : id;
        String saved = tag.getString("Orientation");
        orientation = ORIENTATIONS.contains(saved) ? saved : "auto";
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
