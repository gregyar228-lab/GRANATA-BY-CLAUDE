package com.grenademod.entity;

import com.grenademod.registry.ModEntities;
import com.grenademod.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A thrown fragmentation grenade: bounces off walls, rolls on the ground and explodes when the fuse burns out.
 * The explosion sends out a few hundred fragments in random directions. Every fragment flies in a straight line
 * and stops at the first solid block, so cover really protects.
 */
public class GrenadeEntity extends ThrowableItemProjectile {
    public static final int DEFAULT_FUSE = 80;           // 4 seconds

    private static final int FRAGMENTS = 260;
    private static final double FRAGMENT_RANGE = 14.0D;
    private static final float FRAGMENT_DAMAGE = 3.0F;
    private static final double BLAST_RADIUS = 4.5D;
    private static final float BLAST_DAMAGE = 14.0F;
    private static final double PUSH_RADIUS = 6.0D;
    private static final float MAX_TOTAL_DAMAGE = 40.0F;

    private int fuse = DEFAULT_FUSE;
    private boolean resting;

    public GrenadeEntity(EntityType<? extends GrenadeEntity> type, Level level) {
        super(type, level);
    }

    public GrenadeEntity(Level level, LivingEntity owner) {
        super(ModEntities.GRENADE.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.GRENADE.get();
    }

    public void setFuse(int ticks) {
        this.fuse = ticks;
    }

    @Override
    protected float getGravity() {
        return 0.05F;
    }

    // ------------------------------------------------------------------
    // Flight, bouncing, rolling
    // ------------------------------------------------------------------

    @Override
    public void tick() {
        this.resting = false;
        super.tick();

        if (this.resting) {
            // Rolling friction on the ground.
            Vec3 v = this.getDeltaMovement();
            this.setDeltaMovement(v.x * 0.82D, v.y, v.z * 0.82D);
        }

        if (this.level().isClientSide) {
            // Smoke from the fuse.
            this.level().addParticle(ParticleTypes.SMOKE, this.getX(), this.getY() + 0.15D, this.getZ(), 0.0D, 0.02D, 0.0D);
            if (this.tickCount % 3 == 0) {
                this.level().addParticle(ParticleTypes.CRIT, this.getX(), this.getY() + 0.15D, this.getZ(), 0.0D, 0.05D, 0.0D);
            }
            return;
        }

        this.fuse--;
        if (this.fuse > 0 && this.fuse <= 20 && this.fuse % 5 == 0) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.NOTE_BLOCK_HAT.get(), SoundSource.NEUTRAL, 0.6F, 1.9F);
        }
        if (this.fuse <= 0) {
            this.explode();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        Vec3 normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        Vec3 v = this.getDeltaMovement();
        double vn = v.dot(normal);
        if (vn >= 0.0D) {
            return;
        }
        Vec3 normalPart = normal.scale(vn);
        Vec3 tangent = v.subtract(normalPart);
        // Lose some energy: slide with friction, bounce back with less speed.
        Vec3 bounced = tangent.scale(0.78D).subtract(normalPart.scale(0.45D));
        if (-vn < 0.22D && normal.y > 0.5D) {
            bounced = new Vec3(bounced.x, 0.0D, bounced.z);
            this.resting = true;
        } else if (!this.level().isClientSide && -vn > 0.15D) {
            this.level().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.NEUTRAL, 0.5F, 1.7F);
        }
        this.setDeltaMovement(bounced);
        Vec3 at = hit.getLocation();
        this.setPos(at.x + normal.x * 0.13D, at.y + normal.y * 0.13D, at.z + normal.z * 0.13D);
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        this.setDeltaMovement(this.getDeltaMovement().scale(-0.15D));
        if (!this.level().isClientSide) {
            hit.getEntity().hurt(this.damageSources().thrown(this, this.getOwner()), 1.0F);
        }
    }

    // ------------------------------------------------------------------
    // Explosion
    // ------------------------------------------------------------------

    private void explode() {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 c = this.position().add(0.0D, 0.1D, 0.0D);
        Entity owner = this.getOwner();
        DamageSource source = this.damageSources().explosion(this, owner);

        level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 4.5F, 1.25F);
        level.sendParticles(ParticleTypes.FLASH, c.x, c.y, c.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 3, 0.5D, 0.4D, 0.5D, 0.0D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, 14, 0.6D, 0.4D, 0.6D, 0.05D);

        AABB area = new AABB(c, c).inflate(FRAGMENT_RANGE);
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && !e.isSpectator());
        Map<LivingEntity, Float> damage = new HashMap<>();

        // 1) the blast wave: strong and short-ranged, needs a line of sight
        for (LivingEntity e : targets) {
            Vec3 center = e.getBoundingBox().getCenter();
            double dist = center.distanceTo(c);
            if (dist > PUSH_RADIUS) {
                continue;
            }
            double exposure = exposure(level, c, e);
            if (dist <= BLAST_RADIUS && exposure > 0.0D) {
                damage.merge(e, (float) (BLAST_DAMAGE * (1.0D - dist / BLAST_RADIUS) * exposure), Float::sum);
            }
            double push = (1.0D - dist / PUSH_RADIUS) * exposure * 0.8D;
            if (push > 0.0D) {
                Vec3 away = center.subtract(c).normalize();
                e.push(away.x * push, away.y * push * 0.5D + 0.15D * push, away.z * push);
                e.hurtMarked = true;
            }
        }

        // 2) the fragments: straight lines, stopped by the first block
        RandomSource random = level.random;
        for (int i = 0; i < FRAGMENTS; i++) {
            Vec3 dir = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            if (dir.lengthSqr() < 1.0E-6D) {
                continue;
            }
            dir = dir.normalize();
            Vec3 end = c.add(dir.scale(FRAGMENT_RANGE));
            BlockHitResult block = level.clip(new ClipContext(c, end, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this));
            Vec3 stop = block.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? end : block.getLocation();
            double bestDist = stop.distanceTo(c);
            LivingEntity best = null;
            for (LivingEntity e : targets) {
                Optional<Vec3> p = e.getBoundingBox().inflate(0.05D).clip(c, stop);
                if (p.isPresent()) {
                    double d = p.get().distanceTo(c);
                    if (d < bestDist) {
                        bestDist = d;
                        best = e;
                    }
                }
            }
            if (best != null) {
                float dmg = (float) (FRAGMENT_DAMAGE * (1.0D - 0.6D * bestDist / FRAGMENT_RANGE));
                damage.merge(best, dmg, Float::sum);
            }
            if (i % 8 == 0) {
                for (int s = 1; s <= 3; s++) {
                    Vec3 pt = c.add(dir.scale(bestDist * s / 3.0D));
                    level.sendParticles(ParticleTypes.CRIT, pt.x, pt.y, pt.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
                }
            }
        }

        // 3) apply: one hit per target with everything added up
        for (Map.Entry<LivingEntity, Float> entry : damage.entrySet()) {
            LivingEntity e = entry.getKey();
            e.invulnerableTime = 0;
            e.hurt(source, Math.min(entry.getValue(), MAX_TOTAL_DAMAGE));
        }

        // 4) windows nearby are blown out
        BlockPos origin = BlockPos.containing(c);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-3, -3, -3), origin.offset(3, 3, 3))) {
            if (pos.distToCenterSqr(c) > 12.25D) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            float hardness = state.getDestroySpeed(level, pos);
            if (state.getSoundType() == SoundType.GLASS && hardness >= 0.0F && hardness <= 0.6F) {
                level.destroyBlock(pos.immutable(), false, owner);
            }
        }

        this.discard();
    }

    /** Share of sample points of the entity that the explosion centre can see (0..1). */
    private double exposure(ServerLevel level, Vec3 c, LivingEntity e) {
        AABB box = e.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3[] points = {
                center,
                new Vec3(center.x, box.minY + 0.2D, center.z),
                new Vec3(center.x, box.maxY - 0.2D, center.z)
        };
        int visible = 0;
        for (Vec3 p : points) {
            BlockHitResult r = level.clip(new ClipContext(c, p, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this));
            if (r.getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
                visible++;
            }
        }
        return visible / (double) points.length;
    }

    // ------------------------------------------------------------------
    // Saving
    // ------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Fuse", this.fuse);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Fuse")) {
            this.fuse = tag.getInt("Fuse");
        }
    }
}
