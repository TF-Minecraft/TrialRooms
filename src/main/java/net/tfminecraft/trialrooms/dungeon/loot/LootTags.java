package net.tfminecraft.trialrooms.dungeon.loot;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.tfminecraft.trialrooms.dungeon.gear.GearSet;
import net.tfminecraft.trialrooms.dungeon.gear.GearTags;
import net.tfminecraft.trialrooms.dungeon.loot.LootKit.Rarity;

/**
 * Rarity and tier metadata stored on dungeon items and gems via PDC, with a fallback reader for
 * legacy pre-v0.4.2 items (lore line and {@link GearTags}).
 */
public final class LootTags {

    static final NamespacedKey RARITY = key("dungeon_rarity");
    static final NamespacedKey TIER = key("dungeon_tier");

    private static final Pattern LORE = Pattern.compile("(?i)^(.+?) dungeon (?:item|gem), tier (\\d+)$");

    /** A dungeon item's rarity id and tier. */
    public record Info(String rarity, int tier) {
    }

    private LootTags() {
    }

    private static NamespacedKey key(String k) {
        return Objects.requireNonNull(NamespacedKey.fromString("trialrooms:" + k));
    }

    /** Stamps rarity id and tier onto an item's PDC. */
    public static void write(ItemStack item, String rarityId, int tier) {
        if (item == null || rarityId == null || tier < 1) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(RARITY, PersistentDataType.STRING, rarityId);
        pdc.set(TIER, PersistentDataType.INTEGER, tier);
        item.setItemMeta(meta);
    }

    /** Copies rarity and tier PDC tags from one item to another when present (e.g. after socketing). */
    public static void copy(ItemStack from, ItemStack to) {
        if (from == null || to == null || !from.hasItemMeta()) {
            return;
        }
        PersistentDataContainer pdc = from.getItemMeta().getPersistentDataContainer();
        String rarity = pdc.get(RARITY, PersistentDataType.STRING);
        Integer tier = pdc.get(TIER, PersistentDataType.INTEGER);
        if (rarity != null && tier != null) {
            write(to, rarity, tier);
        }
    }

    /**
     * Reads rarity id and tier from PDC first, then falls back to the standard lore line
     * ({@code "<Rarity> dungeon item|gem, tier <N>"}) and {@link GearTags} for pre-v0.4.2 items.
     */
    public static Info read(ItemStack item, LootKit kit) {
        if (item == null || kit == null || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String rarityId = pdc.get(RARITY, PersistentDataType.STRING);
        Integer tier = pdc.get(TIER, PersistentDataType.INTEGER);
        if (rarityId != null && tier != null && tier >= 1) {
            Rarity r = kit.rarity(rarityId);
            if (r != null) {
                return new Info(r.id(), tier);
            }
        }
        Info fromLore = readLore(meta.lore(), kit);
        if (fromLore != null) {
            return fromLore;
        }
        return readGearTags(item, kit);
    }

    private static Info readLore(List<Component> lore, LootKit kit) {
        if (lore == null) {
            return null;
        }
        for (Component line : lore) {
            String plain = PlainTextComponentSerializer.plainText().serialize(line).trim();
            Matcher m = LORE.matcher(plain);
            if (m.matches()) {
                Rarity r = findRarity(kit, m.group(1).trim());
                int tier = Integer.parseInt(m.group(2));
                if (r != null && tier >= 1) {
                    return new Info(r.id(), tier);
                }
            }
        }
        return null;
    }

    private static Info readGearTags(ItemStack item, LootKit kit) {
        GearTags.Piece piece = GearTags.read(item);
        if (piece == null) {
            return null;
        }
        GearSet set = kit.sets().get(piece.set());
        if (set == null) {
            return null;
        }
        Rarity r = kit.rarity(set.rarity());
        double targetPower = piece.power() / r.power();
        int bestTier = 1;
        double bestDiff = Double.MAX_VALUE;
        for (Map.Entry<Integer, LootKit.Tier> e : kit.tiers().entrySet()) {
            double diff = Math.abs(e.getValue().power() - targetPower);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestTier = e.getKey();
            }
        }
        return new Info(r.id(), bestTier);
    }

    private static Rarity findRarity(LootKit kit, String label) {
        for (Rarity r : kit.rarities()) {
            if (r.id().equalsIgnoreCase(label) || r.name().equalsIgnoreCase(label)) {
                return r;
            }
        }
        return null;
    }
}
