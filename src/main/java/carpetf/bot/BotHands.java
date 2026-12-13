package carpetf.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The bot's hands and hotbar, with a player's limits: only hotbar items can be held, switching slots takes a moment
 * ({@link Skill#switchTicks}), and an item that's only in the inventory has to be moved to the hotbar first, with
 * the inventory open ({@link Refill}). Items are used where the crosshair actually is: placing a block or pouring
 * water only works once {@link Aim} has turned the head there.
 */
final class BotHands {
    static final double BLOCK_REACH = 4.5;
    static final int HOTBAR = Inventory.SELECTION_SIZE;
    /** At most this many items wait for the next inventory refill. */
    private static final int MAX_WANTED = 8;

    private final FakePlayer bot;
    private int switchedAt = -100;
    /** Items the bot reached for that were only in its inventory, to drag to the hotbar next time it's open. */
    private final List<Predicate<ItemStack>> wanted = new ArrayList<>();
    /** The hotbar as the kit had it, so used-up slots get refilled with the same item. */
    private @Nullable Item[] layout;

    BotHands(FakePlayer bot) {
        this.bot = bot;
    }

    // --- finding ---

    /** @return the inventory slot (0-35) of a matching item, the held one first, or -1 */
    int find(Predicate<ItemStack> match) {
        Inventory inv = bot.getInventory();
        if (match.test(inv.getItem(inv.getSelectedSlot()))) {
            return inv.getSelectedSlot();
        }
        for (int i = 0; i < inv.getNonEquipmentItems().size(); i++) {
            if (match.test(inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /** @return the hotbar slot (0-8) of a matching item, the held one first, or -1 */
    int findHotbar(Predicate<ItemStack> match) {
        Inventory inv = bot.getInventory();
        if (match.test(inv.getItem(inv.getSelectedSlot()))) {
            return inv.getSelectedSlot();
        }
        for (int i = 0; i < HOTBAR; i++) {
            if (match.test(inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /** Anywhere in the inventory. */
    boolean has(Predicate<ItemStack> match) {
        return find(match) >= 0;
    }

    /** How many it has, anywhere in the inventory. */
    int count(Predicate<ItemStack> match) {
        Inventory inv = bot.getInventory();
        int total = 0;
        for (int i = 0; i < inv.getNonEquipmentItems().size(); i++) {
            ItemStack stack = inv.getItem(i);
            if (match.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** On the hotbar, so it can be used without opening the inventory. */
    boolean onHotbar(Predicate<ItemStack> match) {
        return findHotbar(match) >= 0;
    }

    /**
     * True if the item can be used soon: on the hotbar, or else asked for at the next inventory refill (then false).
     */
    boolean ready(Predicate<ItemStack> match) {
        if (onHotbar(match)) {
            return true;
        }
        if (has(match)) {
            want(match);
        }
        return false;
    }

    // --- holding ---

    /**
     * Selects a matching hotbar item. Items only in the inventory are asked for at the next refill instead.
     *
     * @return true once it's in hand and the hotbar switch is done, so it can be used this tick
     */
    boolean hold(Predicate<ItemStack> match) {
        if (!match.test(bot.getMainHandItem())) {
            int slot = findHotbar(match);
            if (slot < 0) {
                if (has(match)) {
                    want(match);
                }
                return false;
            }
            bot.getInventory().setSelectedSlot(slot);
            switchedAt = bot.tickCount;
        }
        return bot.tickCount - switchedAt >= bot.skill().switchTicks;
    }

    boolean holding(Predicate<ItemStack> match) {
        return match.test(bot.getMainHandItem());
    }

    /**
     * Selects a hotbar item and uses it this very tick, like a practised hotbar flick in the same tick as the click
     * (stun slams, breach swaps). The held item's attack damage and charge only update at the end of the tick, which
     * is the vanilla behaviour those techniques rely on. @return false if it's not on the hotbar
     */
    boolean holdNow(Predicate<ItemStack> match) {
        int slot = findHotbar(match);
        if (slot < 0) {
            return false;
        }
        if (bot.getInventory().getSelectedSlot() != slot) {
            bot.getInventory().setSelectedSlot(slot);
            switchedAt = bot.tickCount - bot.skill().switchTicks;
        }
        return true;
    }

    // --- the inventory, used while it's open (see Refill) ---

    /** Asks for an inventory item at the next refill (once, however often it's asked for). */
    void want(Predicate<ItemStack> match) {
        int slot = inventorySlot(match);
        if (slot < 0 || wanted.size() >= MAX_WANTED) {
            return;
        }
        ItemStack stack = bot.getInventory().getItem(slot);
        for (Predicate<ItemStack> already : wanted) {
            if (already.test(stack)) {
                return;
            }
        }
        wanted.add(match);
    }

    /** Items to move to the hotbar at the next refill: ones it reached for, and used-up kit slots. */
    boolean needsRefill() {
        wanted.removeIf(match -> onHotbar(match) || !has(match));
        return !wanted.isEmpty() || restockSlot() >= 0;
    }

    List<Predicate<ItemStack>> wanted() {
        return wanted;
    }

    /** Remembers the hotbar as the kit laid it out. */
    void rememberLayout() {
        layout = new Item[HOTBAR];
        for (int i = 0; i < HOTBAR; i++) {
            ItemStack stack = bot.getInventory().getItem(i);
            layout[i] = stack.isEmpty() ? null : stack.getItem();
        }
    }

    /** A hotbar slot that's empty but had an item in the kit, while more of that item is in the inventory, or -1. */
    int restockSlot() {
        if (layout == null) {
            return -1;
        }
        Inventory inv = bot.getInventory();
        for (int i = 0; i < HOTBAR; i++) {
            Item item = layout[i];
            if (item != null && inv.getItem(i).isEmpty() && inventorySlot(s -> s.is(item)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    /** Fills a used-up hotbar slot with more of the same item. @return false if there was nothing to restock */
    boolean restock() {
        int slot = restockSlot();
        if (slot < 0 || layout == null) {
            return false;
        }
        Item item = layout[slot];
        swap(slot, inventorySlot(s -> s.is(item)));
        return true;
    }

    /** Drags a matching inventory item to the hotbar. @return false if there is none off the hotbar */
    boolean moveToHotbar(Predicate<ItemStack> match) {
        int from = inventorySlot(match);
        if (from < 0 || onHotbar(match)) {
            return false;
        }
        swap(spareHotbarSlot(), from);
        return true;
    }

    /** @return the main-inventory slot (9-35) of a matching item, or -1 */
    int inventorySlot(Predicate<ItemStack> match) {
        Inventory inv = bot.getInventory();
        for (int i = HOTBAR; i < inv.getNonEquipmentItems().size(); i++) {
            if (match.test(inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /** An empty hotbar slot, else one holding nothing the bot fights with. */
    private int spareHotbarSlot() {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < HOTBAR; i++) {
            if (inv.getItem(i).isEmpty()) {
                return i;
            }
        }
        for (int i = HOTBAR - 1; i >= 0; i--) {
            ItemStack stack = inv.getItem(i);
            if (!ItemKinds.isMelee(stack) && !stack.is(Items.TOTEM_OF_UNDYING) && !ItemKinds.isShield(stack)
                && !ItemKinds.isGoldenApple(stack) && !ItemKinds.isExplosiveOrBow(stack) && i != inv.getSelectedSlot()) {
                return i;
            }
        }
        return HOTBAR - 1;
    }

    void swap(int a, int b) {
        Inventory inv = bot.getInventory();
        ItemStack first = inv.getItem(a);
        inv.setItem(a, inv.getItem(b));
        inv.setItem(b, first);
    }

    /** Swaps an inventory slot with the offhand, like pressing F on it. */
    void swapWithOffhand(int slot) {
        Inventory inv = bot.getInventory();
        ItemStack offhand = bot.getOffhandItem();
        bot.setItemSlot(EquipmentSlot.OFFHAND, inv.getItem(slot));
        inv.setItem(slot, offhand);
    }

    // --- using ---

    /** Right-clicks with the held item. @return true if something happened */
    boolean use() {
        return use(InteractionHand.MAIN_HAND);
    }

    boolean use(InteractionHand hand) {
        ItemStack stack = bot.getItemInHand(hand);
        if (stack.isEmpty() || bot.getCooldowns().isOnCooldown(stack)) {
            return false;
        }
        // One right-click at a time: a raised shield (or anything else in use) comes down first, so a bot never
        // blocks while it throws a pearl, potion or wind charge.
        if (bot.isUsingItem() && bot.getUsedItemHand() != hand) {
            bot.stopUsingItem();
        }
        InteractionResult result = bot.gameMode.useItem(bot, bot.level(), stack, hand);
        return result.consumesAction();
    }

    /**
     * Right-clicks the block under the crosshair with the held item, if that puts a block at {@code placeAt}.
     *
     * @return true if it was placed
     */
    boolean placeAt(BlockPos placeAt) {
        BlockHitResult hit = rayTrace(ClipContext.Fluid.NONE);
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().relative(hit.getDirection()).equals(placeAt)) {
            return false;
        }
        return useOn(hit);
    }

    /** Right-clicks the block under the crosshair, if it's this one (e.g. the block it's pillaring on). */
    boolean useOnBlock(BlockPos clicked) {
        BlockHitResult hit = rayTrace(ClipContext.Fluid.NONE);
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(clicked) && useOn(hit);
    }

    private boolean useOn(BlockHitResult hit) {
        InteractionResult result = bot.gameMode.useItemOn(bot, bot.level(), bot.getMainHandItem(),
            InteractionHand.MAIN_HAND, hit);
        if (result.consumesAction()) {
            swing();
        }
        return result.consumesAction();
    }

    void swing() {
        bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
    }

    /** What a bucket or block placement would hit if used now. */
    BlockHitResult rayTrace(ClipContext.Fluid fluid) {
        Vec3 eye = bot.getEyePosition();
        Vec3 end = eye.add(bot.getLookAngle().scale(BLOCK_REACH));
        return bot.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluid, bot));
    }

    // --- looking (only Aim turns the head) ---

    void setRotation(float yaw, float pitch) {
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setYBodyRot(yaw);
        bot.setXRot(Mth.clamp(pitch, -90f, 90f));
    }

    float yawTo(Vec3 at) {
        Vec3 eye = bot.getEyePosition();
        return (float) (Mth.atan2(at.z - eye.z, at.x - eye.x) * Mth.RAD_TO_DEG) - 90f;
    }

    float pitchTo(Vec3 at) {
        Vec3 eye = bot.getEyePosition();
        double dx = at.x - eye.x;
        double dz = at.z - eye.z;
        return (float) -(Mth.atan2(at.y - eye.y, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
    }

    /**
     * Pitch (Minecraft convention: negative is up) to throw something so it lands at a point {@code horizontal}
     * blocks away and {@code dy} blocks higher. Uses the flatter of the two arcs and adds a little distance to make
     * up for air drag. @return null if out of range
     */
    static @Nullable Float launchPitch(double horizontal, double dy, double speed, double gravity) {
        double d = Math.max(0.1, horizontal * (1 + horizontal * 0.006));
        double v2 = speed * speed;
        double disc = v2 * v2 - gravity * (gravity * d * d + 2 * dy * v2);
        if (disc < 0) {
            return null;
        }
        return (float) -Math.toDegrees(Math.atan((v2 - Math.sqrt(disc)) / (gravity * d)));
    }
}
