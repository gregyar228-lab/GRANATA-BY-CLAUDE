package com.grenademod.item;

import com.grenademod.entity.GrenadeEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import javax.annotation.Nullable;

import java.util.List;

/**
 * Fragmentation hand grenade.
 * - Hold right mouse button: wind up (about one second for a full-power throw), release: throw.
 * - Sneaking: a gentle underhand toss.
 * - Holding the button much longer "cooks" the grenade: the fuse burns while you hold it.
 *   Hold it too long and it goes off in your hand.
 */
public class GrenadeItem extends Item {
    /** Wind-up time for a full-power throw. */
    public static final int FULL_CHARGE_TICKS = 20;

    public GrenadeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.startUsingItem(hand);
        if (!level.isClientSide) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.PLAYERS, 0.7F, 1.9F);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BOW;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    /** Held for too long: the fuse has burnt down in the hand. */
    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remainingUseDuration) {
        if (level.isClientSide || !(entity instanceof Player player)) {
            return;
        }
        int held = getUseDuration(stack) - remainingUseDuration;
        int cooked = held - FULL_CHARGE_TICKS;
        if (cooked >= GrenadeEntity.DEFAULT_FUSE) {
            GrenadeEntity grenade = new GrenadeEntity(level, player);
            grenade.setPos(player.getX(), player.getEyeY() - 0.3D, player.getZ());
            grenade.setFuse(0);
            level.addFreshEntity(grenade);
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            player.stopUsingItem();
        } else if (cooked > 0 && cooked % 20 == 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_HAT.get(), SoundSource.PLAYERS, 0.8F, 1.6F);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (!(entity instanceof Player player)) {
            return;
        }
        int held = getUseDuration(stack) - timeLeft;
        if (held < 3) {
            return;
        }
        float power = Mth.clamp(held / (float) FULL_CHARGE_TICKS, 0.0F, 1.0F);
        int cooked = Math.max(0, held - FULL_CHARGE_TICKS);

        if (!level.isClientSide) {
            GrenadeEntity grenade = new GrenadeEntity(level, player);
            float speed = player.isShiftKeyDown() ? 0.35F : 0.45F + 0.95F * power;
            grenade.shootFromRotation(player, player.getXRot(), player.getYRot(), -5.0F, speed, 0.4F);
            grenade.setFuse(Math.max(1, GrenadeEntity.DEFAULT_FUSE - cooked));
            level.addFreshEntity(grenade);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.7F, 0.7F);
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        player.getCooldowns().addCooldown(this, 12);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.grenademod.grenade.desc1").withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.grenademod.grenade.desc2").withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(Component.translatable("item.grenademod.grenade.desc3").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }
}
