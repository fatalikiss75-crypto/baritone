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

public class FarmLegitV3Process extends FarmLegitProcess {

    // V3 specific - advanced human behavior simulation
    private PersonalityProfile personality;
    private MoodState currentMood;
    private SkillLevel skillLevel;
    private AttentionSpan attentionSpan;
    
    // Behavioral tracking
    private long lastMoodChange;
    private int actionsSinceMoodChange;
    private double performanceMetric;
    private List<BlockPos> recentTargets;
    private long lastInventoryCheck;
    private boolean isDistracted;
    private int distractionTimer;
    private int actionCooldown;
    
    // Advanced movement patterns
    private MovementPattern currentMovementPattern;
    private int patternDuration;
    private Vec3 lastPosition;
    private double movementSpeed;
    
    private enum PersonalityProfile {
        CAUTIOUS,    // Slow, careful, frequent breaks
        EFFICIENT,   // Balanced, optimal movements
        IMPATIENT,   // Fast, occasional mistakes
        METHODICAL   // Very systematic, predictable patterns
    }
    
    private enum MoodState {
        FOCUSED,     // High accuracy, normal speed
        TIRED,       // Slower, more mistakes
        DISTRACTED,  // Random looking away, delays
        ENERGIZED    // Faster, but less careful
    }
    
    private enum SkillLevel {
        BEGINNER,    // More mistakes, slower
        AVERAGE,     // Normal performance
        EXPERT       // High efficiency, low mistakes
    }
    
    private enum MovementPattern {
        CIRCULAR,    // Move in circular patterns
        LINEAR,      // Back and forth lines
        RANDOM,      // No clear pattern
        SPIRAL       // Spiral patterns
    }

    public FarmLegitV3Process(Baritone baritone) {
        super(baritone);
        this.personality = PersonalityProfile.EFFICIENT;
        this.currentMood = MoodState.FOCUSED;
        this.skillLevel = SkillLevel.AVERAGE;
        this.attentionSpan = AttentionSpan.NORMAL;
        this.lastMoodChange = System.currentTimeMillis();
        this.actionsSinceMoodChange = 0;
        this.performanceMetric = 0.5;
        this.recentTargets = new ArrayList<>();
        this.lastInventoryCheck = 0;
        this.isDistracted = false;
        this.distractionTimer = 0;
        this.currentMovementPattern = MovementPattern.LINEAR;
        this.patternDuration = 0;
        this.lastPosition = ctx.player().position();
        this.movementSpeed = 0.0;
        
        // Randomize personality for variety
        PersonalityProfile[] personalities = PersonalityProfile.values();
        this.personality = personalities[random.nextInt(personalities.length)];
    }
    
    private enum AttentionSpan {
        SHORT(50),    // Frequently distracted
        NORMAL(75),    // Average focus
        LONG(95);     // Very focused
        
        private final int focusLevel;
        
        AttentionSpan(int focusLevel) {
            this.focusLevel = focusLevel;
        }
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        updateAdvancedBehavior();
        updateFatigue();
        
