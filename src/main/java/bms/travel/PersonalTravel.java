package bms.travel;

import io.lumine.mythic.bukkit.MythicBukkit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PersonalTravel extends JavaPlugin implements Listener {
    private static final String ITEM_PREFIX = "BMS_PERSONAL_TRAVEL_";
    private static final String RETURN_SCROLL = ITEM_PREFIX + "RETURN_SCROLL";
    private static final String TELEPORT_SCROLL = ITEM_PREFIX + "TELEPORT_SCROLL";
    private static final Set<Material> HAZARDS = EnumSet.of(Material.FIRE, Material.SOUL_FIRE, Material.LAVA,
            Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.CACTUS,
            Material.POWDER_SNOW, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.POINTED_DRIPSTONE,
            Material.NETHER_PORTAL, Material.END_PORTAL, Material.END_GATEWAY);
    private final Set<UUID> traveling = new HashSet<>();
    private final Map<UUID, Long> lastPlacement = new HashMap<>();
    private YamlConfiguration data;
    private Path dataPath;
    private NamespacedKey ownerKey;
    private NamespacedKey slotKey;
    private PortalMode portalMode;

    private enum PortalMode {
        PRIVATE_ONLY, PUBLIC_ONLY, BOTH;

        boolean visible(boolean ownerOptIn) {
            return switch (this) {
                case PRIVATE_ONLY -> false;
                case PUBLIC_ONLY -> true;
                case BOTH -> ownerOptIn;
            };
        }
    }

    private enum Slot {
        WAYSTONE_1("Waystone 1", "BMS_PERSONAL_TRAVEL_Waystone_1"),
        WAYSTONE_2("Waystone 2", "BMS_PERSONAL_TRAVEL_Waystone_2"),
        PORTAL_A_1("Portal A · End 1", "BMS_SAMUS_ESSENTIALS2_A_Portal_Start_1"),
        PORTAL_A_2("Portal A · End 2", "BMS_SAMUS_ESSENTIALS2_A_Portal_End_1"),
        PORTAL_B_1("Portal B · End 1", "BMS_SAMUS_ESSENTIALS2_B_Portal_Start_1"),
        PORTAL_B_2("Portal B · End 2", "BMS_SAMUS_ESSENTIALS2_B_Portal_End_1");

        final String label;
        final String mob;

        Slot(String label, String mob) {
            this.label = label;
            this.mob = mob;
        }

        Slot partner() {
            return switch (this) {
                case PORTAL_A_1 -> PORTAL_A_2;
                case PORTAL_A_2 -> PORTAL_A_1;
                case PORTAL_B_1 -> PORTAL_B_2;
                case PORTAL_B_2 -> PORTAL_B_1;
                default -> null;
            };
        }
    }

    private record Anchor(UUID entity, Location location) {}
    private record Destination(UUID owner, Slot slot, String label) {}

    private static final class ScrollMenu implements InventoryHolder {
        private final UUID owner;
        private final List<Destination> destinations;
        private final int page;
        private Inventory inventory;

        ScrollMenu(UUID owner, List<Destination> destinations, int page) {
            this.owner = owner;
            this.destinations = destinations;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        readPortalMode();
        ownerKey = new NamespacedKey(this, "anchor_owner");
        slotKey = new NamespacedKey(this, "anchor_slot");
        dataPath = getDataFolder().toPath().resolve("anchors.yml");
        data = new YamlConfiguration();
        try {
            Files.createDirectories(dataPath.getParent());
            if (Files.exists(dataPath)) {
                data.load(dataPath.toFile());
            }
        } catch (Exception error) {
            getLogger().severe("Unable to load personal anchors: " + error.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("Personal Waystones, paired portals, and scrolls are ready.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload") && sender.hasPermission("bmspersonaltravel.admin")) {
            reloadConfig();
            readPortalMode();
            sender.sendMessage(Component.text("BMS portal mode: " + portalMode));
            return true;
        }
        if (!(sender instanceof ConsoleCommandSender) || args.length < 2) {
            return true;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        if (player == null) {
            return true;
        }
        switch (args[0]) {
            case "place" -> {
                if (args.length == 3 && slot(args[2]) != null) {
                    place(player, slot(args[2]));
                }
            }
            case "activate" -> {
                if (args.length == 3 && uuid(args[2]) != null) {
                    Entity entity = Bukkit.getEntity(uuid(args[2]));
                    if (entity != null) {
                        activate(player, entity);
                    }
                }
            }
            case "return" -> {
                if (holds(player, RETURN_SCROLL)) {
                    travel(player, player.getUniqueId(), slot(data.getString("last." + player.getUniqueId())), RETURN_SCROLL);
                }
            }
            case "menu" -> {
                if (holds(player, TELEPORT_SCROLL)) {
                    openMenu(player, 0);
                }
            }
            default -> { }
        }
        return true;
    }

    private void readPortalMode() {
        String mode = getConfig().getString("portal-mode", "BOTH");
        try {
            portalMode = PortalMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            portalMode = PortalMode.PRIVATE_ONLY;
            getLogger().warning("Invalid portal-mode. Using PRIVATE_ONLY.");
        }
    }

    private static String publicKey(UUID owner, Slot slot) {
        String pair = slot == Slot.PORTAL_A_1 || slot == Slot.PORTAL_A_2 ? "A" : "B";
        return "public-portals." + owner + "." + pair;
    }

    private boolean publicPortal(UUID owner, Slot slot) {
        return slot.partner() != null && portalMode.visible(data.getBoolean(publicKey(owner, slot)));
    }

    private void togglePortal(Player player, Slot slot) {
        if (portalMode != PortalMode.BOTH) {
            message(player, "Portal visibility is set by the server: " + portalMode + '.', NamedTextColor.YELLOW);
            return;
        }
        String key = publicKey(player.getUniqueId(), slot);
        boolean before = data.getBoolean(key);
        data.set(key, !before);
        if (!save()) {
            data.set(key, before);
            message(player, "The portal setting could not be saved.", NamedTextColor.RED);
            return;
        }
        message(player, before ? "Portal pair is now private." : "Portal pair is now public.", NamedTextColor.GREEN);
    }

    private static Slot slot(String value) {
        try {
            return value == null ? null : Slot.valueOf(value);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private static UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private boolean holds(Player player, String id) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        return !hand.isEmpty() && id.equalsIgnoreCase(MythicBukkit.inst().getItemManager().getMythicTypeFromItem(hand));
    }

    private static String path(UUID owner, Slot slot) {
        return "anchors." + owner + "." + slot;
    }

    private Anchor anchor(UUID owner, Slot slot) {
        String key = path(owner, slot);
        UUID entity = uuid(data.getString(key + ".entity"));
        World world = Bukkit.getWorld(data.getString(key + ".world", ""));
        if (entity == null || world == null) {
            return null;
        }
        return new Anchor(entity, new Location(world, data.getDouble(key + ".x"), data.getDouble(key + ".y"),
                data.getDouble(key + ".z"), (float) data.getDouble(key + ".yaw"), 0));
    }

    private void store(UUID owner, Slot slot, Anchor anchor) {
        String key = path(owner, slot);
        if (anchor == null) {
            data.set(key, null);
            return;
        }
        Location loc = anchor.location();
        data.set(key + ".entity", anchor.entity().toString());
        data.set(key + ".world", loc.getWorld().getName());
        data.set(key + ".x", loc.getX());
        data.set(key + ".y", loc.getY());
        data.set(key + ".z", loc.getZ());
        data.set(key + ".yaw", loc.getYaw());
    }

    private boolean save() {
        Path temporary = dataPath.resolveSibling("anchors.tmp");
        try {
            data.save(temporary.toFile());
            try {
                Files.move(temporary, dataPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, dataPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException error) {
            getLogger().warning("Unable to save personal anchors: " + error.getMessage());
            return false;
        }
    }

    private static boolean clear(Block block) {
        return block.isPassable() && !block.isLiquid() && !HAZARDS.contains(block.getType());
    }

    private static boolean safe(Location location) {
        World world = location.getWorld();
        int y = location.getBlockY();
        if (y <= world.getMinHeight() || y + 1 >= world.getMaxHeight() || !world.getWorldBorder().isInside(location)) {
            return false;
        }
        Block feet = location.getBlock();
        Block ground = feet.getRelative(0, -1, 0);
        return clear(feet) && clear(feet.getRelative(0, 1, 0)) && ground.getType().isSolid()
                && !HAZARDS.contains(ground.getType());
    }

    private void place(Player player, Slot slot) {
        if (!holds(player, ITEM_PREFIX + slot) || !player.isValid()) {
            return;
        }
        UUID owner = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - lastPlacement.getOrDefault(owner, 0L) < 650) {
            return;
        }
        lastPlacement.put(owner, now);
        Block floor = player.getTargetBlockExact(5, FluidCollisionMode.NEVER);
        if (floor == null) {
            message(player, "Aim at a solid floor to place " + slot.label + '.', NamedTextColor.RED);
            return;
        }
        Block feet = floor.getRelative(0, 1, 0);
        Location location = feet.getLocation().add(0.5, 0, 0.5);
        location.setYaw(player.getYaw());
        if (!safe(location) || !feet.isEmpty() || !feet.getRelative(0, 1, 0).isEmpty()) {
            message(player, "Choose a clear, safe space for " + slot.label + '.', NamedTextColor.RED);
            return;
        }
        for (Entity entity : location.getWorld().getNearbyEntities(location, 0.65, 0.75, 0.65)) {
            if (entity.getPersistentDataContainer().has(ownerKey)) {
                message(player, "That space already has a travel anchor.", NamedTextColor.RED);
                return;
            }
        }
        Entity created;
        try {
            created = MythicBukkit.inst().getAPIHelper().spawnMythicMob(slot.mob, location);
        } catch (Exception error) {
            getLogger().warning("Unable to spawn " + slot.mob + ": " + error.getMessage());
            message(player, "The travel anchor could not be placed.", NamedTextColor.RED);
            return;
        }
        if (created == null || !created.isValid()) {
            message(player, "The travel anchor could not be placed.", NamedTextColor.RED);
            return;
        }
        EntityPlaceEvent check = new EntityPlaceEvent(created, player, floor, BlockFace.UP, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(check);
        if (check.isCancelled() || !holds(player, ITEM_PREFIX + slot)) {
            remove(created);
            message(player, "You cannot place a travel anchor here.", NamedTextColor.RED);
            return;
        }
        created.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
        created.getPersistentDataContainer().set(slotKey, PersistentDataType.STRING, slot.name());
        Anchor previous = anchor(owner, slot);
        String lastKey = "last." + owner;
        String nameKey = "names." + owner;
        String last = data.getString(lastKey);
        String previousName = data.getString(nameKey);
        store(owner, slot, new Anchor(created.getUniqueId(), location));
        data.set(nameKey, player.getName());
        if (slot.partner() == null) {
            data.set(lastKey, slot.name());
        }
        if (!save()) {
            store(owner, slot, previous);
            data.set(lastKey, last);
            data.set(nameKey, previousName);
            remove(created);
            message(player, "The travel anchor could not be saved.", NamedTextColor.RED);
            return;
        }
        if (previous != null) {
            Entity previousEntity = Bukkit.getEntity(previous.entity());
            if (previousEntity != null) {
                remove(previousEntity);
            }
        }
        message(player, slot.label + (previous == null ? " placed." : " moved."), NamedTextColor.GREEN);
    }

    private void activate(Player player, Entity entity) {
        UUID owner = uuid(entity.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
        Slot slot = slot(entity.getPersistentDataContainer().get(slotKey, PersistentDataType.STRING));
        if (owner == null || slot == null) {
            return;
        }
        boolean owns = player.getUniqueId().equals(owner);
        if (!owns && !publicPortal(owner, slot)) {
            message(player, "This travel anchor belongs to another player.", NamedTextColor.RED);
            return;
        }
        Anchor current = anchor(owner, slot);
        if (current == null || !current.entity().equals(entity.getUniqueId()) || player.getWorld() != entity.getWorld()
                || player.getLocation().distanceSquared(entity.getLocation()) > 36) {
            return;
        }
        if (slot.partner() != null) {
            if (owns && player.isSneaking()) {
                togglePortal(player, slot);
            } else {
                travel(player, owner, slot.partner(), null);
            }
            return;
        }
        String lastKey = "last." + player.getUniqueId();
        String previous = data.getString(lastKey);
        if (!slot.name().equals(previous)) {
            data.set(lastKey, slot.name());
            if (!save()) {
                data.set(lastKey, previous);
                message(player, "Your return point could not be saved.", NamedTextColor.RED);
                return;
            }
        }
        message(player, "Return point set to " + slot.label + '.', NamedTextColor.GREEN);
    }

    private void openMenu(Player player, int requestedPage) {
        UUID viewer = player.getUniqueId();
        List<Destination> destinations = new ArrayList<>();
        destinations.add(new Destination(viewer, Slot.WAYSTONE_1, Slot.WAYSTONE_1.label));
        destinations.add(new Destination(viewer, Slot.WAYSTONE_2, Slot.WAYSTONE_2.label));
        var anchors = data.getConfigurationSection("anchors");
        List<Destination> portals = new ArrayList<>();
        if (anchors != null) {
            for (String key : anchors.getKeys(false)) {
                UUID owner = uuid(key);
                if (owner == null) {
                    continue;
                }
                for (Slot slot : Slot.values()) {
                    if (slot.partner() != null && (owner.equals(viewer) || publicPortal(owner, slot))
                            && anchor(owner, slot) != null && anchor(owner, slot.partner()) != null) {
                        String ownerName = owner.equals(viewer) ? "Your" : data.getString("names." + owner, "Player") + "'s";
                        portals.add(new Destination(owner, slot, ownerName + " " + slot.label));
                    }
                }
            }
        }
        portals.sort(Comparator.comparing(Destination::label).thenComparing(Destination::owner));
        destinations.addAll(portals);
        int page = Math.clamp(requestedPage, 0, (destinations.size() - 1) / 45);
        ScrollMenu menu = new ScrollMenu(viewer, List.copyOf(destinations), page);
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("Waystones & Portals"));
        int start = page * 45;
        for (int i = start; i < Math.min(start + 45, destinations.size()); i++) {
            Destination destination = destinations.get(i);
            boolean placed = anchor(destination.owner(), destination.slot()) != null;
            Material material = destination.slot().partner() == null ? Material.LODESTONE : Material.ENDER_EYE;
            menu.inventory.setItem(i - start, icon(placed ? material : Material.GRAY_DYE,
                    destination.label() + (placed ? "" : " · Unplaced"), placed ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        }
        if (page > 0) {
            menu.inventory.setItem(45, icon(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        }
        if (start + 45 < destinations.size()) {
            menu.inventory.setItem(53, icon(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        }
        player.openInventory(menu.inventory);
    }

    private static ItemStack icon(Material material, String title, NamedTextColor color) {
        ItemStack icon = new ItemStack(material);
        icon.editMeta(meta -> meta.displayName(Component.text(title, color)));
        return icon;
    }

    @EventHandler
    public void menuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ScrollMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !menu.owner.equals(player.getUniqueId())) {
            return;
        }
        int raw = event.getRawSlot();
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.getOpenInventory().getTopInventory().getHolder() != menu || !holds(player, TELEPORT_SCROLL)) {
                return;
            }
            int index = menu.page * 45 + raw;
            if (raw >= 0 && raw < 45 && index < menu.destinations.size()) {
                Destination choice = menu.destinations.get(index);
                travel(player, choice.owner(), choice.slot(), TELEPORT_SCROLL);
            } else if (raw == 45 && menu.page > 0) {
                openMenu(player, menu.page - 1);
            } else if (raw == 53 && (menu.page + 1) * 45 < menu.destinations.size()) {
                openMenu(player, menu.page + 1);
            }
        });
    }

    @EventHandler
    public void menuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof ScrollMenu) {
            event.setCancelled(true);
        }
    }

    private boolean permitted(Player player, UUID owner, Slot slot, String scroll) {
        if (slot.partner() == null) {
            return owner.equals(player.getUniqueId());
        }
        if (scroll != null) {
            return (owner.equals(player.getUniqueId()) || publicPortal(owner, slot)) && anchor(owner, slot.partner()) != null;
        }
        return owner.equals(player.getUniqueId()) || publicPortal(owner, slot);
    }

    private void travel(Player player, UUID owner, Slot slot, String scroll) {
        Anchor target = slot == null ? null : anchor(owner, slot);
        if (target == null) {
            message(player, scroll == null ? "This portal's other end has not been placed." : "The destination is unavailable.", NamedTextColor.RED);
            return;
        }
        if (!permitted(player, owner, slot, scroll)) {
            message(player, "The destination is private or unavailable.", NamedTextColor.RED);
            return;
        }
        if (!traveling.add(player.getUniqueId())) {
            return;
        }
        Location destination = target.location();
        destination.getWorld().getChunkAtAsync(destination, false).whenComplete((chunk, failure) -> {
            if (isEnabled()) {
                Bukkit.getScheduler().runTask(this, () -> complete(player, owner, slot, target, scroll, chunk, failure));
            }
        });
    }

    private void complete(Player player, UUID owner, Slot slot, Anchor target, String scroll, Chunk chunk, Throwable failure) {
        traveling.remove(player.getUniqueId());
        if (!player.isOnline() || !player.isValid() || player.isDead() || (scroll != null && !holds(player, scroll))) {
            return;
        }
        Anchor current = anchor(owner, slot);
        Location destination = target.location();
        if (failure != null || chunk == null || current == null || !current.entity().equals(target.entity())
                || !permitted(player, owner, slot, scroll)) {
            message(player, "The destination is unavailable or blocked.", NamedTextColor.RED);
            return;
        }
        Entity marker = null;
        for (Entity entity : chunk.getEntities()) {
            if (entity.getUniqueId().equals(target.entity())) {
                marker = entity;
                break;
            }
        }
        if (marker == null
                || !owner.toString().equals(marker.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING))
                || !safe(destination)) {
            message(player, "The destination is unavailable or blocked.", NamedTextColor.RED);
            return;
        }
        ItemStack reserved = null;
        if (scroll != null) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            reserved = hand.asQuantity(1);
            player.getInventory().setItemInMainHand(hand.getAmount() == 1 ? null : hand.asQuantity(hand.getAmount() - 1));
        }
        boolean succeeded = false;
        try {
            succeeded = player.teleport(destination, PlayerTeleportEvent.TeleportCause.PLUGIN);
        } finally {
            if (!succeeded && reserved != null) {
                for (ItemStack leftover : player.getInventory().addItem(reserved).values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), leftover);
                }
            }
        }
        if (succeeded) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof ScrollMenu) {
                player.closeInventory();
            }
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.85F, 1.05F);
        } else {
            message(player, "Travel was cancelled.", NamedTextColor.RED);
        }
    }

    private void remove(Entity entity) {
        var active = MythicBukkit.inst().getAPIHelper().getMythicMobInstance(entity);
        if (active == null) {
            entity.remove();
        } else {
            active.remove();
        }
    }

    @EventHandler
    public void cleanOldAnchors(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            var tags = entity.getPersistentDataContainer();
            UUID owner = uuid(tags.get(ownerKey, PersistentDataType.STRING));
            Slot slot = slot(tags.get(slotKey, PersistentDataType.STRING));
            if (owner != null && slot != null) {
                Anchor current = anchor(owner, slot);
                if (current == null || !current.entity().equals(entity.getUniqueId())) {
                    Bukkit.getScheduler().runTask(this, () -> remove(entity));
                }
            }
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        lastPlacement.remove(event.getPlayer().getUniqueId());
    }

    private static void message(Player player, String text, NamedTextColor color) {
        player.sendActionBar(Component.text(text, color));
    }
}
