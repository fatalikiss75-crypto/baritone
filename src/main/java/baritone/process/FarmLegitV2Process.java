/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.process;

import baritone.Baritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class FarmLegitV2Process extends FarmLegitProcess {

    private int actionCooldown;
    private BlockPos lastTarget;
    private int sameTargetCount;
    private boolean isPlanting;
    private BlockPos nextPlantedPosition;
    
    // V2 specific - more efficient pattern recognition
    private List<BlockPos> farmPattern;
    private int currentPatternIndex;
    private boolean patternEstablished;

    public FarmLegitV2Process(Baritone baritone) {
        super(baritone);
        this.actionCooldown = 0;
        this.lastTarget = null;
        this.sameTargetCount = 0;
        this.isPlanting = false;
        this.nextPlantedPosition = null;
        this.farmPattern = new ArrayList<>();
        this.currentPatternIndex = 0;
        this.patternEstablished = false;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        updateFatigue();
        
        if (breakTimer > 0) {
            breakTimer--;
            simulateHeadMovement();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        // V2 has lower break chance for efficiency
        if (shouldTakeBreak() && consecutiveActions > 5) {
            breakTimer = calculateBreakDuration() / 2; // Shorter breaks
            consecutiveActions = 0;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (actionCooldown > 0) {
            actionCooldown--;
            simulateHeadMovement();
            simulatePositionAdjustment();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        scanForNetherWart();
        
        if (locations == null || locations.isEmpty()) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        // Process actions more efficiently than V1
        return processActions(isSafeToCancel);
    }

    private PathingCommand processActions(boolean isSafeToCancel) {
        List<BlockPos> toBreak = new ArrayList<>();
        List<BlockPos> toPlant = new ArrayList<>();
        List<BlockPos> nearbyDrops = new ArrayList<>();
        
        for (BlockPos pos : locations) {
            if (range != 0 && pos.distSqr(center) > range * range) {
                continue;
            }

            BlockState state = ctx.world().getBlockState(pos);
            if (readyForHarvest(ctx.world(), pos, state)) {
                toBreak.add(pos);
            } else if (state.getBlock() == Blocks.SOUL_SAND && 
                       ctx.world().getBlockState(pos.above()).getBlock() instanceof AirBlock) {
                if (baritone.getInventoryBehavior().throwaway(false, this::isNetherWart)) {
                    toPlant.add(pos);
                }
            }
        }

        // Check for nearby drops to collect
        for (Entity entity : ctx.entities()) {
            if (entity instanceof ItemEntity && entity.isOnGround()) {
                ItemEntity ei = (ItemEntity) entity;
                if (ei.getItem().getItem() == Items.NETHER_WART) {
                    nearbyDrops.add(new BetterBlockPos(entity.position().x, entity.position().y, entity.position().z));
                }
            }
        }

        // Priority: Drops > Breaking > Planting
        if (!nearbyDrops.isEmpty()) {
            return handleDrops(nearbyDrops);
        }

        if (!toBreak.isEmpty()) {
            return handleBreaking(toBreak, isSafeToCancel);
        }

        if (!toPlant.isEmpty()) {
            return handlePlanting(toPlant, isSafeToCancel);
        }

        // Occasionally reorganize pattern for variety
        if (random.nextInt(100) < 10 && patternEstablished) {
            reorganizePattern();
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleDrops(List<BlockPos> drops) {
        BlockPos closestDrop = drops.get(0);
        double closestDistance = ctx.playerFeet().distSqr(closestDrop);
        
        for (BlockPos drop : drops) {
            double distance = ctx.playerFeet().distSqr(drop);
            if (distance < closestDistance) {
                closestDistance = distance;
                closestDrop = drop;
            }
        }

        List<Goal> goals = new ArrayList<>();
        goals.add(new GoalBlock(closestDrop));
        return new PathingCommand(new GoalComposite(goals.toArray(new Goal[0])), 
                                 PathingCommandType.SET_GOAL_AND_PATH);
    }

    private PathingCommand handleBreaking(List<BlockPos> toBreak, boolean isSafeToCancel) {
        BlockPos target = selectOptimalTarget(toBreak);
        
        if (target.equals(lastTarget)) {
            sameTargetCount++;
            if (sameTargetCount > 3) {
                // Switch targets if stuck
                target = toBreak.get(random.nextInt(toBreak.size()));
                sameTargetCount = 0;
            }
        } else {
            lastTarget = target;
            sameTargetCount = 0;
        }

        BetterBlockPos playerPos = ctx.playerFeet();
        double blockReachDistance = ctx.playerController().getBlockReachDistance();

        if (playerPos.distSqr(target) > blockReachDistance * blockReachDistance) {
            List<Goal> goals = new ArrayList<>();
            goals.add(new GoalBlock(target));
            return new PathingCommand(new GoalComposite(goals.toArray(new Goal[0])), 
                                     PathingCommandType.SET_GOAL_AND_PATH);
        }

        Optional<Rotation> rot = RotationUtils.reachable(ctx, target);
        if (rot.isPresent() && isSafeToCancel) {
            baritone.getLookBehavior().updateTarget(rot.get(), true);
            MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(target));
            
            if (ctx.isLookingAt(target)) {
                // V2 has lower miss chance for efficiency
                if (shouldMissClick() && random.nextInt(100) < 2) { // Only 2% miss chance
                    // Quick miss correction
                    actionCooldown = 3;
                } else {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                    actionCooldown = calculateDelay() / 2; // Faster action
                    
                    // Quick release for efficiency
                    if (actionCooldown <= 1) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
                        consecutiveActions++;
                        nextPlantedPosition = target.below(); // Remember where to replant
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handlePlanting(List<BlockPos> toPlant, boolean isSafeToCancel) {
        BlockPos target;
        
        // If we just broke something, try to replant there first
        if (nextPlantedPosition != null && toPlant.contains(nextPlantedPosition)) {
            target = nextPlantedPosition;
            nextPlantedPosition = null;
        } else {
            target = selectOptimalTarget(toPlant);
        }

        BetterBlockPos playerPos = ctx.playerFeet();
        double blockReachDistance = ctx.playerController().getBlockReachDistance();

        if (playerPos.distSqr(target) > blockReachDistance * blockReachDistance) {
            List<Goal> goals = new ArrayList<>();
            goals.add(new GoalBlock(target));
            return new PathingCommand(new GoalComposite(goals.toArray(new Goal[0])), 
                                     PathingCommandType.SET_GOAL_AND_PATH);
        }

        Optional<Rotation> rot = RotationUtils.reachableOffset(ctx, target, 
            new Vec3(target.getX() + 0.5, target.getY() + 1, target.getZ() + 0.5), 
            blockReachDistance, false);
        
        if (rot.isPresent() && isSafeToCancel && 
            baritone.getInventoryBehavior().throwaway(true, this::isNetherWart)) {
            
            HitResult result = RayTraceUtils.rayTraceTowards(ctx.player(), rot.get(), blockReachDistance);
            if (result instanceof BlockHitResult && ((BlockHitResult) result).getDirection() == Direction.UP) {
                baritone.getLookBehavior().updateTarget(rot.get(), true);
                
                if (ctx.isLookingAt(target)) {
                    if (shouldMissClick() && random.nextInt(100) < 3) { // 3% miss chance
                        actionCooldown = 2;
                    } else {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                        actionCooldown = calculateDelay() / 3; // Very fast planting
                        
                        if (actionCooldown <= 1) {
                            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, false);
                            consecutiveActions++;
                        }
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private BlockPos selectOptimalTarget(List<BlockPos> targets) {
        if (targets.isEmpty()) return null;
        
        // V2 uses smarter target selection
        BetterBlockPos playerPos = ctx.playerFeet();
        BlockPos closest = targets.get(0);
        double closestDistance = playerPos.distSqr(closest);
        
        for (BlockPos target : targets) {
            double distance = playerPos.distSqr(target);
            
            // Slight randomness in target selection (10% chance to pick non-optimal)
            if (distance < closestDistance || (random.nextInt(100) < 10 && distance < closestDistance * 1.5)) {
                closest = target;
                closestDistance = distance;
            }
        }
        
        return closest;
    }

    private void reorganizePattern() {
        // Shuffle the farm pattern occasionally for variety
        if (!farmPattern.isEmpty()) {
            for (int i = farmPattern.size() - 1; i > 0; i--) {
                int index = random.nextInt(i + 1);
                BlockPos temp = farmPattern.get(index);
                farmPattern.set(index, farmPattern.get(i));
                farmPattern.set(i, temp);
            }
        }
    }

    @Override
    protected void executeModeSpecificBehavior() {
        // V2 specific behavior - more efficient, moderate humanity
        humanityLevel = Math.min(humanityLevel, 50); // Cap at 50% for efficiency
        
        // Override some settings for V2
        if (Baritone.settings().farmLegitMode.value == 2) {
            if (random.nextInt(100) < 30) {
                // 30% chance to skip breaks for efficiency
                breakTimer = 0;
            }
        }
    }

    @Override
    public String displayName0() {
        return "Legit Farming V2 - Efficient";
    }
}