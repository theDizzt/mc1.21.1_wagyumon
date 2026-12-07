package com.wagyumon.feature.statue;

import com.wagyumon.feature.water.FountainEmitter;
import com.wagyumon.feature.water.JetParticleOptions;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Everything a statue shows is stored here and synced to clients; the Pokémon model itself is
 * drawn by the client renderer. Fountain statues add a water jet from a configurable mouth point.
 */
public final class StatueBlockEntity extends BlockEntity {
    public static final List<String> POSES = List.of("stand", "walk", "sleep", "hover", "fly", "float", "swim", "glide");
    public static final List<String> MATERIALS = List.of("natural", "stone", "marble", "gold", "bronze", "jade", "obsidian");

    private String species = "cobblemon:pikachu";
    private String aspects = "";
    private String pose = "stand";
    private String material = "stone";
    private float scale = 1F, yaw, pitch, roll, offsetX, offsetY, offsetZ;
    private boolean animated;
    private boolean autoGround = true;
    private boolean jet;
    /** Extra jet offset from the measured mouth, statue-relative (x = right, y = up, z = forward). */
    private float jetX, jetY, jetZ, jetPitch = 60F, jetPower = 0.45F;
    private boolean initialized;
    /** Version 2: offsets became statue-relative and jets start at the measured mouth. */
    private static final int DATA_VERSION = 2;
    /** Client-only: mouth position relative to the block corner, measured by the renderer (NaN = unknown). */
    private float mouthX = Float.NaN, mouthY = Float.NaN, mouthZ = Float.NaN;

    public StatueBlockEntity(BlockPos pos, BlockState state) { super(Statues.ENTITY, pos, state); }

    /** Fills block-specific defaults once, when first placed (never overwrites saved data). */
    void applyPreset(StatueBlock.Preset preset, float placedYaw) {
        if (initialized) return;
        initialized = true;
        yaw = placedYaw;
        presetValues(preset);
        sync();
    }
    /**
     * Values checked offline against the real models: Magikarp stands on its tail fin (pitched up,
     * shifted forward so the tail sits over the pedestal) and spouts upward; Rayquaza's coil rests on
     * the pedestal and it spouts forward in an arc.
     */
    private void presetValues(StatueBlock.Preset preset) {
        offsetX = offsetY = offsetZ = 0F; roll = 0F; jetX = jetY = jetZ = 0F; autoGround = true;
        switch (preset) {
            case STATUE -> { }
            case MAGIKARP -> {
                species = "cobblemon:magikarp"; pose = "swim"; scale = 1.6F; pitch = 70F; offsetZ = 0.6F;
                jet = true; jetPitch = 85F; jetPower = 0.42F;
            }
            case RAYQUAZA -> {
                species = "cobblemon:rayquaza"; pose = "stand"; material = "jade"; scale = 0.45F; pitch = 0F;
                jet = true; jetPitch = 15F; jetPower = 0.4F;
            }
        }
    }

    public String species() { return species; }
    public String aspects() { return aspects; }
    public String pose() { return pose; }
    public String material() { return material; }
    public float scale() { return scale; }
    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
    public float roll() { return roll; }
    public float offsetX() { return offsetX; }
    public float offsetY() { return offsetY; }
    public float offsetZ() { return offsetZ; }
    public boolean animated() { return animated; }
    public boolean autoGround() { return autoGround; }
    public boolean jet() { return jet; }
    public float jetX() { return jetX; }
    public float jetY() { return jetY; }
    public float jetZ() { return jetZ; }
    public float jetPitch() { return jetPitch; }
    public float jetPower() { return jetPower; }

    public static boolean validSpecies(String value) { return value.matches("[a-z0-9_.-]{1,32}:[a-z0-9_./-]{1,64}"); }
    public static boolean validAspects(String value) { return value.matches("[a-z0-9_=,-]{0,160}"); }