        if (distractionTimer > 0) {
            handleDistraction();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (shouldTakeBreak() || shouldForceBreak()) {
            startBreak();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        scanForNetherWart();
        
        if (locations == null || locations.isEmpty()) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        return executeAdvancedFarming(isSafeToCancel);
    }

    private void updateAdvancedBehavior() {
        // Update mood based on performance and time
        if (System.currentTimeMillis() - lastMoodChange > 30000) { // Every 30 seconds
            updateMood();
            lastMoodChange = System.currentTimeMillis();
        }
        
        // Update movement pattern
        patternDuration++;
        if (patternDuration > 100 + random.nextInt(200)) {
            changeMovementPattern();
            patternDuration = 0;
        }
        
        // Update movement speed tracking
        Vec3 currentPosition = ctx.player().position();
        movementSpeed = currentPosition.distanceTo(lastPosition);
        lastPosition = currentPosition;
        
        // Check for distractions
        if (random.nextInt(100) > attentionSpan.focusLevel) {
            startDistraction();
        }
        
        // Performance tracking
        updatePerformanceMetric();
        
        // Random inventory checks
        if (System.currentTimeMillis() - lastInventoryCheck > 10000 + random.nextInt(20000)) {
            checkInventory();
            lastInventoryCheck = System.currentTimeMillis();
        }
    }

    private void updateMood() {
        MoodState[] possibleMoods = MoodState.values();
        
        // Mood changes based on personality
        switch (personality) {
            case CAUTIOUS:
                currentMood = random.nextBoolean() ? MoodState.FOCUSED : MoodState.TIRED;
                break;
            case EFFICIENT:
                currentMood = MoodState.FOCUSED;
                break;
            case IMPATIENT:
                currentMood = random.nextBoolean() ? MoodState.ENERGIZED : MoodState.DISTRACTED;
                break;
            case METHODICAL:
                currentMood = MoodState.FOCUSED;
                break;
        }
        
        // Mood also affected by fatigue
        if (fatigueLevel > 0.3) {
            currentMood = MoodState.TIRED;
        }
    }

    private void changeMovementPattern() {
        MovementPattern[] patterns = MovementPattern.values();
        currentMovementPattern = patterns[random.nextInt(patterns.length)];
    }

    private void startDistraction() {
        isDistracted = true;
        distractionTimer = 20 + random.nextInt(40); // 1-3 seconds
    }

    private void handleDistraction() {
        distractionTimer--;
        
        // Look around randomly while distracted
        float randomYaw = ctx.player().getYRot() + (random.nextFloat() - 0.5f) * 120f;
        float randomPitch = ctx.player().getXRot() + (random.nextFloat() - 0.5f) * 60f;
        Rotation distractionRotation = new Rotation(randomYaw, randomPitch);
        baritone.getLookBehavior().updateTarget(distractionRotation, false);
        
        if (distractionTimer <= 0) {
            isDistracted = false;
        }
    }

    private void updatePerformanceMetric() {
        // Performance varies based on mood and skill
        double basePerformance = 0.5;
        
        switch (skillLevel) {
            case BEGINNER:
                basePerformance = 0.3;
                break;
            case AVERAGE:
                basePerformance = 0.5;
                break;
            case EXPERT:
                basePerformance = 0.8;
                break;
        }
        
        // Mood affects performance
        switch (currentMood) {
            case FOCUSED:
                basePerformance += 0.2;
                break;
            case TIRED:
                basePerformance -= 0.2;
                break;
            case DISTRACTED:
                basePerformance -= 0.3;
                break;
            case ENERGIZED:
                basePerformance += 0.1;
                break;
        }
        
        performanceMetric = Math.max(0.1, Math.min(1.0, basePerformance));
    }

    private void checkInventory() {
        // Simulate player checking inventory
        // This adds realism but delays actions
        actionCooldown += 10 + random.nextInt(20);
    }

    private boolean shouldForceBreak() {
        // Personality-based break decisions
        switch (personality) {
            case CAUTIOUS:
                return consecutiveActions > 2;
            case EFFICIENT:
                return consecutiveActions > 6;
            case IMPATIENT:
                return consecutiveActions > 10;
            case METHODICAL:
                return consecutiveActions > 4;
        }
        return false;
    }

    private void startBreak() {
        breakTimer = calculateBreakDuration();
        consecutiveActions = 0;
        
        // Change mood after break
        if (random.nextBoolean()) {
            updateMood();
        }
    }

    private PathingCommand executeAdvancedFarming(boolean isSafeToCancel) {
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

        // Apply movement pattern to target selection
        if (!toBreak.isEmpty()) {
            BlockPos target = selectTargetWithPattern(toBreak);
            return handleAdvancedBreaking(target, isSafeToCancel);
        }

        if (!toPlant.isEmpty()) {
            BlockPos target = selectTargetWithPattern(toPlant);
            return handleAdvancedPlanting(target, isSafeToCancel);
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private BlockPos selectTargetWithPattern(List<BlockPos> targets) {
        if (targets.isEmpty()) return null;
        
        BetterBlockPos playerPos = ctx.playerFeet();
        
        switch (currentMovementPattern) {
            case CIRCULAR:
                return selectCircularTarget(targets, playerPos);
            case LINEAR:
                return selectLinearTarget(targets, playerPos);
            case SPIRAL:
                return selectSpiralTarget(targets, playerPos);
            case RANDOM:
            default:
                return targets.get(random.nextInt(targets.size()));
        }
    }

    private BlockPos selectCircularTarget(List<BlockPos> targets, BetterBlockPos center) {
        // Select targets in circular pattern around player
        double bestAngle = Double.NaN;
        BlockPos bestTarget = null;
        
        for (BlockPos target : targets) {
            double angle = Math.atan2(target.getZ() - center.getZ(), target.getX() - center.getX());
            if (Double.isNaN(bestAngle) || angle < bestAngle) {
                bestAngle = angle;
                bestTarget = target;
            }
        }
        
        return bestTarget;
    }

    private BlockPos selectLinearTarget(List<BlockPos> targets, BetterBlockPos center) {
        // Select targets in back-and-forth pattern
        BlockPos closest = targets.get(0);
        double closestDistance = center.distSqr(closest);
        
        for (BlockPos target : targets) {
            double distance = center.distSqr(target);
            if (distance < closestDistance) {
                closest = target;
                closestDistance = distance;
            }
        }
        
        return closest;
    }

    private BlockPos selectSpiralTarget(List<BlockPos> targets, BetterBlockPos center) {
        // Select targets in expanding spiral pattern
        return selectLinearTarget(targets, center); // Simplified for now
    }

    private PathingCommand handleAdvancedBreaking(BlockPos target, boolean isSafeToCancel) {
        if (target == null) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        
        trackRecentTarget(target);
        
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
                // Advanced miss chance based on skill and mood
                double missChance = calculateMissChance();
                
                if (random.nextDouble() < missChance) {
                    simulateMiss();
                } else {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                    
                    // Variable breaking time based on skill
                    int breakTime = calculateActionTime();
                    actionCooldown = breakTime;
                    
                    if (actionCooldown <= 1) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, false);
                        consecutiveActions++;
                        actionsSinceMoodChange++;
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private PathingCommand handleAdvancedPlanting(BlockPos target, boolean isSafeToCancel) {
        if (target == null) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        
        trackRecentTarget(target);
        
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
                    double missChance = calculateMissChance();
                    
                    if (random.nextDouble() < missChance) {
                        simulateMiss();
                    } else {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                        
                        int plantTime = calculateActionTime();
                        actionCooldown = plantTime;
                        
                        if (actionCooldown <= 1) {
                            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, false);
                            consecutiveActions++;
                            actionsSinceMoodChange++;
                        }
                    }
                }
            }
        }

        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }

