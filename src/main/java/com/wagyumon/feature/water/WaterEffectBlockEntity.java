package com.wagyumon.feature.water;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Lets the client tick the effect and caches the emit height between scans. A nozzle edited in the block form
 * ([configured]) also stores its fountain settings; one never edited keeps the fixed look of its block kind,
 * so fountains built before the settings existed look exactly as they did.
 */
public final class WaterEffectBlockEntity extends BlockEntity {
    double originY = Double.NaN;
    static final long NEVER = Long.MIN_VALUE;
    long originCheckedAt = NEVER;

    /** Shapes (form value order = display order). */
    public static final List<String> PATTERNS = List.of("single", "multi", "ring_out", "ring_in", "fan", "dome", "column", "spiral", "musical", "mist");
    /** How the water is pushed out over time, driven by the world clock so nozzles stay in sync. */
    public static final List<String> MOTIONS = List.of("steady", "pulse", "wave", "alternate", "rotate", "jump", "geyser");
    public static final float MIN_HEIGHT = 0.5F, MAX_HEIGHT = 20F;
    public static final float MIN_ANGLE = 15F, MAX_ANGLE = 90F;
    public static final int MIN_JETS = 2, MAX_JETS = 16;
    public static final float MAX_RADIUS = 4F;
    public static final int MIN_POWER = 1, MAX_POWER = 5;
    public static final float MIN_PERIOD = 0.5F, MAX_PERIOD = 30F;

    private boolean configured;
    private String pattern = "single";
    private String motion = "steady";
    private float height = 4.4F;
    private float angle = 90F;
    private float yaw;
    private int jets = 8;
    private float radius = 1F;
    private int power = 2;
    private int color = JetParticleOptions.WATER;
    private boolean rainbow;
    private float period = 4F;

    public WaterEffectBlockEntity(BlockPos pos, BlockState state) {
        super(WaterEffects.ENTITY, pos, state);
        if (state.getBlock() instanceof WaterEffectBlock block) defaults(block.kind());
    }

    /** Form values that match the fixed look of each old nozzle block. */
    private void defaults(WaterEffectBlock.Kind kind) {
        switch (kind) {
            case ARC -> { pattern = "single"; height = 3.5F; angle = 67F; }
            case MULTI -> { pattern = "multi"; height = 4F; angle = 70F; jets = 8; }
            case MUSICAL -> { pattern = "musical"; height = 4.5F; radius = 1.1F; jets = 6; rainbow = true; power = 1; }
            case MIST -> { pattern = "mist"; radius = 0.75F; }
            default -> { pattern = "single"; height = 4.4F; angle = 90F; }
        }
    }

    public boolean configured() { return configured; }
    public String pattern() { return pattern; }
    public String motion() { return motion; }
    public float height() { return height; }
    public float angle() { return angle; }
    public float yaw() { return yaw; }
    public int jets() { return jets; }
    public float radius() { return radius; }
    public int power() { return power; }
    public int color() { return color; }
    public boolean rainbow() { return rainbow; }
    public float period() { return period; }

    /** Values are clamped here as well as checked by the form, so a bad save can never break the emitter. */
    public void apply(String pattern, String motion, float height, float angle, float yaw, int jets, float radius,
            int power, int color, boolean rainbow, float period) {
        set(pattern, motion, height, angle, yaw, jets, radius, power, color, rainbow, period);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    private void set(String pattern, String motion, float height, float angle, float yaw, int jets, float radius,
            int power, int color, boolean rainbow, float period) {
        this.pattern = PATTERNS.contains(pattern) ? pattern : "single";
        this.motion = MOTIONS.contains(motion) ? motion : "steady";
        this.height = Mth.clamp(height, MIN_HEIGHT, MAX_HEIGHT);
        this.angle = Mth.clamp(angle, MIN_ANGLE, MAX_ANGLE);
        this.yaw = Mth.wrapDegrees(yaw);
        this.jets = Mth.clamp(jets, MIN_JETS, MAX_JETS);
        this.radius = Mth.clamp(radius, 0F, MAX_RADIUS);
        this.power = Mth.clamp(power, MIN_POWER, MAX_POWER);
        this.color = color & 0xFFFFFF;
        this.rainbow = rainbow;
        this.period = Mth.clamp(period, MIN_PERIOD, MAX_PERIOD);
        this.configured = true;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!configured) return;
        CompoundTag f = new CompoundTag();
        f.putString("Pattern", pattern);
        f.putString("Motion", motion);
        f.putFloat("Height", height);
        f.putFloat("Angle", angle);
        f.putFloat("Yaw", yaw);
        f.putInt("Jets", jets);
        f.putFloat("Radius", radius);
        f.putInt("Power", power);
        f.putInt("Color", color);
        f.putBoolean("Rainbow", rainbow);
        f.putFloat("Period", period);
        tag.put("Fountain", f);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("Fountain")) return;
        CompoundTag f = tag.getCompound("Fountain");
        set(f.getString("Pattern"), f.getString("Motion"), f.getFloat("Height"), f.getFloat("Angle"), f.getFloat("Yaw"),
                f.getInt("Jets"), f.getFloat("Radius"), f.getInt("Power"), f.getInt("Color"), f.getBoolean("Rainbow"), f.getFloat("Period"));
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
