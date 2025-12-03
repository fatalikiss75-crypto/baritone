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

package baritone.command.defaults;

import baritone.api.IBaritone;
import baritone.api.cache.IWaypoint;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.datatypes.ForWaypoints;
import baritone.api.command.exception.CommandException;
import baritone.api.command.exception.CommandInvalidStateException;
import baritone.api.utils.BetterBlockPos;
import baritone.api.process.IFarmLegitProcess;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

public class FarmLegitCommand extends Command {

    public FarmLegitCommand(IBaritone baritone) {
        super(baritone, "farmlegit", "fl");
    }

    @Override
    public void execute(String label, IArgConsumer args) throws CommandException {
        args.requireMax(5);
        
        // Parse mode (1, 2, or 3)
        int mode = 1;
        if (args.has(1)) {
            mode = args.getAs(Integer.class);
            if (mode < 1 || mode > 3) {
                throw new CommandInvalidStateException("Mode must be 1, 2, or 3");
            }
        }
        
        // Parse range
        int range = 0;
        if (args.has(1)) {
            range = args.getAs(Integer.class);
        }
        
        // Parse waypoint
        BetterBlockPos origin = null;
        if (args.has(1)) {
            IWaypoint[] waypoints = args.getDatatypeFor(ForWaypoints.INSTANCE);
            IWaypoint waypoint = null;
            switch (waypoints.length) {
                case 0:
                    throw new CommandInvalidStateException("No waypoints found");
                case 1:
                    waypoint = waypoints[0];
                    break;
                default:
                    throw new CommandInvalidStateException("Multiple waypoints were found");
            }
            origin = waypoint.getLocation();
        }
        
        // Parse nether wart only setting
        boolean netherWartOnly = true;
        if (args.has(1)) {
            netherWartOnly = args.getAs(Boolean.class);
        }
        
        // Parse humanity level
        int humanityLevel = 75;
        if (args.has(1)) {
            humanityLevel = args.getAs(Integer.class);
            if (humanityLevel < 0 || humanityLevel > 100) {
                throw new CommandInvalidStateException("Humanity level must be between 0 and 100");
            }
        }
        
        // Stop any existing farming processes
        baritone.getFarmProcess().onLostControl();
        
        // Get the appropriate legit process and start farming
        IFarmLegitProcess process = getLegitProcess(mode);
        process.setNetherWartOnly(netherWartOnly);
        process.setHumanityLevel(humanityLevel);
        process.farmLegit(mode, range, origin);
        
        String modeDescription = getModeDescription(mode);
        logDirect(String.format("Started legit farming mode %d (%s)", mode, modeDescription));
        
        if (netherWartOnly) {
            logDirect("Targeting only nether wart");
        }
        logDirect(String.format("Humanity level: %d%%", humanityLevel));
    }
    
    private IFarmLegitProcess getLegitProcess(int mode) throws CommandException {
        switch (mode) {
            case 1:
                return baritone.getFarmLegitV1Process();
            case 2:
                return baritone.getFarmLegitV2Process();
            case 3:
                return baritone.getFarmLegitV3Process();
            default:
                throw new CommandInvalidStateException("Invalid mode. Use 1, 2, or 3.");
        }
    }
    
    private String getModeDescription(int mode) {
        switch (mode) {
            case 1:
                return "Cautious - Most human-like, slower";
            case 2:
                return "Efficient - Balanced speed and realism";
            case 3:
                return "Advanced - Maximum realism with personality simulation";
            default:
                return "Unknown";
        }
    }

    @Override
    public Stream<String> tabComplete(String label, IArgConsumer args) throws CommandException {
        if (args.hasAny()) {
            if (args.has(4)) {
                return Stream.of("0", "25", "50", "75", "100");
            }
            if (args.has(3)) {
                return Stream.of("true", "false");
            }
            if (args.has(2)) {
                return Stream.of("~", "waypoint_name");
            }
            if (args.has(1)) {
                return Stream.of("5", "10", "20", "50");
            }
            return Stream.of("1", "2", "3");
        }
        return Stream.of("1", "2", "3");
    }

    @Override
    public String getShortDesc() {
        return "Farm nether wart with legit behavior for anti-cheat bypass";
    }

    @Override
    public List<String> getLongDesc() {
        return Arrays.asList(
                "The farmlegit command starts legit farming modes designed to bypass anti-cheat systems like NetVision.",
                "Each mode simulates different levels of human behavior with varying speeds and realism.",
                "",
                "Modes:",
                "> 1 - Cautious: Most human-like, very careful movements, frequent breaks, slower but most legit",
                "> 2 - Efficient: Balanced between speed and realism, good for most situations", 
                "> 3 - Advanced: Maximum realism with personality simulation, mood changes, and complex behavior patterns",
                "",
                "Usage:",
                "> farmlegit <mode> - Start legit farming with specified mode at current position",
                "> farmlegit <mode> <range> - Farm within specified range",
                "> farmlegit <mode> <range> <waypoint> - Farm within range from waypoint",
                "> farmlegit <mode> <range> <waypoint> <netherWartOnly> - Set whether to only farm nether wart",
                "> farmlegit <mode> <range> <waypoint> <netherWartOnly> <humanityLevel> - Set humanity level (0-100)",
                "",
                "Examples:",
                "> farmlegit 1 - Start cautious mode at current position",
                "> farmlegit 2 20 - Start efficient mode within 20 blocks",
                "> farmlegit 3 50 ~ true 90 - Start advanced mode, 50 block range, nether wart only, 90% humanity",
                "",
                "Settings (can be modified with #set):",
                "> farmLegitEnabled - Enable legit farming modes",
                "> farmLegitHumanityLevel - Default humanity level (0-100)",
                "> farmLegitMinDelay/MaxDelay - Action delay range in ticks",
                "> farmLegitMissChance - Chance to miss clicks (%)",
                "> farmLegitBreakChance - Chance to take breaks (%)",
                "> farmLegitRandomHeadMovements - Enable random head movements",
                "> farmLegitTiredSimulation - Enable fatigue simulation over time"
        );
    }
}