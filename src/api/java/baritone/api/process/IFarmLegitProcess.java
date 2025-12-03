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

package baritone.api.process;

import baritone.api.utils.BetterBlockPos;
import net.minecraft.core.BlockPos;

public interface IFarmLegitProcess extends IBaritoneProcess {
    
    /**
     * Start legit farming with specified mode
     * @param mode The legit farming mode (1, 2, 3, etc.)
     * @param range The range to search for nether wart
     * @param center The center position, null for current player position
     */
    void farmLegit(int mode, int range, BlockPos center);
    
    /**
     * Get current farming mode
     * @return current mode (1, 2, 3, etc.)
     */
    int getCurrentMode();
    
    /**
     * Check if process is targeting only nether wart
     * @return true if only farming nether wart
     */
    boolean isNetherWartOnly();
    
    /**
     * Set nether wart only mode
     * @param netherWartOnly true to farm only nether wart
     */
    void setNetherWartOnly(boolean netherWartOnly);
    
    /**
     * Get the "humanity" level of current behavior
     * @return humanity level 0-100
     */
    int getHumanityLevel();
    
    /**
     * Set humanity level for behavior simulation
     * @param level humanity level 0-100
     */
    void setHumanityLevel(int level);
}