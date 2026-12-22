package carpetf.menu;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A server-side menu: an ordinary chest screen whose items are buttons, so it works for every client (vanilla,
 * Lunar, anything) with nothing installed. Items can't be taken out; clicks run the button's action.
 */
public abstract class Menu {
    public enum Click { LEFT, RIGHT, SHIFT }

    private static final List<Runnable> PENDING = new ArrayList<>();

    protected final ServerPlayer player;
    private final int rows;
    private final SimpleContainer items;
    private final Map<Integer, Consumer<Click>> actions = new HashMap<>();

    protected Menu(ServerPlayer player, int rows) {
        this.player = player;
        this.rows = rows;
        this.items = new SimpleContainer(rows * 9);
    }

    protected abstract Component title();

    /** Puts the buttons in place. Called on open and after every click. */
    protected abstract void draw();

    public final void open() {
        render();
        player.openMenu(new SimpleMenuProvider((id, inventory, who) -> view = new View(id, inventory), title()));
    }

    private @org.jspecify.annotations.Nullable View view;
    private boolean live;
    private static final List<Menu> LIVE = new ArrayList<>();

    /** Redrawn twice a second while it stays open (for menus showing something that changes, like a bot's items). */
    protected final void live() {
        live = true;
    }

    private static void tickLive() {
        LIVE.removeIf(menu -> menu.view == null || menu.player.containerMenu != menu.view || menu.player.isRemoved());
        if (LIVE.isEmpty()) return;
        if (LIVE.get(0).player.level().getServer().getTickCount() % 10 != 0) return;
        for (Menu menu : LIVE) {
            if (!menu.allowed()) {
                menu.close();
                continue;
            }
            menu.render();
            menu.view.sendAllDataToRemote();
        }
    }

    protected final void button(int slot, ItemStack icon, Consumer<Click> action) {
        items.setItem(slot, icon);
        actions.put(slot, action);
    }

    protected final void icon(int slot, ItemStack icon) {
        items.setItem(slot, icon);
    }

    /** Opens another menu (next tick, so it never happens in the middle of handling a click). */
    protected final void go(Menu next) {
        PENDING.add(next::open);
    }

    protected final void close() {
        PENDING.add(player::closeContainer);
    }

    /** Runs something after closing the menu, e.g. starting a duel. */
    protected final void closeThen(Runnable action) {
        PENDING.add(() -> {
            player.closeContainer();
            action.run();
        });
    }

    protected final int size() {
        return rows * 9;
    }

    /** Called every server tick. */
    public static void runPending() {
        tickLive();
        if (PENDING.isEmpty()) {
            return;
        }
        List<Runnable> now = new ArrayList<>(PENDING);
        PENDING.clear();
        now.forEach(Runnable::run);
    }

    /** The server stopped: open menus hold on to their player and through them the whole world. */
    public static void clear() {
        LIVE.clear();
        PENDING.clear();
    }

    /** Asked again on every click and redraw: someone who loses operator can't keep using an open admin menu. */
    protected boolean allowed() {
        return true;
    }

    /** Server operators get the admin buttons. */
    public static boolean isAdmin(ServerPlayer player) {
        return Commands.<CommandSourceStack>hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack());
    }

    private void render() {
        items.clearContent();
        actions.clear();
        for (int i = 0; i < size(); i++) {
            items.setItem(i, Icons.filler());
        }
        draw();
    }

    private static MenuType<ChestMenu> type(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
    }

    private final class View extends ChestMenu {
        View(int id, Inventory inventory) {
            super(type(rows), id, inventory, items, rows);
            if (live && !LIVE.contains(Menu.this)) LIVE.add(Menu.this);
        }

        @Override
        public void clicked(int slot, int button, ContainerInput input, Player who) {
            if (!allowed()) {
                close();
            } else if (slot >= 0 && slot < size() && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
                Consumer<Click> action = actions.get(slot);
                if (action != null) {
                    Icons.clickSound(player);
                    action.accept(input == ContainerInput.QUICK_MOVE ? Click.SHIFT : button == 1 ? Click.RIGHT : Click.LEFT);
                    render();
                }
            }
            // Resend everything so the client drops whatever it predicted it picked up.
            sendAllDataToRemote();
        }

        @Override
        public ItemStack quickMoveStack(Player who, int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player who) {
            return true;
        }
    }
}
