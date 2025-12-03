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
import baritone.api.BaritoneAPI;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.process.IFarmLegitProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

public abstract class FarmLegitProcess extends BaritoneProcessHelper implements IFarmLegitProcess {

    protected boolean active;
    protected List<BlockPos> locations;
    protected int tickCount;
    protected int range;
    protected BlockPos center;
    protected int currentMode;
    protected boolean netherWartOnly;
    protected int humanityLevel;
    protected Random random;
    
    // Timing and behavior variables
    protected int actionDelay;
    protected int breakTimer;
    protected boolean isBreaking;
    protected int consecutiveActions;
    protected long lastActionTime;
    protected BlockPos currentTarget;
    protected Rotation lastRotation;
    protected boolean shouldLookAway;
    protected int lookAwayTimer;
    
    // Fatigue simulation
    protected double fatigueLevel;
    protected long sessionStartTime;

    public FarmLegitProcess(Baritone baritone) {
        super(baritone);
        this.random = new Random();
        this.sessionStartTime = System.currentTimeMillis();
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public void farmLegit(int mode, int range, BlockPos pos) {
        if (pos == null) {
            center = baritone.getPlayerContext().playerFeet();
        } else {
            center = pos;
        }
        this.range = range;
        this.currentMode = mode;
        this.active = true;
        this.locations = null;
        this.actionDelay = 0;
        this.breakTimer = 0;
        this.isBreaking = false;
        this.consecutiveActions = 0;
        this.lastActionTime = 0;
        this.currentTarget = null;
        this.fatigueLevel = 0.0;
        this.shouldLookAway = false;
        this.lookAwayTimer = 0;
    }

    @Override
    public int getCurrentMode() {
        return currentMode;
    }

    @Override
    public boolean isNetherWartOnly() {
        return netherWartOnly;
    }

    @Override
    public void setNetherWartOnly(boolean netherWartOnly) {
        this.netherWartOnly = netherWartOnly;
    }

    @Override
    public int getHumanityLevel() {
        return humanityLevel;
    }

    @Override
    public void setHumanityLevel(int level) {
        this.humanityLevel = Math.max(0, Math.min(100, level));
    }

    protected boolean readyForHarvest(Level world, BlockPos pos, BlockState state) {
        if (netherWartOnly) {
            return state.getBlock() == Blocks.NETHER_WART && 
                   state.getValue(NetherWartBlock.AGE) >= 3;
        }
        
        if (state.getBlock() == Blocks.NETHER_WART) {
            return state.getValue(NetherWartBlock.AGE) >= 3;
        }
        
        return false;
    }

    protected boolean isNetherWart(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().equals(Items.NETHER_WART);
    }

    protected int calculateDelay() {
        int baseDelay = Baritone.settings().farmLegitMinDelay.value + 
                       random.nextInt(Baritone.settings().farmLegitMaxDelay.value - 
                                     Baritone.settings().farmLegitMinDelay.value + 1);
        
        // Apply humanity level modifier
        double humanityModifier = 1.0 + (humanityLevel / 100.0) * 0.5;
        baseDelay = (int) (baseDelay * humanityModifier);
        
        // Apply fatigue modifier
        if (Baritone.settings().farmLegitTiredSimulation.value) {
            double fatigueModifier = 1.0 + fatigueLevel;
            baseDelay = (int) (baseDelay * fatigueModifier);
        }
        
        return baseDelay;
    }

    protected boolean shouldTakeBreak() {
        return random.nextInt(100) < Baritone.settings().farmLegitBreakChance.value;
    }

    protected int calculateBreakDuration() {
        return Baritone.settings().farmLegitMinBreakDuration.value + 
               random.nextInt(Baritone.settings().farmLegitMaxBreakDuration.value - 
                             Baritone.settings().farmLegitMinBreakDuration.value + 1);
    }

    protected boolean shouldMissClick() {
        return random.nextInt(100) < Baritone.settings().farmLegitMissChance.value;
    }

    protected void simulateHeadMovement() {
        if (!Baritone.settings().farmLegitRandomHeadMovements.value) {
            return;
        }
        
        if (random.nextInt(100) < Baritone.settings().farmLegitLookAwayChance.value) {
            shouldLookAway = true;
            lookAwayTimer = 10 + random.nextInt(20);
        }
        
        if (shouldLookAway && lookAwayTimer > 0) {
            // Look away from target
            float randomYaw = ctx.player().getYRot() + (random.nextFloat() - 0.5f) * 60f;
            float randomPitch = ctx.player().getXRot() + (random.nextFloat() - 0.5f) * 30f;
            Rotation lookAwayRotation = new Rotation(randomYaw, randomPitch);
            baritone.getLookBehavior().updateTarget(lookAwayRotation, false);
            lookAwayTimer--;
            
            if (lookAwayTimer <= 0) {
                shouldLookAway = false;
            }
        }
    }

    protected void simulatePositionAdjustment() {
        if (!Baritone.settings().farmLegitSlightPositionAdjustments.value) {
            return;
        }
        
        if (random.nextInt(100) < 5) { // 5% chance per tick
            Vec3 currentPos = ctx.player().position();
            double maxAdjust = Baritone.settings().farmLegitMaxAdjustmentDistance.value;
            
            double offsetX = (random.nextDouble() - 0.5) * maxAdjust;
            double offsetZ = (random.nextDouble() - 0.5) * maxAdjust;
            
            Vec3 newPos = new Vec3(
                currentPos.x + offsetX,
                currentPos.y,
                currentPos.z + offsetZ
            );
            
            // Small movement input
            if (Math.abs(offsetX) > 0.1) {
                baritone.getInputOverrideHandler().setInputForceState(
                    Input.MOVE_FORWARD, offsetX > 0);
            }
            if (Math.abs(offsetZ) > 0.1) {
                baritone.getInputOverrideHandler().setInputForceState(
                    Input.MOVE_BACK, offsetZ < 0);
            }
        }
    }

    protected void updateFatigue() {
        if (!Baritone.settings().farmLegitTiredSimulation.value) {
            return;
        }
        
        long sessionDuration = System.currentTimeMillis() - sessionStartTime;
        double sessionMinutes = sessionDuration / 60000.0;
        
        // Increase fatigue over time (max 0.5 = 50% slower)
        fatigueLevel = Math.min(0.5, sessionMinutes / 30.0); // 30 minutes to max fatigue
        
        // Reduce fatigue during breaks
        if (breakTimer > 0) {
            fatigueLevel = Math.max(0, fatigueLevel - 0.01);
        }
    }

    protected void scanForNetherWart() {
        if (Baritone.settings().mineGoalUpdateInterval.value != 0 && 
            tickCount++ % Baritone.settings().mineGoalUpdateInterval.value == 0) {
            
            List<Block> scanTargets = new ArrayList<>();
            scanTargets.add(Blocks.NETHER_WART);
            
            if (Baritone.settings().replantCrops.value && 
                Baritone.settings().replantNetherWart.value) {
                scanTargets.add(Blocks.SOUL_SAND);
            }
            
            Baritone.getExecutor().execute(() -> 
                locations = BaritoneAPI.getProvider().getWorldScanner()
                    .scanChunkRadius(ctx, scanTargets, Baritone.settings().farmMaxScanSize.value, 10, 10));
        }
    }

    protected abstract void executeModeSpecificBehavior();

    @Override
    public void onLostControl() {
        active = false;
        baritone.getInputOverrideHandler().clearAllKeys();
    }

    @Override
    public String displayName0() {
        return String.format("Legit Farming Mode %d", currentMode);
    }
}