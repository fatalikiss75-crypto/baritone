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
import java.util.List;
import java.util.Optional;

public class FarmLegitV1Process extends FarmLegitProcess {

    private int stateTimer;
    private FarmState currentState;
    
    private enum FarmState {
        SCANNING,
        MOVING_TO_TARGET,
        POSITIONING,
        BREAKING,
        PLANTING,
        BREAK_TIME,
        REEVALUATING
    }

    public FarmLegitV1Process(Baritone baritone) {
        super(baritone);
        this.currentState = FarmState.SCANNING;
        this.stateTimer = 0;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        updateFatigue();
        
        if (breakTimer > 0) {
            breakTimer--;
            simulateHeadMovement();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (shouldTakeBreak() && consecutiveActions > 3) {
            breakTimer = calculateBreakDuration();
            consecutiveActions = 0;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        scanForNetherWart();
        
        if (locations == null || locations.isEmpty()) {
            currentState = FarmState.SCANNING;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        // State machine for more human-like behavior
        switch (currentState) {
            case SCANNING:
                return handleScanningState();
            case MOVING_TO_TARGET:
                return handleMovingToTargetState();
            case POSITIONING:
                return handlePositioningState();
            case BREAKING:
                return handleBreakingState(isSafeToCancel);
            case PLANTING:
                return handlePlantingState(isSafeToCancel);
            case BREAK_TIME:
                return handleBreakTimeState();
            case REEVALUATING:
                return handleReevaluatingState();
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleScanningState() {
        List<BlockPos> toBreak = new ArrayList<>();
        List<BlockPos> toPlant = new ArrayList<>();
        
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

        if (!toBreak.isEmpty()) {
            currentTarget = toBreak.get(random.nextInt(toBreak.size()));
            currentState = FarmState.MOVING_TO_TARGET;
            stateTimer = 0;
        } else if (!toPlant.isEmpty()) {
            currentTarget = toPlant.get(random.nextInt(toPlant.size()));
            currentState = FarmState.MOVING_TO_TARGET;
            stateTimer = 0;
        } else {
            currentState = FarmState.REEVALUATING;
            stateTimer = 0;
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleMovingToTargetState() {
        if (currentTarget == null) {
            currentState = FarmState.SCANNING;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        BetterBlockPos playerPos = ctx.playerFeet();
        double distance = playerPos.distSqr(currentTarget);

        if (distance <= 9) { // Within 3 blocks
            currentState = FarmState.POSITIONING;
            stateTimer = 0;
        } else {
            List<Goal> goals = new ArrayList<>();
            goals.add(new GoalBlock(currentTarget));
            return new PathingCommand(new GoalComposite(goals.toArray(new Goal[0])), 
                                     PathingCommandType.SET_GOAL_AND_PATH);
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handlePositioningState() {
        if (currentTarget == null) {
            currentState = FarmState.SCANNING;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        // Take time to position properly
        stateTimer++;
        if (stateTimer < calculateDelay()) {
            simulatePositionAdjustment();
            simulateHeadMovement();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        BlockState state = ctx.world().getBlockState(currentTarget);
        if (readyForHarvest(ctx.world(), currentTarget, state)) {
            currentState = FarmState.BREAKING;
        } else if (state.getBlock() == Blocks.SOUL_SAND) {
            currentState = FarmState.PLANTING;
        } else {
            currentState = FarmState.SCANNING;
        }

        stateTimer = 0;
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleBreakingState(boolean isSafeToCancel) {
        if (currentTarget == null) {
            currentState = FarmState.SCANNING;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        BetterBlockPos playerPos = ctx.playerFeet();
        double blockReachDistance = ctx.playerController().getBlockReachDistance();

        if (playerPos.distSqr(currentTarget) > blockReachDistance * blockReachDistance) {
            currentState = FarmState.MOVING_TO_TARGET;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        Optional<Rotation> rot = RotationUtils.reachable(ctx, currentTarget);
        if (rot.isPresent() && isSafeToCancel) {
            baritone.getLookBehavior().updateTarget(rot.get(), true);
            MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(currentTarget));
            
            if (ctx.isLookingAt(currentTarget)) {
                if (shouldMissClick()) {
                    // Simulate a miss - look slightly off target
                    Rotation missRotation = new Rotation(
                        rot.get().getYaw() + (random.nextFloat() - 0.5f) * 10f,
                        rot.get().getPitch() + (random.nextFloat() - 0.5f) * 10f
                    );
                    baritone.getLookBehavior().updateTarget(missRotation, true);
                    stateTimer++;
                    if (stateTimer > calculateDelay() * 2) {
                        // Retry after missing
                        stateTimer = 0;
                    }
                } else {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                    stateTimer++;
                    
                    if (stateTimer > calculateDelay() + 5) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
                        consecutiveActions++;
                        currentState = FarmState.BREAK_TIME;
                        stateTimer = 0;
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handlePlantingState(boolean isSafeToCancel) {
        if (currentTarget == null) {
            currentState = FarmState.SCANNING;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        BetterBlockPos playerPos = ctx.playerFeet();
        double blockReachDistance = ctx.playerController().getBlockReachDistance();

        if (playerPos.distSqr(currentTarget) > blockReachDistance * blockReachDistance) {
            currentState = FarmState.MOVING_TO_TARGET;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        // Look at the top of the soul sand block to plant
        Optional<Rotation> rot = RotationUtils.reachableOffset(ctx, currentTarget, 
            new Vec3(currentTarget.getX() + 0.5, currentTarget.getY() + 1, currentTarget.getZ() + 0.5), 
            blockReachDistance, false);
        
        if (rot.isPresent() && isSafeToCancel && 
            baritone.getInventoryBehavior().throwaway(true, this::isNetherWart)) {
            
            HitResult result = RayTraceUtils.rayTraceTowards(ctx.player(), rot.get(), blockReachDistance);
            if (result instanceof BlockHitResult && ((BlockHitResult) result).getDirection() == Direction.UP) {
                baritone.getLookBehavior().updateTarget(rot.get(), true);
                
                if (ctx.isLookingAt(currentTarget)) {
                    if (shouldMissClick()) {
                        // Simulate miss with random timing
                        stateTimer++;
                        if (stateTimer > calculateDelay() * 2) {
                            stateTimer = 0;
                        }
                    } else {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                        stateTimer++;
                        
                        if (stateTimer > calculateDelay()) {
                            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, false);
                            consecutiveActions++;
                            currentState = FarmState.BREAK_TIME;
                            stateTimer = 0;
                        }
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleBreakTimeState() {
        stateTimer++;
        
        // Short pause between actions to look more natural
        if (stateTimer >= calculateDelay() / 2) {
            currentState = FarmState.REEVALUATING;
            stateTimer = 0;
        }

        simulateHeadMovement();
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleReevaluatingState() {
        stateTimer++;
        
        // Take a moment to "think" before next action
        if (stateTimer >= calculateDelay()) {
            currentState = FarmState.SCANNING;
            currentTarget = null;
            stateTimer = 0;
        }

        simulateHeadMovement();
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    @Override
    protected void executeModeSpecificBehavior() {
        // V1 specific behavior - more cautious, longer delays
        humanityLevel = Math.max(humanityLevel, 60); // At least 60% humanity
    }

    @Override
    public String displayName0() {
        return "Legit Farming V1 - Cautious";
    }
}