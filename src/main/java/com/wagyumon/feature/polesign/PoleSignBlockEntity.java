package com.wagyumon.feature.polesign;

import java.util.List;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class PoleSignBlockEntity extends BlockEntity {
    public static final int MAX_BANNERS = 32;
    public static final ResourceLocation REFERENCE_POSTER = ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/polesign/reference_poster.png");
    private String number = "01";
    private int intervalSeconds = 15;
    private boolean folderImages = true;
    private List<ResourceLocation> banners = defaults();
    /** How one ad gives way to the next: fade | slide | flip | none. Drawn by the client from the world clock. */
    public static final List<String> TRANSITIONS = List.of("fade", "slide", "flip", "none");
    private String transition = "fade";

    public PoleSignBlockEntity(BlockPos pos, BlockState state) { super(PoleSigns.ENTITY, pos, state); }
    private static List<ResourceLocation> defaults() {
        return List.of(REFERENCE_POSTER, ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/polesign/banner_1.png"),
                ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/polesign/banner_2.png"),
                ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/polesign/banner_3.png"));
    }
    public String number() { return number; }
    public int intervalSeconds() { return intervalSeconds; }
    public boolean usesFolderImages() { return folderImages; }
    public List<ResourceLocation> banners() { return banners; }
    public ResourceLocation banner(long gameTime) { return bannerAt(gameTime / (intervalSeconds * 20L)); }
    /** The ad shown in the given rotation slot (slot = game time / interval). */
    public ResourceLocation bannerAt(long slot) { return banners.get((int) Math.floorMod(slot, (long) banners.size())); }
    public String transition() { return transition; }
    public void setTransition(String value) { transition = TRANSITIONS.contains(value) ? value : "fade"; sync(); }
    public void setNumber(String value) { number = value; sync(); }
    public void setInterval(int value) { intervalSeconds = Math.clamp(value, 1, 86400); sync(); }
    public void setBanners(List<ResourceLocation> value) { banners = List.copyOf(value); folderImages = false; sync(); }
    public void resetBanners() { banners = defaults(); folderImages = true; sync(); }
    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Number", number);
        tag.putInt("IntervalSeconds", intervalSeconds);
        tag.putBoolean("FolderImages", folderImages);
        tag.putString("Transition", transition);
        ListTag list = new ListTag();
        banners.forEach(id -> list.add(StringTag.valueOf(id.toString())));
        tag.put("Banners", list);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        String savedNumber = tag.getString("Number");
        number = savedNumber.matches("[0-9]{1,3}") ? savedNumber : "01";
        intervalSeconds = tag.contains("IntervalSeconds") ? Math.clamp(tag.getInt("IntervalSeconds"), 1, 86400) : 15;
        folderImages = !tag.contains("FolderImages") || tag.getBoolean("FolderImages");
        String savedTransition = tag.getString("Transition");
        transition = TRANSITIONS.contains(savedTransition) ? savedTransition : "fade";
        ListTag list = tag.getList("Banners", Tag.TAG_STRING);
        List<ResourceLocation> loaded = new ArrayList<>();
        for (int i = 0; i < Math.min(list.size(), MAX_BANNERS); i++) {
            ResourceLocation id = ResourceLocation.tryParse(list.getString(i));
            if (id != null && validTexture(id)) loaded.add(id);
        }
        banners = loaded.isEmpty() ? defaults() : List.copyOf(loaded);
    }
    public static boolean validTexture(ResourceLocation id) {
        return id.getPath().startsWith("textures/") && id.getPath().endsWith(".png") && !id.getPath().contains("..");
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
