package carpetf.spectate;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Right-click hooks for special items (ghost menu items, the Rift Royale revive beacon). A handler returns true when it
 * used the click; vanilla then does nothing with it.
 */
public final class ItemHooks {
    public interface Handler {
        boolean use(ServerPlayer player, ItemStack stack);
    }

    private static final List<Handler> HANDLERS = new CopyOnWriteArrayList<>();

    private ItemHooks() {
    }

    public static void register(Handler handler) {
        HANDLERS.add(handler);
    }

    /** Called by the game-mode mixin on every right click with an item. */
    public static boolean use(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (Handler handler : HANDLERS) {
            if (handler.use(player, stack)) return true;
        }
        return false;
    }

    /** Whether the stack is one of ours (it carries a carpetf_ tag), so placing it as a block is never wanted. */
    public static boolean isSpecial(ItemStack stack) {
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().keySet().stream().anyMatch(k -> k.startsWith("carpetf_"));
    }

    /** The string tag a special item carries in its custom data, or "" for an ordinary item. */
    public static String tag(ItemStack stack, String key) {
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr(key, "");
    }

    public static ItemStack tagged(ItemStack stack, String key, String value) {
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, stack,
            tag -> tag.putString(key, value));
        return stack;
    }
}
