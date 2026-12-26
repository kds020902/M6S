package com.portvalkyrie.m6s.siege;

import net.minecraft.world.level.block.Block;

/**
 * A wall that looks like a breakable one (outer siding or brick, inner drywall or wallpaper) but never breaks: bullets
 * stop on it (not in tacz:bullet_ignore), and charges, blasts, melee and reinforcement leave it alone. On the R6
 * House blueprints only the yellow-and-black walls break; the rest of the walls are these.
 */
public class SolidWallBlock extends Block {
    /** an outer wall (siding, brick) rather than an inner one: the charge's refusal says so */
    public final boolean outer;

    public SolidWallBlock(boolean outer, Properties props) {
        super(props);
        this.outer = outer;
    }

    /** the charge's refusal: message.m6s.gadget.<this> */
    public String refusal() {
        return outer ? "outer_wall" : "solid_wall";
    }
}
