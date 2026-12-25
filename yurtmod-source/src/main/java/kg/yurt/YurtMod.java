package kg.yurt;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import java.util.*;

@Mod("yurtmod")
public class YurtMod {
    static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, "yurtmod");
    static final RegistryObject<Item> YURT = ITEMS.register("yurt", () -> new YurtItem(new Item.Properties().stacksTo(1)));
    private final Map<UUID, Hold> holds = new HashMap<>();
    private record Hold(BlockPos origin, long start, long last) {}

    public YurtMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(YURT);
        });
        MinecraftForge.EVENT_BUS.addListener(this::onClick);
        MinecraftForge.EVENT_BUS.addListener((TickEvent.LevelTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.level instanceof ServerLevel level) Yurts.get(level).tick(level);
        });
    }

    // Holding right click sends a click every 4 ticks
    private void onClick(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getEntity() instanceof ServerPlayer player) || e.getHand() != InteractionHand.MAIN_HAND) return;
        if (!player.getMainHandItem().isEmpty()) return;
        ServerLevel level = player.serverLevel();
        Yurts yurts = Yurts.get(level);
        Yurts.Yurt yurt = yurts.at(level, e.getPos());
        if (yurt == null) return;
        Block b = level.getBlockState(e.getPos()).getBlock();
        boolean usable = b instanceof DoorBlock || b instanceof ChestBlock || b instanceof BarrelBlock
                || b instanceof FurnaceBlock || b instanceof CraftingTableBlock || b instanceof BedBlock;
        if (usable && !player.isShiftKeyDown()) return;

        long now = level.getGameTime();
        Hold h = holds.get(player.getUUID());
        if (h == null || !h.origin.equals(yurt.origin) || now - h.last > 8) h = new Hold(yurt.origin, now, now);
        h = new Hold(h.origin, h.start, now);
        holds.put(player.getUUID(), h);
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);

        long held = now - h.start;
        if (held < 100) {
            player.displayClientMessage(Component.literal("■".repeat((int) held / 10) + "□".repeat(10 - (int) held / 10)), true);
            return;
        }
        holds.remove(player.getUUID());
        yurts.remove(level, yurt);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(YURT.get()));
    }
}
