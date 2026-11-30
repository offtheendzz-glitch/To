package site.hynel.token;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.*;

public final class HynelToken extends JavaPlugin implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private YamlConfiguration data;
    private File dataFile;
    private final Map<UUID, Long> victimCooldowns = new HashMap<>();
    private final Map<UUID, Integer> dailyEarned = new HashMap<>();
    private LocalDate rewardDate = LocalDate.now();
    private final Map<Integer, String> shopSlots = new HashMap<>();
    private String openShopTitle;

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("shop.yml");
        saveResourceIfMissing("exchange.yml");
        saveResourceIfMissing("messages.yml");
        dataFile = new File(getDataFolder(), "playerdata.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        loadRewardState();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new HynelTokenExpansion(this).register();
            getLogger().info("PlaceholderAPI expansion registered: %hyneltoken_balance%");
        } else {
            getLogger().info("PlaceholderAPI not installed; scoreboard placeholders are unavailable.");
        }
        getLogger().info("HynelToken v" + getDescription().getVersion() + " enabled. Storage: YAML");
    }

    private void saveResourceIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    private String msg(String key) {
        YamlConfiguration m = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        String prefix = color(m.getString("prefix", "&6HYNEL &8» &r"));
        return prefix + color(m.getString(key, "&cMissing message: " + key));
    }
    private String color(String s) { return s == null ? "" : s.replace('&', '§'); }
    private Component component(String s) { return LEGACY.deserialize(s == null ? "" : s); }

    private double balance(UUID id) { return data.getDouble("players." + id + ".tokens", getConfig().getDouble("settings.starting-balance", 0)); }

    /** Public balance accessor for PlaceholderAPI and other integrations. */
    public String getTokenBalance(OfflinePlayer player) {
        if (player == null) return "0";
        double amount = balance(player.getUniqueId());
        return amount == Math.rint(amount) ? Long.toString((long) amount) : Double.toString(amount);
    }

    private void loadRewardState() {
        String today = LocalDate.now().toString();
        String savedDate = data.getString("reward-state.daily-date", today);
        if (!today.equals(savedDate)) {
            data.set("reward-state.daily-date", today);
            data.set("reward-state.daily-earned", null);
        }
        ConfigurationSection earned = data.getConfigurationSection("reward-state.daily-earned");
        if (earned != null) for (String id : earned.getKeys(false)) {
            try { dailyEarned.put(UUID.fromString(id), earned.getInt(id)); } catch (IllegalArgumentException ignored) {}
        }
        ConfigurationSection cooldowns = data.getConfigurationSection("reward-state.victim-cooldowns");
        if (cooldowns != null) for (String id : cooldowns.getKeys(false)) {
            try { victimCooldowns.put(UUID.fromString(id), cooldowns.getLong(id)); } catch (IllegalArgumentException ignored) {}
        }
        rewardDate = LocalDate.now();
        saveData();
    }
    private void setBalance(UUID id, double amount) { data.set("players." + id + ".tokens", Math.max(0, amount)); saveData(); }
    private void addTokens(UUID id, double amount) { setBalance(id, balance(id) + amount); }
    private void saveData() {
        try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Could not save playerdata.yml: " + e.getMessage()); }
    }
    private String playerName(UUID id) { return data.getString("players." + id + ".name", Bukkit.getOfflinePlayer(id).getName() == null ? id.toString() : Bukkit.getOfflinePlayer(id).getName()); }

    @EventHandler public void onPlayerDeath(PlayerDeathEvent event) {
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
        String key = killer.getUniqueId() + "." + victim.getUniqueId();
        UUID pairId = UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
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
    }

    private void openShop(Player player) {
        YamlConfiguration shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
        ConfigurationSection items = shop.getConfigurationSection("items");
        Inventory inv = Bukkit.createInventory(null, 54, component("&8Hynel Token Shop"));
        shopSlots.clear();
        if (items != null) {
            int slot = 0;
            for (String id : items.getKeys(false)) {
                if (slot >= 54) break;
                ConfigurationSection item = items.getConfigurationSection(id);
                if (item == null) continue;
                Material material = Material.matchMaterial(item.getString("material", "STONE"));
                if (material == null) material = Material.STONE;
                ItemStack stack = new ItemStack(material, Math.max(1, Math.min(64, item.getInt("amount", 1))));
                ItemMeta meta = stack.getItemMeta();
                applyConfiguredEnchantments(meta, item.getConfigurationSection("enchantments"));
                meta.displayName(component(item.getString("name", "&f" + id)));
                List<Component> lore = new ArrayList<>();
                for (String line : item.getStringList("lore")) lore.add(component(line));
                lore.add(component("&eGiá: &6" + item.getDouble("price") + " Token"));
                lore.add(component("&aNhấn để mua"));
                meta.lore(lore);
                stack.setItemMeta(meta);
                inv.setItem(slot, stack);
                shopSlots.put(slot, id);
                slot++;
            }
        }
        openShopTitle = "Hynel Token Shop";
        player.openInventory(inv);
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getView().title().equals(component("&8Hynel Token Shop"))) {
            event.setCancelled(true);
            String id = shopSlots.get(event.getRawSlot());
            if (id == null) return;
            YamlConfiguration shop = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "shop.yml"));
            ConfigurationSection item = shop.getConfigurationSection("items." + id);
            if (item == null) return;
            double price = item.getDouble("price");
            if (price <= 0 || balance(player.getUniqueId()) < price) { player.sendMessage(msg("not-enough-token")); return; }
            Material material = Material.matchMaterial(item.getString("material", "STONE"));
            if (material == null) return;
            ItemStack reward = createShopItem(item, material);
            if (player.getInventory().firstEmpty() == -1) { player.sendMessage(msg("not-enough-space")); return; }
            setBalance(player.getUniqueId(), balance(player.getUniqueId()) - price);
            player.getInventory().addItem(reward);
            player.sendMessage(msg("bought").replace("%item%", item.getString("name", id)).replace("%price%", String.valueOf(price)));
        }
    }

    private ItemStack createShopItem(ConfigurationSection item, Material material) {
        ItemStack stack = new ItemStack(material, Math.max(1, Math.min(64, item.getInt("amount", 1))));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            applyConfiguredEnchantments(meta, item.getConfigurationSection("enchantments"));
            if (item.contains("name")) meta.displayName(component(item.getString("name")));
            List<Component> lore = new ArrayList<>();
            for (String line : item.getStringList("lore")) lore.add(component(line));
            if (!lore.isEmpty()) meta.lore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void applyConfiguredEnchantments(ItemMeta meta, ConfigurationSection section) {
        if (section == null || meta == null) return;
        for (String key : section.getKeys(false)) {
            Enchantment enchantment = Enchantment.getByKey(NamespacedKey.minecraft(key.toLowerCase(Locale.ROOT)));
            int level = section.getInt(key, 1);
            if (enchantment != null && level > 0) meta.addEnchant(enchantment, level, true);
            else getLogger().warning("Unknown enchantment in shop.yml: " + key);
        }
    }

    private boolean exchange(Player player) {
        YamlConfiguration ex = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "exchange.yml"));
        if (!ex.getBoolean("enabled", true)) { player.sendMessage(msg("exchange-disabled")); return true; }
        double cost = ex.getDouble("token-cost", 100);
        double money = ex.getDouble("vault-amount", 10000);
        if (cost <= 0 || money <= 0) { player.sendMessage(msg("exchange-disabled")); return true; }
        if (balance(player.getUniqueId()) < cost) { player.sendMessage(msg("not-enough-token")); return true; }
        try {
            Class<?> economyClass = Class.forName("net.milkbowl.vault.economy.Economy");
            Object registration = Bukkit.getServicesManager().getRegistration(economyClass);
            if (registration == null) { player.sendMessage(msg("vault-unavailable")); return true; }
            Method providerMethod = registration.getClass().getMethod("getProvider");
            Object economy = providerMethod.invoke(registration);
            Method deposit = economyClass.getMethod("depositPlayer", org.bukkit.OfflinePlayer.class, double.class);
            Object response = deposit.invoke(economy, (OfflinePlayer) player, money);
            Method success = response.getClass().getMethod("transactionSuccess");
            if (!(boolean) success.invoke(response)) { player.sendMessage(msg("vault-unavailable")); return true; }
            setBalance(player.getUniqueId(), balance(player.getUniqueId()) - cost);
            player.sendMessage(msg("exchange-success").replace("%tokens%", String.valueOf(cost)).replace("%money%", String.valueOf(money)));
        } catch (Exception e) {
            getLogger().warning("Vault economy hook failed: " + e.getMessage());
            player.sendMessage(msg("vault-unavailable"));
        }
        return true;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) p.sendMessage(msg("balance").replace("%tokens%", String.valueOf(balance(p.getUniqueId()))));
            else sender.sendMessage("HynelToken v1.0.0");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("balance")) {
            if (args.length == 1 && sender instanceof Player p) {
                sender.sendMessage(msg("balance").replace("%tokens%", getTokenBalance(p)));
            } else if (args.length == 2) {
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
                sender.sendMessage(msg("balance-other").replace("%player%", target.getName() == null ? args[1] : target.getName()).replace("%tokens%", getTokenBalance(target)));
            } else sender.sendMessage("§e/token balance [player]");
            return true;
        }
        if (sub.equals("reload")) {
            if (!sender.hasPermission("hyneltoken.admin")) { sender.sendMessage(msg("no-permission")); return true; }
            reloadConfig();
            sender.sendMessage("§aHynelToken configs reloaded.");
            return true;
        }
        if (sub.equals("shop")) {
            if (!(sender instanceof Player p)) { sender.sendMessage(msg("player-only")); return true; }
            openShop(p); return true;
        }
        if (sub.equals("exchange")) {
            if (!(sender instanceof Player p)) { sender.sendMessage(msg("player-only")); return true; }
            return exchange(p);
        }
        if (sub.equals("top")) { showTop(sender); return true; }
        if (sub.equals("admin")) {
            if (!sender.hasPermission("hyneltoken.admin")) { sender.sendMessage(msg("no-permission")); return true; }
            if (args.length == 2 && args[1].equalsIgnoreCase("reload")) {
                reloadConfig(); data = YamlConfiguration.loadConfiguration(dataFile); sender.sendMessage("§aHynelToken configs reloaded."); return true;
            }
            if (args.length < 4) { sender.sendMessage("§e/token admin <give|take|set> <player> <amount>"); return true; }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
            double amount;
            try { amount = Double.parseDouble(args[3]); } catch (NumberFormatException e) { sender.sendMessage("§cInvalid amount."); return true; }
            if (amount < 0) { sender.sendMessage("§cAmount must be positive."); return true; }
            double current = balance(target.getUniqueId());
            switch (args[1].toLowerCase(Locale.ROOT)) {
                case "give" -> setBalance(target.getUniqueId(), current + amount);
                case "take" -> setBalance(target.getUniqueId(), current - amount);
                case "set" -> setBalance(target.getUniqueId(), amount);
                default -> { sender.sendMessage("§e/token admin <give|take|set> <player> <amount>"); return true; }
            }
            data.set("players." + target.getUniqueId() + ".name", target.getName()); saveData();
            sender.sendMessage("§aUpdated " + target.getName() + " balance."); return true;
        }
        sender.sendMessage("§e/token | shop | exchange | top | admin");
        return true;
    }

    private void showTop(CommandSender sender) {
        sender.sendMessage(msg("top-header"));
        List<String> ids = new ArrayList<>();
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) ids.addAll(players.getKeys(false));
        ids.sort((a,b) -> Double.compare(data.getDouble("players." + b + ".tokens"), data.getDouble("players." + a + ".tokens")));
        int limit = Math.max(1, getConfig().getInt("settings.top-size", 10));
        for (int i = 0; i < Math.min(limit, ids.size()); i++) {
            UUID id = UUID.fromString(ids.get(i));
            sender.sendMessage(color(getMessagesRaw("top-line").replace("%rank%", String.valueOf(i+1)).replace("%player%", playerName(id)).replace("%tokens%", String.valueOf(balance(id)))));
        }
    }
    private String getMessagesRaw(String key) { return YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml")).getString(key, "&c" + key); }
}