    private void trackRecentTarget(BlockPos target) {
        recentTargets.add(target);
        if (recentTargets.size() > 10) {
            recentTargets.remove(0);
        }
    }

    private double calculateMissChance() {
        double baseMiss = 0.05; // 5% base miss chance
        
        // Skill affects miss chance
        switch (skillLevel) {
            case BEGINNER:
                baseMiss = 0.15; // 15%
                break;
            case AVERAGE:
                baseMiss = 0.05; // 5%
                break;
            case EXPERT:
                baseMiss = 0.02; // 2%
                break;
        }
        
        // Mood affects miss chance
        switch (currentMood) {
            case FOCUSED:
                baseMiss *= 0.5;
                break;
            case TIRED:
                baseMiss *= 2.0;
                break;
            case DISTRACTED:
                baseMiss *= 3.0;
                break;
            case ENERGIZED:
                baseMiss *= 1.2;
                break;
        }
        
        return Math.min(0.5, baseMiss); // Cap at 50%
    }

    private int calculateActionTime() {
        int baseTime = calculateDelay();
        
        // Skill affects speed
        switch (skillLevel) {
            case BEGINNER:
                baseTime *= 1.5;
                break;
            case AVERAGE:
                baseTime *= 1.0;
                break;
            case EXPERT:
                baseTime *= 0.7;
                break;
        }
        
        // Mood affects speed
        switch (currentMood) {
            case FOCUSED:
                baseTime *= 0.9;
                break;
            case TIRED:
                baseTime *= 1.5;
                break;
            case DISTRACTED:
                baseTime *= 2.0;
                break;
            case ENERGIZED:
                baseTime *= 0.8;
                break;
        }
        
        return baseTime;
    }

    private void simulateMiss() {
        // Simulate missing the target
        actionCooldown += 5 + random.nextInt(10);
        
        // Look slightly off target
        float currentYaw = ctx.player().getYRot();
        float currentPitch = ctx.player().getXRot();
        Rotation missRotation = new Rotation(
            currentYaw + (random.nextFloat() - 0.5f) * 20f,
            currentPitch + (random.nextFloat() - 0.5f) * 15f
        );
        baritone.getLookBehavior().updateTarget(missRotation, false);
    }

    @Override
    protected void executeModeSpecificBehavior() {
        // V3 has maximum humanity
        humanityLevel = 90 + random.nextInt(10); // 90-100% humanity
        
        // Override settings based on personality
        switch (personality) {
            case CAUTIOUS:
                Baritone.settings().farmLegitMinDelay.value = 5;
                Baritone.settings().farmLegitMaxDelay.value = 15;
                Baritone.settings().farmLegitBreakChance.value = 20;
                break;
            case EFFICIENT:
                Baritone.settings().farmLegitMinDelay.value = 2;
                Baritone.settings().farmLegitMaxDelay.value = 8;
                Baritone.settings().farmLegitBreakChance.value = 10;
                break;
            case IMPATIENT:
                Baritone.settings().farmLegitMinDelay.value = 1;
                Baritone.settings().farmLegitMaxDelay.value = 4;
                Baritone.settings().farmLegitBreakChance.value = 5;
                break;
            case METHODICAL:
                Baritone.settings().farmLegitMinDelay.value = 3;
                Baritone.settings().farmLegitMaxDelay.value = 6;
                Baritone.settings().farmLegitBreakChance.value = 15;
                break;
        }
    }

    @Override
    public String displayName0() {
        return String.format("Legit Farming V3 - %s (%s)", 
                           personality.name(), currentMood.name());
    }
}