/*
 * Decompiled with CFR 0.152.
 */
package bms.travel;

import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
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
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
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
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class PersonalTravel
extends JavaPlugin
implements Listener {
    private static final String ITEM_PREFIX = "BMS_PERSONAL_TRAVEL_";
    private static final String RETURN_SCROLL = "BMS_PERSONAL_TRAVEL_RETURN_SCROLL";
    private static final String TELEPORT_SCROLL = "BMS_PERSONAL_TRAVEL_TELEPORT_SCROLL";
    private static final Set<Material> HAZARDS = EnumSet.of(Material.FIRE, new Material[]{Material.SOUL_FIRE, Material.LAVA, Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.CACTUS, Material.POWDER_SNOW, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.POINTED_DRIPSTONE, Material.NETHER_PORTAL, Material.END_PORTAL, Material.END_GATEWAY});
    private final Set<UUID> traveling = new HashSet<UUID>();
    private final Map<UUID, Long> lastPlacement = new HashMap<UUID, Long>();
    private YamlConfiguration data;
    private Path dataPath;
    private NamespacedKey ownerKey;
    private NamespacedKey slotKey;
    private PortalMode portalMode;

    public void onEnable() {
        this.saveDefaultConfig();
        this.readPortalMode();
        this.ownerKey = new NamespacedKey((Plugin)this, "anchor_owner");
        this.slotKey = new NamespacedKey((Plugin)this, "anchor_slot");
        this.dataPath = this.getDataFolder().toPath().resolve("anchors.yml");
        this.data = new YamlConfiguration();
        try {
            Files.createDirectories(this.dataPath.getParent(), new FileAttribute[0]);
            if (Files.exists(this.dataPath, new LinkOption[0])) {
                this.data.load(this.dataPath.toFile());
            }
        }
        catch (Exception exception) {
            this.getLogger().severe("Unable to load personal anchors: " + exception.getMessage());
            this.getServer().getPluginManager().disablePlugin((Plugin)this);
            return;
        }
        this.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)this);
        this.getLogger().info("Personal Waystones, paired portals, and scrolls are ready.");
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("reload") && commandSender.hasPermission("bmspersonaltravel.admin")) {
            this.reloadConfig();
            this.readPortalMode();
            commandSender.sendMessage((Component)Component.text((String)("BMS portal mode: " + String.valueOf((Object)this.portalMode))));
            return true;
        }
        if (!(commandSender instanceof ConsoleCommandSender) || stringArray.length < 2) {
            return true;
        }
        Player player = Bukkit.getPlayerExact((String)stringArray[1]);
        if (player == null) {
            return true;
        }
        switch (stringArray[0]) {
            case "place": {
                if (stringArray.length != 3 || PersonalTravel.slot(stringArray[2]) == null) break;
                this.place(player, PersonalTravel.slot(stringArray[2]));
                break;
            }
            case "activate": {
                Entity entity;
                if (stringArray.length != 3 || PersonalTravel.uuid(stringArray[2]) == null || (entity = Bukkit.getEntity((UUID)PersonalTravel.uuid(stringArray[2]))) == null) break;
                this.activate(player, entity);
                break;
            }
            case "return": {
                if (!this.holds(player, RETURN_SCROLL)) break;
                this.travel(player, player.getUniqueId(), PersonalTravel.slot(this.data.getString("last." + String.valueOf(player.getUniqueId()))), RETURN_SCROLL);
                break;
            }
            case "menu": {
                if (!this.holds(player, TELEPORT_SCROLL)) break;
                this.openMenu(player, 0);
                break;
            }
        }
        return true;
    }

    private void readPortalMode() {
        String string = this.getConfig().getString("portal-mode", "BOTH");
        try {
            this.portalMode = PortalMode.valueOf(string.trim().toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException illegalArgumentException) {
            this.portalMode = PortalMode.PRIVATE_ONLY;
            this.getLogger().warning("Invalid portal-mode. Using PRIVATE_ONLY.");
        }
    }

    private static String publicKey(UUID uUID, Slot slot) {
        String string = slot == Slot.PORTAL_A_1 || slot == Slot.PORTAL_A_2 ? "A" : "B";
        return "public-portals." + String.valueOf(uUID) + "." + string;
    }

    private boolean publicPortal(UUID uUID, Slot slot) {
        return slot.partner() != null && this.portalMode.visible(this.data.getBoolean(PersonalTravel.publicKey(uUID, slot)));
    }

    private void togglePortal(Player player, Slot slot) {
        String string;
        if (this.portalMode != PortalMode.BOTH) {
            PersonalTravel.message(player, "Portal visibility is set by the server: " + String.valueOf((Object)this.portalMode) + ".", NamedTextColor.YELLOW);
            return;
        }
        boolean bl = this.data.getBoolean(string = PersonalTravel.publicKey(player.getUniqueId(), slot));
        this.data.set(string, (Object)(!bl ? 1 : 0));
        if (!this.save()) {
            this.data.set(string, (Object)bl);
            PersonalTravel.message(player, "The portal setting could not be saved.", NamedTextColor.RED);
            return;
        }
        PersonalTravel.message(player, bl ? "Portal pair is now private." : "Portal pair is now public.", NamedTextColor.GREEN);
    }

    private static Slot slot(String string) {
        try {
            return string == null ? null : Slot.valueOf(string);
        }
        catch (IllegalArgumentException illegalArgumentException) {
            return null;
        }
    }

    private static UUID uuid(String string) {
        try {
            return string == null ? null : UUID.fromString(string);
        }
        catch (IllegalArgumentException illegalArgumentException) {
            return null;
        }
    }

    private boolean holds(Player player, String string) {
        ItemStack itemStack = player.getInventory().getItemInMainHand();
        return !itemStack.isEmpty() && string.equalsIgnoreCase(MythicBukkit.inst().getItemManager().getMythicTypeFromItem(itemStack));
    }

    private static String path(UUID uUID, Slot slot) {
        return "anchors." + String.valueOf(uUID) + "." + String.valueOf((Object)slot);
    }

    private Anchor anchor(UUID uUID, Slot slot) {
        String string = PersonalTravel.path(uUID, slot);
        UUID uUID2 = PersonalTravel.uuid(this.data.getString(string + ".entity"));
        World world = Bukkit.getWorld((String)this.data.getString(string + ".world", ""));
        if (uUID2 == null || world == null) {
            return null;
        }
        return new Anchor(uUID2, new Location(world, this.data.getDouble(string + ".x"), this.data.getDouble(string + ".y"), this.data.getDouble(string + ".z"), (float)this.data.getDouble(string + ".yaw"), 0.0f));
    }

    private void store(UUID uUID, Slot slot, Anchor anchor) {
        String string = PersonalTravel.path(uUID, slot);
        if (anchor == null) {
            this.data.set(string, null);
            return;
        }
        Location location = anchor.location();
        this.data.set(string + ".entity", (Object)anchor.entity().toString());
        this.data.set(string + ".world", (Object)location.getWorld().getName());
        this.data.set(string + ".x", (Object)location.getX());
        this.data.set(string + ".y", (Object)location.getY());
        this.data.set(string + ".z", (Object)location.getZ());
        this.data.set(string + ".yaw", (Object)Float.valueOf(location.getYaw()));
    }

    private boolean save() {
        Path path = this.dataPath.resolveSibling("anchors.tmp");
        try {
            this.data.save(path.toFile());
            try {
                Files.move(path, this.dataPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move(path, this.dataPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        }
        catch (IOException iOException) {
            this.getLogger().warning("Unable to save personal anchors: " + iOException.getMessage());
            return false;
        }
    }

    private static boolean clear(Block block) {
        return block.isPassable() && !block.isLiquid() && !HAZARDS.contains(block.getType());
    }

    private static boolean safe(Location location) {
        World world = location.getWorld();
        int n = location.getBlockY();
        if (n <= world.getMinHeight() || n + 1 >= world.getMaxHeight() || !world.getWorldBorder().isInside(location)) {
            return false;
        }
        Block block = location.getBlock();
        Block block2 = block.getRelative(0, -1, 0);
        return PersonalTravel.clear(block) && PersonalTravel.clear(block.getRelative(0, 1, 0)) && block2.getType().isSolid() && !HAZARDS.contains(block2.getType());
    }

    private void place(Player player, Slot slot) {
        Entity entity;
        Entity entity2;
        Entity entity32;
        if (!this.holds(player, ITEM_PREFIX + String.valueOf((Object)slot)) || !player.isValid()) {
            return;
        }
        UUID uUID = player.getUniqueId();
        long l = System.currentTimeMillis();
        if (l - this.lastPlacement.getOrDefault(uUID, 0L) < 650L) {
            return;
        }
        this.lastPlacement.put(uUID, l);
        Block block = player.getTargetBlockExact(5, FluidCollisionMode.NEVER);
        if (block == null) {
            PersonalTravel.message(player, "Aim at a solid floor to place " + slot.label + ".", NamedTextColor.RED);
            return;
        }
        Block block2 = block.getRelative(0, 1, 0);
        Location location = block2.getLocation().add(0.5, 0.0, 0.5);
        location.setYaw(player.getYaw());
        if (!(PersonalTravel.safe(location) && block2.isEmpty() && block2.getRelative(0, 1, 0).isEmpty())) {
            PersonalTravel.message(player, "Choose a clear, safe space for " + slot.label + ".", NamedTextColor.RED);
            return;
        }
        for (Entity entity32 : location.getWorld().getNearbyEntities(location, 0.65, 0.75, 0.65)) {
            if (!entity32.getPersistentDataContainer().has(this.ownerKey)) continue;
            PersonalTravel.message(player, "That space already has a travel anchor.", NamedTextColor.RED);
            return;
        }
        try {
            entity2 = MythicBukkit.inst().getAPIHelper().spawnMythicMob(slot.mob, location);
        }
        catch (Exception exception) {
            this.getLogger().warning("Unable to spawn " + slot.mob + ": " + exception.getMessage());
            PersonalTravel.message(player, "The travel anchor could not be placed.", NamedTextColor.RED);
            return;
        }
        if (entity2 == null || !entity2.isValid()) {
            PersonalTravel.message(player, "The travel anchor could not be placed.", NamedTextColor.RED);
            return;
        }
        entity32 = new EntityPlaceEvent(entity2, player, block, BlockFace.UP, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent((Event)entity32);
        if (entity32.isCancelled() || !this.holds(player, ITEM_PREFIX + String.valueOf((Object)slot))) {
            this.remove(entity2);
            PersonalTravel.message(player, "You cannot place a travel anchor here.", NamedTextColor.RED);
            return;
        }
        entity2.getPersistentDataContainer().set(this.ownerKey, PersistentDataType.STRING, (Object)uUID.toString());
        entity2.getPersistentDataContainer().set(this.slotKey, PersistentDataType.STRING, (Object)slot.name());
        Anchor anchor = this.anchor(uUID, slot);
        String string = "last." + String.valueOf(uUID);
        String string2 = "names." + String.valueOf(uUID);
        String string3 = this.data.getString(string);
        String string4 = this.data.getString(string2);
        this.store(uUID, slot, new Anchor(entity2.getUniqueId(), location));
        this.data.set(string2, (Object)player.getName());
        if (slot.partner() == null) {
            this.data.set(string, (Object)slot.name());
        }
        if (!this.save()) {
            this.store(uUID, slot, anchor);
            this.data.set(string, (Object)string3);
            this.data.set(string2, (Object)string4);
            this.remove(entity2);
            PersonalTravel.message(player, "The travel anchor could not be saved.", NamedTextColor.RED);
            return;
        }
        if (anchor != null && (entity = Bukkit.getEntity((UUID)anchor.entity())) != null) {
            this.remove(entity);
        }
        PersonalTravel.message(player, slot.label + (anchor == null ? " placed." : " moved."), NamedTextColor.GREEN);
    }

    private void activate(Player player, Entity entity) {
        UUID uUID = PersonalTravel.uuid((String)entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING));
        Slot slot = PersonalTravel.slot((String)entity.getPersistentDataContainer().get(this.slotKey, PersistentDataType.STRING));
        if (uUID == null || slot == null) {
            return;
        }
        boolean bl = player.getUniqueId().equals(uUID);
        if (!bl && !this.publicPortal(uUID, slot)) {
            PersonalTravel.message(player, "This travel anchor belongs to another player.", NamedTextColor.RED);
            return;
        }
        Anchor anchor = this.anchor(uUID, slot);
        if (anchor == null || !anchor.entity().equals(entity.getUniqueId()) || player.getWorld() != entity.getWorld() || player.getLocation().distanceSquared(entity.getLocation()) > 36.0) {
            return;
        }
        if (slot.partner() != null) {
            if (bl && player.isSneaking()) {
                this.togglePortal(player, slot);
            } else {
                this.travel(player, uUID, slot.partner(), null);
            }
            return;
        }
        String string = "last." + String.valueOf(player.getUniqueId());
        String string2 = this.data.getString(string);
        if (!slot.name().equals(string2)) {
            this.data.set(string, (Object)slot.name());
            if (!this.save()) {
                this.data.set(string, (Object)string2);
                PersonalTravel.message(player, "Your return point could not be saved.", NamedTextColor.RED);
                return;
            }
        }
        PersonalTravel.message(player, "Return point set to " + slot.label + ".", NamedTextColor.GREEN);
    }

    private void openMenu(Player player, int n) {
        int n2;
        Object object2;
        UUID uUID = player.getUniqueId();
        ArrayList<Destination> arrayList = new ArrayList<Destination>();
        arrayList.add(new Destination(uUID, Slot.WAYSTONE_1, Slot.WAYSTONE_1.label));
        arrayList.add(new Destination(uUID, Slot.WAYSTONE_2, Slot.WAYSTONE_2.label));
        ConfigurationSection configurationSection = this.data.getConfigurationSection("anchors");
        ArrayList<Destination> arrayList2 = new ArrayList<Destination>();
        if (configurationSection != null) {
            for (Object object2 : configurationSection.getKeys(false)) {
                UUID uUID2 = PersonalTravel.uuid((String)object2);
                if (uUID2 == null) continue;
                for (Slot slot : Slot.values()) {
                    if (slot.partner() == null || !uUID2.equals(uUID) && !this.publicPortal(uUID2, slot) || this.anchor(uUID2, slot) == null || this.anchor(uUID2, slot.partner()) == null) continue;
                    String string = uUID2.equals(uUID) ? "Your" : this.data.getString("names." + String.valueOf(uUID2), "Player") + "'s";
                    arrayList2.add(new Destination(uUID2, slot, string + " " + slot.label));
                }
            }
        }
        arrayList2.sort(Comparator.comparing(Destination::label).thenComparing(Destination::owner));
        arrayList.addAll(arrayList2);
        int n3 = Math.clamp((long)n, 0, (arrayList.size() - 1) / 45);
        object2 = new ScrollMenu(uUID, List.copyOf(arrayList), n3);
        ((ScrollMenu)object2).inventory = Bukkit.createInventory((InventoryHolder)object2, (int)54, (Component)Component.text((String)"Waystones & Portals"));
        for (int i = n2 = n3 * 45; i < Math.min(n2 + 45, arrayList.size()); ++i) {
            Slot slot;
            Destination destination = (Destination)arrayList.get(i);
            int n4 = this.anchor(destination.owner(), destination.slot()) != null ? 1 : 0;
            slot = destination.slot().partner() == null ? Material.LODESTONE : Material.ENDER_EYE;
            ((ScrollMenu)object2).inventory.setItem(i - n2, PersonalTravel.icon((Material)(n4 != 0 ? slot : Material.GRAY_DYE), destination.label() + (n4 != 0 ? "" : " \u00b7 Unplaced"), n4 != 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        }
        if (n3 > 0) {
            ((ScrollMenu)object2).inventory.setItem(45, PersonalTravel.icon(Material.ARROW, "Previous page", NamedTextColor.YELLOW));
        }
        if (n2 + 45 < arrayList.size()) {
            ((ScrollMenu)object2).inventory.setItem(53, PersonalTravel.icon(Material.ARROW, "Next page", NamedTextColor.YELLOW));
        }
        player.openInventory(((ScrollMenu)object2).inventory);
    }

    private static ItemStack icon(Material material, String string, NamedTextColor namedTextColor) {
        ItemStack itemStack = new ItemStack(material);
        itemStack.editMeta(itemMeta -> itemMeta.displayName((Component)Component.text((String)string, (TextColor)namedTextColor)));
        return itemStack;
    }

    @EventHandler
    public void menuClick(InventoryClickEvent inventoryClickEvent) {
        InventoryHolder inventoryHolder = inventoryClickEvent.getView().getTopInventory().getHolder();
        if (!(inventoryHolder instanceof ScrollMenu)) {
            return;
        }
        ScrollMenu scrollMenu = (ScrollMenu)inventoryHolder;
        inventoryClickEvent.setCancelled(true);
        HumanEntity humanEntity = inventoryClickEvent.getWhoClicked();
        if (!(humanEntity instanceof Player) || !scrollMenu.owner.equals((inventoryHolder = (Player)humanEntity).getUniqueId())) {
            return;
        }
        int n = inventoryClickEvent.getRawSlot();
        Bukkit.getScheduler().runTask((Plugin)this, () -> this.lambda$menuClick$0((Player)inventoryHolder, scrollMenu, n));
    }

    @EventHandler
    public void menuDrag(InventoryDragEvent inventoryDragEvent) {
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof ScrollMenu) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    private boolean permitted(Player player, UUID uUID, Slot slot, String string) {
        if (slot.partner() == null) {
            return uUID.equals(player.getUniqueId());
        }
        if (string != null) {
            return (uUID.equals(player.getUniqueId()) || this.publicPortal(uUID, slot)) && this.anchor(uUID, slot.partner()) != null;
        }
        return uUID.equals(player.getUniqueId()) || this.publicPortal(uUID, slot);
    }

    private void travel(Player player, UUID uUID, Slot slot, String string) {
        Anchor anchor;
        Anchor anchor2 = anchor = slot == null ? null : this.anchor(uUID, slot);
        if (anchor == null) {
            PersonalTravel.message(player, string == null ? "This portal's other end has not been placed." : "The destination is unavailable.", NamedTextColor.RED);
            return;
        }
        if (!this.permitted(player, uUID, slot, string)) {
            PersonalTravel.message(player, "The destination is private or unavailable.", NamedTextColor.RED);
            return;
        }
        if (!this.traveling.add(player.getUniqueId())) {
            return;
        }
        Location location = anchor.location();
        location.getWorld().getChunkAtAsync(location, false).whenComplete((chunk, throwable) -> {
            if (this.isEnabled()) {
                Bukkit.getScheduler().runTask((Plugin)this, () -> this.complete(player, uUID, slot, anchor, string, (Chunk)chunk, (Throwable)throwable));
            }
        });
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * Enabled aggressive block sorting
     * Enabled unnecessary exception pruning
     * Enabled aggressive exception aggregation
     */
    private void complete(Player player, UUID uUID, Slot slot, Anchor anchor, String string, Chunk chunk, Throwable throwable) {
        int n;
        block11: {
            this.traveling.remove(player.getUniqueId());
            if (!player.isOnline()) return;
            if (!player.isValid()) return;
            if (player.isDead()) return;
            if (string != null && !this.holds(player, string)) {
                return;
            }
            Anchor anchor2 = this.anchor(uUID, slot);
            Location location = anchor.location();
            if (throwable != null || chunk == null || anchor2 == null || !anchor2.entity().equals(anchor.entity()) || !this.permitted(player, uUID, slot, string)) {
                PersonalTravel.message(player, "The destination is unavailable or blocked.", NamedTextColor.RED);
                return;
            }
            Entity entity = null;
            for (Entity entity2 : chunk.getEntities()) {
                if (!entity2.getUniqueId().equals(anchor.entity())) continue;
                entity = entity2;
                break;
            }
            if (entity == null || !uUID.toString().equals(entity.getPersistentDataContainer().get(this.ownerKey, PersistentDataType.STRING)) || !PersonalTravel.safe(location)) {
                PersonalTravel.message(player, "The destination is unavailable or blocked.", NamedTextColor.RED);
                return;
            }
            ItemStack itemStack = null;
            if (string != null) {
                ItemStack itemStack2 = player.getInventory().getItemInMainHand();
                itemStack = itemStack2.asQuantity(1);
                player.getInventory().setItemInMainHand(itemStack2.getAmount() == 1 ? null : itemStack2.asQuantity(itemStack2.getAmount() - 1));
            }
            n = 0;
            try {
                n = player.teleport(location, PlayerTeleportEvent.TeleportCause.PLUGIN) ? 1 : 0;
                if (n != 0 || itemStack == null) break block11;
            }
            catch (Throwable throwable2) {
                if (n != 0) throw throwable2;
                if (itemStack == null) throw throwable2;
                Iterator iterator = player.getInventory().addItem(new ItemStack[]{itemStack}).values().iterator();
                while (iterator.hasNext()) {
                    ItemStack itemStack3 = (ItemStack)iterator.next();
                    player.getWorld().dropItemNaturally(player.getLocation(), itemStack3);
                }
                throw throwable2;
            }
            for (Entity entity2 : player.getInventory().addItem(new ItemStack[]{itemStack}).values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), (ItemStack)entity2);
            }
        }
        if (n == 0) {
            PersonalTravel.message(player, "Travel was cancelled.", NamedTextColor.RED);
            return;
        }
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof ScrollMenu) {
            player.closeInventory();
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.85f, 1.05f);
    }

    private void remove(Entity entity) {
        ActiveMob activeMob = MythicBukkit.inst().getAPIHelper().getMythicMobInstance(entity);
        if (activeMob == null) {
            entity.remove();
        } else {
            activeMob.remove();
        }
    }

    @EventHandler
    public void cleanOldAnchors(EntitiesLoadEvent entitiesLoadEvent) {
        for (Entity entity : entitiesLoadEvent.getEntities()) {
            Anchor anchor;
            PersistentDataContainer persistentDataContainer = entity.getPersistentDataContainer();
            UUID uUID = PersonalTravel.uuid((String)persistentDataContainer.get(this.ownerKey, PersistentDataType.STRING));
            Slot slot = PersonalTravel.slot((String)persistentDataContainer.get(this.slotKey, PersistentDataType.STRING));
            if (uUID == null || slot == null || (anchor = this.anchor(uUID, slot)) != null && anchor.entity().equals(entity.getUniqueId())) continue;
            Bukkit.getScheduler().runTask((Plugin)this, () -> this.remove(entity));
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.lastPlacement.remove(playerQuitEvent.getPlayer().getUniqueId());
    }

    private static void message(Player player, String string, NamedTextColor namedTextColor) {
        player.sendActionBar((Component)Component.text((String)string, (TextColor)namedTextColor));
    }

    private /* synthetic */ void lambda$menuClick$0(Player player, ScrollMenu scrollMenu, int n) {
        if (player.getOpenInventory().getTopInventory().getHolder() != scrollMenu || !this.holds(player, TELEPORT_SCROLL)) {
            return;
        }
        int n2 = scrollMenu.page * 45 + n;
        if (n >= 0 && n < 45 && n2 < scrollMenu.destinations.size()) {
            Destination destination = scrollMenu.destinations.get(n2);
            this.travel(player, destination.owner(), destination.slot(), TELEPORT_SCROLL);
        } else if (n == 45 && scrollMenu.page > 0) {
            this.openMenu(player, scrollMenu.page - 1);
        } else if (n == 53 && (scrollMenu.page + 1) * 45 < scrollMenu.destinations.size()) {
            this.openMenu(player, scrollMenu.page + 1);
        }
    }

    private static enum PortalMode {
        PRIVATE_ONLY,
        PUBLIC_ONLY,
        BOTH;


        boolean visible(boolean bl) {
            return switch (this.ordinal()) {
                default -> throw new MatchException(null, null);
                case 0 -> false;
                case 1 -> true;
                case 2 -> bl;
            };
        }
    }

    private static enum Slot {
        WAYSTONE_1("Waystone 1", "BMS_PERSONAL_TRAVEL_Waystone_1"),
        WAYSTONE_2("Waystone 2", "BMS_PERSONAL_TRAVEL_Waystone_2"),
        PORTAL_A_1("Portal A \u00b7 End 1", "BMS_SAMUS_ESSENTIALS2_A_Portal_Start_1"),
        PORTAL_A_2("Portal A \u00b7 End 2", "BMS_SAMUS_ESSENTIALS2_A_Portal_End_1"),
        PORTAL_B_1("Portal B \u00b7 End 1", "BMS_SAMUS_ESSENTIALS2_B_Portal_Start_1"),
        PORTAL_B_2("Portal B \u00b7 End 2", "BMS_SAMUS_ESSENTIALS2_B_Portal_End_1");

        final String label;
        final String mob;

        private Slot(String string2, String string3) {
            this.label = string2;
            this.mob = string3;
        }

        Slot partner() {
            return switch (this.ordinal()) {
                case 2 -> PORTAL_A_2;
                case 3 -> PORTAL_A_1;
                case 4 -> PORTAL_B_2;
                case 5 -> PORTAL_B_1;
                default -> null;
            };
        }
    }

    private record Anchor(UUID entity, Location location) {
    }

    private record Destination(UUID owner, Slot slot, String label) {
    }

    private static final class ScrollMenu
    implements InventoryHolder {
        private final UUID owner;
        private final List<Destination> destinations;
        private final int page;
        private Inventory inventory;

        ScrollMenu(UUID uUID, List<Destination> list, int n) {
            this.owner = uUID;
            this.destinations = list;
            this.page = n;
        }

        public Inventory getInventory() {
            return this.inventory;
        }
    }
}

