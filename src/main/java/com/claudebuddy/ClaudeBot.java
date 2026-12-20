package com.claudebuddy;

import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBlockTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;

public class ClaudeBot extends PathfinderMob {
    public enum Mode { FOLLOW, STAY, MINE_WOOD, MINE_ORE }
    public Mode mode = Mode.FOLLOW;

    public ClaudeBot(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setCustomName(Component.literal("Claude"));
        setCustomNameVisible(true);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 4)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.2, true));
        goalSelector.addGoal(2, new MineGoal());
        goalSelector.addGoal(3, new FollowOwnerGoal());
        goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(5, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Monster.class, true));
    }

    public Player owner() { return level().getNearestPlayer(this, 64); }

    /** Simple local commands (Roman Urdu + English). Returns true if handled. */
    public boolean handleCommand(String raw, ServerPlayer from) {
        String t = raw.toLowerCase();
        String reply = null;
        if (t.contains("stay") || t.contains("ruk") || t.contains("wait")) { mode = Mode.STAY; reply = "Theek hai, main yahin ruk raha hun."; }
        else if (t.contains("follow") || t.contains("aao") || t.contains("come")) { mode = Mode.FOLLOW; reply = "Aa raha hun, tumhare sath."; }
        else if (t.contains("wood") || t.contains("lakri") || t.contains("tree")) { mode = Mode.MINE_WOOD; reply = "Lakri collect karta hun, tumhe de dunga."; }
        else if (t.contains("ore") || t.contains("mining") || t.contains("coal") || t.contains("diamond") || t.contains("iron")) { mode = Mode.MINE_ORE; reply = "Ores dhoondta hun, jo milega tumhe dunga."; }
        if (reply == null) return false;
        from.level().getServer().getPlayerList().broadcastSystemMessage(Component.literal("<Claude> " + reply), false);
        return true;
    }

    class FollowOwnerGoal extends Goal {
        FollowOwnerGoal() { setFlags(EnumSet.of(Flag.MOVE)); }
        public boolean canUse() {
            Player o = owner();
            return mode != Mode.STAY && o != null && distanceToSqr(o) > 36;
        }
        public boolean canContinueToUse() {
            Player o = owner();
            return mode != Mode.STAY && o != null && distanceToSqr(o) > 9 && !navigation.isDone();
        }
        public void tick() {
            Player o = owner();
            if (o == null) return;
            if (distanceToSqr(o) > 900) { teleportTo(o.getX(), o.getY(), o.getZ()); return; }
            navigation.moveTo(o, 1.15);
        }
    }

    class MineGoal extends Goal {
        BlockPos target; int progress;
        MineGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        public boolean canUse() {
            if (mode != Mode.MINE_WOOD && mode != Mode.MINE_ORE) return false;
            if (owner() == null) return false;
            target = find();
            return target != null;
        }
        public boolean canContinueToUse() {
            return target != null && (mode == Mode.MINE_WOOD || mode == Mode.MINE_ORE) && matches(level().getBlockState(target));
        }
        public void start() { progress = 0; }

        public void tick() {
            double d = distanceToSqr(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
            getLookControl().setLookAt(target.getX() + .5, target.getY() + .5, target.getZ() + .5);
            if (d > 6.25) {
                navigation.moveTo(target.getX() + .5, target.getY(), target.getZ() + .5, 1.0);
                progress = 0;
                return;
            }
            navigation.stop();
            swing(InteractionHand.MAIN_HAND);
            BlockState st = level().getBlockState(target);
            int needed = Math.max(10, (int) (st.getDestroySpeed(level(), target) * 30));
            if (++progress >= needed && level() instanceof ServerLevel sl) {
                for (ItemStack s : Block.getDrops(st, sl, target, null, ClaudeBot.this, ItemStack.EMPTY)) {
                    Player o = owner();
                    if (o != null && !o.getInventory().add(s)) o.drop(s, false);
                }
                sl.destroyBlock(target, false, ClaudeBot.this);
                target = null;
            }
        }

        boolean matches(BlockState s) {
            return mode == Mode.MINE_WOOD ? s.is(BlockTags.LOGS) : s.is(ConventionalBlockTags.ORES);
        }

        BlockPos find() {
            BlockPos c = blockPosition();
            int r = mode == Mode.MINE_WOOD ? 12 : 14;
            BlockPos best = null; double bd = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -5, -r), c.offset(r, 5, r))) {
                BlockState s = level().getBlockState(p);
                if (!matches(s)) continue;
                boolean exposed = false;
                for (Direction dir : Direction.values())
                    if (level().getBlockState(p.relative(dir)).isAir()) { exposed = true; break; }
                if (!exposed) continue;
                double dd = p.distSqr(c);
                if (dd < bd) { bd = dd; best = p.immutable(); }
            }
            return best;
        }
    }
}
