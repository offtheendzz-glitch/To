package site.hynel.token;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.*;

public final class HynelToken extends JavaPlugin implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final String PREFIX = "&l 🌙 &f&lEND&5&lMC 🌙 &8» &r";
    private static final String MAIN_TITLE = "&8🌙 &f&lEND&5&lMC &8| &2Token";
    private static final String SHOP_TITLE = "&8🌙 &f&lEND&5&lMC &8| &2Premium Shop";

    private YamlConfiguration data;
    private File dataFile;
    private final Map<UUID, Long> victimCooldowns = new HashMap<>();
    private final Map<UUID, Integer> dailyEarned = new HashMap<>();
    private LocalDate rewardDate = LocalDate.now();
    private final Map<UUID, Map<Integer, String>> shopSlots = new HashMap<>();
    private final Map<UUID, String> openCategories = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("shop.yml");
        saveResourceIfMissing("exchange.yml");
        saveResourceIfMissing("messages.yml");
        dataFile = new File(getDataFolder(), "playerdata.yml");
        migrateOldPlayerData();
        data = YamlConfiguration.loadConfiguration(dataFile);
        loadRewardState();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ENDMC Token Premium enabled. Storage: YAML");
    }

    private void saveResourceIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    // Preserve balances from the old HynelToken plugin folder after the rebrand.
    private void migrateOldPlayerData() {
        if (dataFile.exists()) return;
        File oldFile = new File(new File(getDataFolder().getParentFile(), "HynelToken"), "playerdata.yml");
        if (!oldFile.isFile()) return;
        try {
            Files.createDirectories(dataFile.getParentFile().toPath());
            Files.copy(oldFile.toPath(), dataFile.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            getLogger().info("Migrated old HynelToken playerdata.yml to ENDMC Token Premium.");
        } catch (IOException exception) {
            getLogger().severe("Could not migrate old Token data: " + exception.getMessage());
        }
    }

    private String msg(String key) {
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        String prefix = color(messages.getString("prefix", PREFIX));
        return prefix + color(messages.getString(key, "&cMissing message: " + key));
    }

    private String color(String text) {
        return text == null ? "" : text.replace('&', '§');
    }

    private Component component(String text) {
        return LEGACY.deserialize(text == null ? "" : text);
    }

    private void play(Player player, Sound sound, float volume, float pitch) {
        player.playSound(player.getLocation(), sound, volume, pitch);
    }

    private double balance(UUID id) {
        return data.getDouble("players." + id + ".tokens", getConfig().getDouble("settings.starting-balance", 0));
    }

    private void setBalance(UUID id, double amount) {
        data.set("players." + id + ".tokens", Math.max(0, amount));
        saveData();
    }

    private void addTokens(UUID id, double amount) {
        setBalance(id, balance(id) + amount);
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            getLogger().severe("Could not save playerdata.yml: " + exception.getMessage());
        }
    }

    private String playerName(UUID id) {
        String stored = data.getString("players." + id + ".name");
        if (stored != null && !stored.isBlank()) return stored;
        String current = Bukkit.getOfflinePlayer(id).getName();
        return current == null ? id.toString() : current;
    }

    private void loadRewardState() {
        String today = LocalDate.now().toString();
        String savedDate = data.getString("reward-state.daily-date", today);
        if (!today.equals(savedDate)) {
            data.set("reward-state.daily-date", today);
            data.set("reward-state.daily-earned", null);
        }
        ConfigurationSection earned = data.getConfigurationSection("reward-state.daily-earned");
        if (earned != null) {
            for (String id : earned.getKeys(false)) {
                try { dailyEarned.put(UUID.fromString(id), earned.getInt(id)); }
                catch (IllegalArgumentException ignored) { }
            }
        }
        ConfigurationSection cooldowns = data.getConfigurationSection("reward-state.victim-cooldowns");
        if (cooldowns != null) {
            for (String id : cooldowns.getKeys(false)) {
                try { victimCooldowns.put(UUID.fromString(id), cooldowns.getLong(id)); }
                catch (IllegalArgumentException ignored) { }
            }
        }
        rewardDate = LocalDate.now();
        saveData();
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (!getConfig().getBoolean("kill-reward.enabled", true)) return;
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) return;
        if (getConfig().getBoolean("kill-reward.same-world-only", true) && !killer.getWorld().equals(victim.getWorld())) return;
        if (getConfig().getStringList("kill-reward.deny-worlds").contains(victim.getWorld().getName())) return;

        if (!LocalDate.now().equals(rewardDate)) {
            dailyEarned.clear();
            rewardDate = LocalDate.now();
            data.set("reward-state.daily-date", rewardDate.toString());
            data.set("reward-state.daily-earned", null);
        }

        long now = System.currentTimeMillis();
        long cooldown = getConfig().getLong("kill-reward.same-victim-cooldown-seconds", 300) * 1000L;
        String pair = killer.getUniqueId() + "." + victim.getUniqueId();
        UUID pairId = UUID.nameUUIDFromBytes(pair.getBytes(StandardCharsets.UTF_8));
        Long last = victimCooldowns.get(pairId);
        if (last != null && now - last < cooldown) return;

        int dailyLimit = getConfig().getInt("kill-reward.daily-limit", 500);
        int reward = getConfig().getInt("kill-reward.tokens", 10);
        int earned = dailyEarned.getOrDefault(killer.getUniqueId(), 0);
        if (dailyLimit > 0 && earned >= dailyLimit) return;
        if (dailyLimit > 0) reward = Math.min(reward, dailyLimit - earned);
        if (reward <= 0) return;

        victimCooldowns.put(pairId, now);
        dailyEarned.put(killer.getUniqueId(), earned + reward);
        data.set("reward-state.daily-date", rewardDate.toString());
        data.set("reward-state.daily-earned." + killer.getUniqueId(), earned + reward);
        data.set("reward-state.victim-cooldowns." + pairId, now);
        data.set("players." + killer.getUniqueId() + ".name", killer.getName());
        data.set("players." + victim.getUniqueId() + ".name", victim.getName());
        addTokens(killer.getUniqueId(), reward);
        killer.sendMessage(msg("kill-reward").replace("%tokens%", String.valueOf(reward)).replace("%victim%", victim.getName()));
        play(killer, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.25f);
    }

    private String formatAmount(double amount) {
        return amount == Math.rint(amount) ? Long.toString((long) amount) : String.format(Locale.US, "%.2f", amount);
    }

    private ItemStack guiItem(Material material, String name, String... loreLines) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(component(name));
        List<Component> lore = new ArrayList<>();
        for (String line : loreLines) lore.add(component(line));
        meta.lore(lore);
        stack.setItemMeta(meta);
        return stack;
    }

    private void openMainMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, component(MAIN_TITLE));
        inv.setItem(4, guiItem(Material.EMERALD, "&2&lSỐ DƯ TOKEN", "&2" + formatAmount(balance(player.getUniqueId())) + " Token", "&7Token của riêng ENDMC"));
        inv.setItem(11, guiItem(Material.AMETHYST_SHARD, "&2&lCÔNG CỤ AMETHYST", "&7Cúp, rìu và xẻng đặc biệt", "&eNhấn để xem cửa hàng"));
        inv.setItem(13, guiItem(Material.ENCHANTED_GOLDEN_APPLE, "&2&lVẬT PHẨM ĐẶC BIỆT", "&7Vật phẩm quý hiếm", "&eNhấn để xem cửa hàng"));
        inv.setItem(15, guiItem(Material.NETHERITE_CHESTPLATE, "&2&lTRANG BỊ", "&7Giáp và vũ khí cao cấp", "&eNhấn để xem cửa hàng"));
        inv.setItem(18, guiItem(Material.GOLD_INGOT, "&2&lĐỔI TOKEN", "&7Đổi Token thành tiền trong game", "&eNhấn để đổi"));
        inv.setItem(22, guiItem(Material.GOLD_BLOCK, "&6&lTOP TOKEN", "&7Xem bảng xếp hạng Token", "&eNhấn để xem"));
        inv.setItem(26, guiItem(Material.BARRIER, "&cĐÓNG", "&7Đóng giao diện"));
        player.openInventory(inv);
        play(player, Sound.UI_BUTTON_CLICK, 0.7f, 1.15f);
    }

    private void openShop(Player player, String category) {
        YamlConfiguration shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
        ConfigurationSection items = shop.getConfigurationSection("items");
        Inventory inv = Bukkit.createInventory(null, 54, component(SHOP_TITLE));
        Map<Integer, String> slots = new HashMap<>();

        if (items != null) {
            int slot = 0;
            for (String id : items.getKeys(false)) {
                ConfigurationSection item = items.getConfigurationSection(id);
                if (item == null) continue;
                String itemCategory = item.getString("category", "tools");
                if (!itemCategory.equalsIgnoreCase(category)) continue;
                if (slot >= 45) break;

                Material material = Material.matchMaterial(item.getString("material", "STONE"));
                if (material == null) continue;
                int amount = Math.max(1, Math.min(64, item.getInt("amount", 1)));
                ItemStack stack = createShopItem(item, material);
                ItemMeta meta = stack.getItemMeta();
                meta.displayName(component(item.getString("name", "&f" + id)));
                List<Component> lore = new ArrayList<>();
                for (String line : item.getStringList("lore")) lore.add(component(line));
                lore.add(component("&8----------------"));
                lore.add(component("&2Giá: " + item.getDouble("price") + " Token"));
                lore.add(component("&eNhấn để mua"));
                meta.lore(lore);
                stack.setItemMeta(meta);
                inv.setItem(slot, stack);
                slots.put(slot, id);
                slot++;
            }
        }

        inv.setItem(45, guiItem(Material.ARROW, "&eQUAY LẠI", "&7Trở về menu ENDMC Token"));
        inv.setItem(49, guiItem(Material.BARRIER, "&cĐÓNG MENU", "&7Đóng giao diện"));
        shopSlots.put(player.getUniqueId(), slots);
        openCategories.put(player.getUniqueId(), category);
        player.openInventory(inv);
        play(player, Sound.UI_BUTTON_CLICK, 0.7f, 1.25f);
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        Component title = event.getView().title();
        if (title.equals(component(MAIN_TITLE)) || title.equals(component(SHOP_TITLE))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Component title = event.getView().title();
        boolean main = title.equals(component(MAIN_TITLE));
        boolean shopMenu = title.equals(component(SHOP_TITLE));
        if (!main && !shopMenu) return;
        event.setCancelled(true);
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= event.getView().getTopInventory().getSize()) return;

        if (main) {
            play(player, Sound.UI_BUTTON_CLICK, 0.5f, 1.3f);
            switch (rawSlot) {
                case 11 -> openShop(player, "tools");
                case 13 -> openShop(player, "special");
                case 15 -> openShop(player, "gear");
                case 18 -> exchange(player);
                case 22 -> { player.closeInventory(); showTop(player); }
                case 26 -> player.closeInventory();
                default -> { }
            }
            return;
        }

        if (rawSlot == 45) {
            openMainMenu(player);
            return;
        }
        if (rawSlot == 49) {
            player.closeInventory();
            return;
        }

        Map<Integer, String> slots = shopSlots.get(player.getUniqueId());
        if (slots == null) return;
        String id = slots.get(rawSlot);
        if (id == null) return;

        YamlConfiguration shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
        ConfigurationSection item = shop.getConfigurationSection("items." + id);
        if (item == null) return;
        double price = item.getDouble("price");
        if (price <= 0 || balance(player.getUniqueId()) < price) {
            player.sendMessage(msg("not-enough-token"));
            play(player, Sound.ENTITY_VILLAGER_NO, 0.9f, 1.0f);
            return;
        }
        Material material = Material.matchMaterial(item.getString("material", "STONE"));
        if (material == null) return;
        ItemStack reward = createShopItem(item, material);
        if (player.getInventory().firstEmpty() == -1) {
            player.sendMessage(msg("not-enough-space"));
            play(player, Sound.ENTITY_VILLAGER_NO, 0.9f, 1.0f);
            return;
        }
        setBalance(player.getUniqueId(), balance(player.getUniqueId()) - price);
        player.getInventory().addItem(reward);
        player.sendMessage(msg("bought").replace("%item%", item.getString("name", id)).replace("%price%", String.valueOf(price)));
        play(player, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
    }


    private ItemStack createShopItem(ConfigurationSection item, Material material) {
        ItemStack stack = new ItemStack(material, Math.max(1, Math.min(64, item.getInt("amount", 1))));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(component(item.getString("name", "&fItem")));
            List<Component> lore = new ArrayList<>();
            for (String line : item.getStringList("lore")) lore.add(component(line));
            if (!lore.isEmpty()) meta.lore(lore);
            ConfigurationSection enchants = item.getConfigurationSection("enchantments");
            if (enchants != null) {
                for (String key : enchants.getKeys(false)) {
                    Enchantment enchantment = Enchantment.getByKey(NamespacedKey.minecraft(key.toLowerCase(Locale.ROOT)));
                    int level = enchants.getInt(key, 1);
                    if (enchantment != null && level > 0) meta.addEnchant(enchantment, level, true);
                    else getLogger().warning("Unknown enchantment in shop.yml: " + key);
                }
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private boolean exchange(Player player) {
        YamlConfiguration ex = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "exchange.yml"));
        if (!ex.getBoolean("enabled", true)) { player.sendMessage(msg("exchange-disabled")); return true; }
        double cost = ex.getDouble("token-cost", 100);
        double money = ex.getDouble("vault-amount", 10000);
        if (cost <= 0 || money <= 0) { player.sendMessage(msg("exchange-disabled")); return true; }
        if (balance(player.getUniqueId()) < cost) {
            player.sendMessage(msg("not-enough-token"));
            play(player, Sound.ENTITY_VILLAGER_NO, 0.9f, 1.0f);
            return true;
        }
        try {
            Class<?> economyClass = Class.forName("net.milkbowl.vault.economy.Economy");
            Object registration = Bukkit.getServicesManager().getRegistration(economyClass);
            if (registration == null) { player.sendMessage(msg("vault-unavailable")); return true; }
            Method providerMethod = registration.getClass().getMethod("getProvider");
            Object economy = providerMethod.invoke(registration);
            Method deposit = economyClass.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            Object response = deposit.invoke(economy, (OfflinePlayer) player, money);
            Method success = response.getClass().getMethod("transactionSuccess");
            if (!(boolean) success.invoke(response)) { player.sendMessage(msg("vault-unavailable")); return true; }
            setBalance(player.getUniqueId(), balance(player.getUniqueId()) - cost);
            player.sendMessage(msg("exchange-success").replace("%tokens%", String.valueOf(cost)).replace("%money%", String.valueOf(money)));
            play(player, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        } catch (Exception exception) {
            getLogger().warning("Vault economy hook failed: " + exception.getMessage());
            player.sendMessage(msg("vault-unavailable"));
        }
        return true;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) openMainMenu(player);
            else sender.sendMessage("ENDMC Token Premium");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("balance")) {
            if (args.length == 1 && sender instanceof Player player) {
                sender.sendMessage(msg("balance").replace("%tokens%", String.valueOf(balance(player.getUniqueId()))));
            } else if (args.length == 2) {
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
                sender.sendMessage(msg("balance-other").replace("%player%", target.getName() == null ? args[1] : target.getName()).replace("%tokens%", String.valueOf(balance(target.getUniqueId()))));
            } else sender.sendMessage("§e/token balance [player]");
            return true;
        }
        if (sub.equals("reload")) {
            if (!sender.hasPermission("endmctoken.admin")) { sender.sendMessage(msg("no-permission")); return true; }
            reloadConfig();
            sender.sendMessage(msg("reloaded"));
            return true;
        }
        if (sub.equals("shop")) {
            if (!(sender instanceof Player player)) { sender.sendMessage(msg("player-only")); return true; }
            openMainMenu(player);
            return true;
        }
        if (sub.equals("exchange")) {
            if (!(sender instanceof Player player)) { sender.sendMessage(msg("player-only")); return true; }
            return exchange(player);
        }
        if (sub.equals("top")) { showTop(sender); return true; }
        if (sub.equals("admin")) {
            if (!sender.hasPermission("endmctoken.admin")) { sender.sendMessage(msg("no-permission")); return true; }
            if (args.length == 2 && args[1].equalsIgnoreCase("reload")) {
                reloadConfig();
                data = YamlConfiguration.loadConfiguration(dataFile);
                sender.sendMessage(msg("reloaded"));
                return true;
            }
            if (args.length < 4) { sender.sendMessage("§e/token admin <give|take|set> <player> <amount>"); return true; }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
            double amount;
            try { amount = Double.parseDouble(args[3]); }
            catch (NumberFormatException exception) { sender.sendMessage("§cSố lượng không hợp lệ."); return true; }
            if (amount < 0) { sender.sendMessage("§cSố lượng phải lớn hơn hoặc bằng 0."); return true; }
            double current = balance(target.getUniqueId());
            switch (args[1].toLowerCase(Locale.ROOT)) {
                case "give" -> setBalance(target.getUniqueId(), current + amount);
                case "take" -> setBalance(target.getUniqueId(), current - amount);
                case "set" -> setBalance(target.getUniqueId(), amount);
                default -> { sender.sendMessage("§e/token admin <give|take|set> <player> <amount>"); return true; }
            }
            if (target.getName() != null) data.set("players." + target.getUniqueId() + ".name", target.getName());
            saveData();
            sender.sendMessage(msg("admin-updated").replace("%player%", target.getName() == null ? args[2] : target.getName()));
            return true;
        }
        sender.sendMessage("§e/token | balance | shop | exchange | top | admin");
        return true;
    }

    private void showTop(CommandSender sender) {
        sender.sendMessage(msg("top-header"));
        List<String> ids = new ArrayList<>();
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) ids.addAll(players.getKeys(false));
        ids.sort((a, b) -> Double.compare(data.getDouble("players." + b + ".tokens"), data.getDouble("players." + a + ".tokens")));
        int limit = Math.max(1, getConfig().getInt("settings.top-size", 10));
        for (int i = 0; i < Math.min(limit, ids.size()); i++) {
            UUID id;
            try { id = UUID.fromString(ids.get(i)); }
            catch (IllegalArgumentException ignored) { continue; }
            sender.sendMessage(color(getMessagesRaw("top-line")
                    .replace("%rank%", String.valueOf(i + 1))
                    .replace("%player%", playerName(id))
                    .replace("%tokens%", String.valueOf(balance(id)))));
        }
    }

    private String getMessagesRaw(String key) {
        return YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml")).getString(key, "&c" + key);
    }
}
