
package site.hynel.token;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

public final class HynelTokenExpansion extends PlaceholderExpansion {

    private final HynelToken plugin;

    public HynelTokenExpansion(HynelToken plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "hyneltoken";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Hynel Network";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) {
            return "0";
        }

        if (params.equalsIgnoreCase("balance")) {
            double balance = plugin.getTokenBalance(player);

            return balance == Math.floor(balance)
                    ? String.valueOf((long) balance)
                    : String.valueOf(balance);
        }

        return null;
    }
}
