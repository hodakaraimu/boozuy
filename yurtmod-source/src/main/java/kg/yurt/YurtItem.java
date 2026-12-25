package kg.yurt;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Rotation;

public class YurtItem extends Item {
    public YurtItem(Properties p) { super(p); }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        if (!(c.getLevel() instanceof ServerLevel level) || c.getPlayer() == null) return InteractionResult.SUCCESS;
        BlockPos ground = c.getClickedPos();
        if (level.getBlockState(ground).canBeReplaced()) ground = ground.below();
        else if (c.getClickedFace() != Direction.UP) return InteractionResult.FAIL;

        Rotation rot = switch (c.getHorizontalDirection()) {
            case WEST -> Rotation.CLOCKWISE_90;
            case NORTH -> Rotation.CLOCKWISE_180;
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        // the floor replaces the ground block, so the yurt does not stick up
        if (!Yurts.get(level).place(level, ground, rot)) {
            c.getPlayer().displayClientMessage(Component.literal("бул жерде орун аз болор"), true);
            return InteractionResult.FAIL;
        }
        c.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }
}
