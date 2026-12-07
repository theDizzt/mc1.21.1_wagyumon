package com.wagyumon.client.battle;

/**
 * Battle move buttons must not show a hover tooltip (Cobblemon Move Inspector draws one at the end of
 * MoveTile.render). The flag is raised while move tiles render and cleared before the rest of the
 * selection screen, so only those tooltips are blocked.
 */
public final class MoveTooltipBlock {
    public static boolean active;
    private MoveTooltipBlock() {}
}
