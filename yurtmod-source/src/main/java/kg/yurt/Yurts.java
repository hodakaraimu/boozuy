package kg.yurt;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.saveddata.SavedData;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class Yurts extends SavedData {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final int PER_TICK = 25; // lower = slower building

    static class Yurt {
        BlockPos origin; Rotation rot; int progress;
        Map<BlockPos, BlockState> ground = new HashMap<>();
        Map<BlockPos, BlockState> plan;
    }
    private final List<Yurt> list = new ArrayList<>();

    static Yurts get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> load(level, t), Yurts::new, "yurtmod");
    }

    // positions and states of one yurt, bottom to top
    private static Map<BlockPos, BlockState> plan(ServerLevel level, BlockPos origin, Rotation rot) {
        Map<BlockPos, BlockState> map = new LinkedHashMap<>();
        BlockPos door = StructureTemplate.transform(new BlockPos(9, 0, 0), Mirror.NONE, rot, BlockPos.ZERO);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                Yurts.class.getResourceAsStream("/yurt.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split(" ");
                BlockPos local = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                BlockPos pos = StructureTemplate.transform(local, Mirror.NONE, rot, BlockPos.ZERO)
                        .offset(origin).subtract(door);
                BlockState s = BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK), p[3], false).blockState();
                map.put(pos, s.rotate(level, pos, rot));
            }
        } catch (IOException | CommandSyntaxException ex) {
            throw new IllegalStateException(ex);
        }
        return map;
    }

    private Map<BlockPos, BlockState> planOf(ServerLevel level, Yurt y) {
        if (y.plan == null) y.plan = plan(level, y.origin, y.rot);
        return y.plan;
    }

    boolean place(ServerLevel level, BlockPos origin, Rotation rot) {
        Map<BlockPos, BlockState> plan = plan(level, origin, rot);
        for (BlockPos pos : plan.keySet()) {
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) return false;
            BlockState now = level.getBlockState(pos);
            boolean floor = pos.getY() == origin.getY();
            if (floor) {
                if (level.getBlockEntity(pos) != null || now.getDestroySpeed(level, pos) < 0) return false;
            } else if (!now.canBeReplaced() || !now.getFluidState().isEmpty()) return false;
            for (Yurt o : list) if (planOf(level, o).containsKey(pos)) return false;
        }
        Yurt y = new Yurt();
        y.origin = origin; y.rot = rot; y.plan = plan;
        for (BlockPos pos : plan.keySet())
            if (pos.getY() == origin.getY()) y.ground.put(pos, level.getBlockState(pos));
        list.add(y);
        setDirty();
        return true;
    }

    void tick(ServerLevel level) {
        for (Yurt y : list) {
            Map<BlockPos, BlockState> plan = planOf(level, y);
            if (y.progress >= plan.size() || !level.hasChunkAt(y.origin)) continue;
            int i = 0, done = 0;
            for (var e : plan.entrySet()) {
                if (i++ < y.progress) continue;
                y.progress++;
                if (level.getBlockState(e.getKey()) == e.getValue()) continue;
                level.setBlock(e.getKey(), e.getValue(), FLAGS);
                if (++done >= PER_TICK) break;
            }
            if (done > 0 && level.getGameTime() % 4 == 0)
                level.playSound(null, y.origin, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1f, 1f);
            if (y.progress >= plan.size()) { // connect fences
                for (BlockPos pos : plan.keySet()) {
                    BlockState s = level.getBlockState(pos);
                    if (s.is(Blocks.DARK_OAK_FENCE))
                        level.setBlock(pos, Block.updateFromNeighbourShapes(s, level, pos), FLAGS);
                }
            }
            setDirty();
        }
    }

    // only a finished yurt can be picked up
    Yurt at(ServerLevel level, BlockPos pos) {
        for (Yurt y : list) {
            BlockState planned = planOf(level, y).get(pos);
            if (planned != null && y.progress >= y.plan.size()
                    && level.getBlockState(pos).is(planned.getBlock()) && !planned.isAir()) return y;
        }
        return null;
    }

    void remove(ServerLevel level, Yurt y) {
        Map<BlockPos, BlockState> plan = planOf(level, y);
        List<BlockPos> positions = new ArrayList<>(plan.keySet());
        Collections.reverse(positions);
        for (BlockPos pos : positions) {
            BlockState planned = plan.get(pos);
            BlockState now = level.getBlockState(pos);
            boolean ours = !planned.isAir() && now.is(planned.getBlock()); // keep player's own blocks
            if (ours && level.getBlockEntity(pos) instanceof Container c) {
                Containers.dropContents(level, pos, c); // items are not lost
                c.clearContent();
            }
            if (y.ground.containsKey(pos)) level.setBlock(pos, y.ground.get(pos), FLAGS);
            else if (ours) level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        level.playSound(null, y.origin, SoundEvents.WOOL_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
        list.remove(y);
        setDirty();
    }

    private static Yurts load(ServerLevel level, CompoundTag tag) {
        Yurts data = new Yurts();
        for (Tag t : tag.getList("yurts", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            Yurt y = new Yurt();
            y.origin = BlockPos.of(c.getLong("o"));
            y.rot = Rotation.values()[c.getInt("r")];
            y.progress = c.getInt("p");
            for (Tag g : c.getList("g", Tag.TAG_COMPOUND)) {
                CompoundTag gc = (CompoundTag) g;
                y.ground.put(BlockPos.of(gc.getLong("pos")),
                        NbtUtils.readBlockState(level.holderLookup(Registries.BLOCK), gc.getCompound("s")));
            }
            data.list.add(y);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag yurts = new ListTag();
        for (Yurt y : list) {
            CompoundTag c = new CompoundTag();
            c.putLong("o", y.origin.asLong());
            c.putInt("r", y.rot.ordinal());
            c.putInt("p", y.progress);
            ListTag g = new ListTag();
            y.ground.forEach((pos, state) -> {
                CompoundTag gc = new CompoundTag();
                gc.putLong("pos", pos.asLong());
                gc.put("s", NbtUtils.writeBlockState(state));
                g.add(gc);
            });
            c.put("g", g);
            yurts.add(c);
        }
        tag.put("yurts", yurts);
        return tag;
    }
}