    public void setSpecies(String value) { species = value; sync(); }
    public void setAspects(String value) { aspects = value; sync(); }
    public void setPose(String value) { pose = value; sync(); }
    public void setMaterial(String value) { material = value; sync(); }
    public void setScale(float value) { scale = Mth.clamp(value, 0.05F, 16F); sync(); }
    public void setRotation(float yaw, float pitch, float roll) {
        this.yaw = Mth.wrapDegrees(yaw); this.pitch = Mth.clamp(pitch, -180F, 180F); this.roll = Mth.clamp(roll, -180F, 180F); sync();
    }
    public void setOffset(float x, float y, float z) {
        offsetX = Mth.clamp(x, -8F, 8F); offsetY = Mth.clamp(y, -8F, 8F); offsetZ = Mth.clamp(z, -8F, 8F); sync();
    }
    public void setAnimated(boolean value) { animated = value; sync(); }
    public void setJet(boolean value) { jet = value; sync(); }
    public void setAutoGround(boolean value) { autoGround = value; sync(); }
    /** Called by the client renderer each frame; never saved or synced. */
    public void setMouth(float x, float y, float z) { mouthX = x; mouthY = y; mouthZ = z; }
    public void setJetOrigin(float x, float y, float z) {
        jetX = Mth.clamp(x, -16F, 16F); jetY = Mth.clamp(y, -16F, 16F); jetZ = Mth.clamp(z, -16F, 16F); sync();
    }
    public void setJetAim(float pitch, float power) { jetPitch = Mth.clamp(pitch, -90F, 90F); jetPower = Mth.clamp(power, 0F, 1.5F); sync(); }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** Client tick: the jet starts at the mouth the renderer measured (no jet until it has been drawn once). */
    static void clientTick(Level level, BlockPos pos, BlockState state, StatueBlockEntity statue) {
        if (!statue.jet || statue.jetPower <= 0F || Float.isNaN(statue.mouthY) || !FountainEmitter.nearViewer(pos)) return;
        float radians = statue.yaw * Mth.DEG_TO_RAD;
        double forwardX = -Mth.sin(radians), forwardZ = Mth.cos(radians);
        double rightX = -forwardZ, rightZ = forwardX;
        double x = pos.getX() + statue.mouthX + rightX * statue.jetX + forwardX * statue.jetZ;
        double y = pos.getY() + statue.mouthY + statue.jetY;
        double z = pos.getZ() + statue.mouthZ + rightZ * statue.jetX + forwardZ * statue.jetZ;
        FountainEmitter.aimed(level, level.getRandom(), x, y, z, statue.yaw, statue.jetPitch, statue.jetPower, 2,
                JetParticleOptions.WATER, 0.2F);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Initialized", initialized);
        tag.putInt("Version", DATA_VERSION);
        tag.putBoolean("AutoGround", autoGround);
        tag.putString("Species", species);
        tag.putString("Aspects", aspects);
        tag.putString("Pose", pose);
        tag.putString("Material", material);
        tag.putFloat("Scale", scale);
        tag.putFloat("Yaw", yaw); tag.putFloat("Pitch", pitch); tag.putFloat("Roll", roll);
        tag.putFloat("OffsetX", offsetX); tag.putFloat("OffsetY", offsetY); tag.putFloat("OffsetZ", offsetZ);
        tag.putBoolean("Animated", animated);
        tag.putBoolean("Jet", jet);
        tag.putFloat("JetX", jetX); tag.putFloat("JetY", jetY); tag.putFloat("JetZ", jetZ);
        tag.putFloat("JetPitch", jetPitch); tag.putFloat("JetPower", jetPower);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("Species")) return;
        initialized = tag.getBoolean("Initialized");
        String savedSpecies = tag.getString("Species");
        species = validSpecies(savedSpecies) ? savedSpecies : "cobblemon:pikachu";
        String savedAspects = tag.getString("Aspects");
        aspects = validAspects(savedAspects) ? savedAspects : "";
        String savedPose = tag.getString("Pose").toLowerCase(Locale.ROOT);
        pose = POSES.contains(savedPose) ? savedPose : "stand";
        String savedMaterial = tag.getString("Material");
        material = MATERIALS.contains(savedMaterial) ? savedMaterial : "stone";
        scale = Mth.clamp(finite(tag.getFloat("Scale"), 1F), 0.05F, 16F);
        yaw = Mth.wrapDegrees(finite(tag.getFloat("Yaw"), 0F));
        pitch = Mth.clamp(finite(tag.getFloat("Pitch"), 0F), -180F, 180F);
        roll = Mth.clamp(finite(tag.getFloat("Roll"), 0F), -180F, 180F);
        offsetX = Mth.clamp(finite(tag.getFloat("OffsetX"), 0F), -8F, 8F);
        offsetY = Mth.clamp(finite(tag.getFloat("OffsetY"), 0F), -8F, 8F);
        offsetZ = Mth.clamp(finite(tag.getFloat("OffsetZ"), 0F), -8F, 8F);
        animated = tag.getBoolean("Animated");
        jet = tag.getBoolean("Jet");
        jetX = Mth.clamp(finite(tag.getFloat("JetX"), 0F), -16F, 16F);
        jetY = Mth.clamp(finite(tag.getFloat("JetY"), 1F), -16F, 16F);
        jetZ = Mth.clamp(finite(tag.getFloat("JetZ"), 0F), -16F, 16F);
        jetPitch = Mth.clamp(finite(tag.getFloat("JetPitch"), 60F), -90F, 90F);
        jetPower = Mth.clamp(finite(tag.getFloat("JetPower"), 0.45F), 0F, 1.5F);
        autoGround = !tag.contains("AutoGround") || tag.getBoolean("AutoGround");
        if (tag.getInt("Version") < DATA_VERSION) {
            // Old offsets were world-space guesses; fountains get the measured defaults, statues keep their pose.
            if (getBlockState().getBlock() instanceof StatueBlock block && block.preset() != StatueBlock.Preset.STATUE) {
                presetValues(block.preset());
            } else {
                offsetX = offsetY = offsetZ = 0F; jetX = jetY = jetZ = 0F;
            }
            setChanged();
        }
    }
    private static float finite(float value, float fallback) { return Float.isFinite(value) ? value : fallback; }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
