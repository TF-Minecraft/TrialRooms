package net.tfminecraft.trialrooms.dungeon.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import io.lumine.mythic.lib.api.item.NBTItem;
import net.Indyuce.mmoitems.ItemStats;
import net.Indyuce.mmoitems.MMOItems;
import net.Indyuce.mmoitems.api.Type;
import net.Indyuce.mmoitems.api.interaction.GemStone;
import net.Indyuce.mmoitems.api.item.mmoitem.LiveMMOItem;
import net.Indyuce.mmoitems.api.item.mmoitem.MMOItem;
import net.Indyuce.mmoitems.api.player.PlayerData;
import net.Indyuce.mmoitems.stat.data.BooleanData;
import net.Indyuce.mmoitems.stat.data.DoubleData;
import net.Indyuce.mmoitems.stat.data.GemSocketsData;
import net.Indyuce.mmoitems.stat.type.NameData;
import net.Indyuce.mmoitems.stat.data.StringData;
import net.Indyuce.mmoitems.stat.data.StringListData;
import net.Indyuce.mmoitems.stat.type.ItemStat;
import net.Indyuce.mmoitems.stat.type.StatHistory;
import net.tfminecraft.advancedcrafting.loaders.IngredientLoader;
import net.tfminecraft.advancedcrafting.loaders.RecipeLoader;
import net.tfminecraft.advancedcrafting.objects.crafting.CraftingRecipe;
import net.tfminecraft.advancedcrafting.objects.ingredients.Ingredient;
import net.tfminecraft.advancedcrafting.objects.stats.StatModifier;
import net.tfminecraft.advancedcrafting.utils.CraftStatCalculator;
import net.tfminecraft.tlibs.TLibs;
import net.tfminecraft.trialrooms.dungeon.gear.GearTags;
import net.tfminecraft.tlibs.objects.api.subapi.ItemRebuildMerger;

/**
 * Loot on the server's item plugins. Stats come from AdvancedCrafting's own calculator, so a
 * dungeon item starts exactly where a piece crafted of the act's standard material does and follows
 * every change to crafting. Items are written the way AdvancedCrafting writes crafted ones (an
 * external stat layer over a zeroed template); they carry no crafting record, so AdvancedCrafting
 * never recalculates them, and MMOItems never reforges them ({@link ReforgeGuard}).
 */
public final class MmoLootForge implements LootForge {

    /** Strips legacy Minecraft hex (§x§r§r§g§g§b§b / &x...) and standard formatting (§. / &.) codes. */
    private static final Pattern COLOUR_CODES = Pattern.compile("(?i)[§&](?:x(?:[§&][0-9a-f]){6}|[0-9a-fk-or])");

    private final Logger log;

    public MmoLootForge(Logger log) {
        this.log = log;
    }

    /** Strips legacy colour/formatting codes and trims whitespace; null for null or blank. */
    public static String cleanClass(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = COLOUR_CODES.matcher(raw).replaceAll("").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** A player's stripped RPG class name via MMOItems/MMOCore. */
    public static String className(Player player) {
        return cleanClass(PlayerData.get(player).getRPG().getClassName());
    }

    /** A player's RPG level via MMOItems/MMOCore. */
    public static int playerLevel(Player player) {
        return PlayerData.get(player).getRPG().getLevel();
    }

    @Override
    public Recipe recipe(String id, Map<String, String> standard) {
        CraftingRecipe r = RecipeLoader.getByString(id);
        if (r == null) {
            return null;
        }
        String main = standard.get(r.getMainType().toLowerCase(Locale.ROOT));
        if (main == null) {
            return null;
        }
        if (IngredientLoader.getByString(main) == null) {
            log.warning("[dungeons] loot: no AdvancedCrafting ingredient " + main + " (loot.yml standard)");
            return null;
        }
        Map<String, Integer> materials = new HashMap<>();
        for (Map.Entry<String, Integer> e : r.getRecipe().entrySet()) {
            String key = e.getKey().equalsIgnoreCase(r.getMainType()) ? "ingredient." + main : filler(e.getKey());
            if (key == null) {
                return null;
            }
            materials.put(key, e.getValue());
        }
        Map<String, Double> stats = new LinkedHashMap<>();
        for (StatModifier m : CraftStatCalculator.compute(r, materials).getModifiers()) {
            String stat = m.getType().toLowerCase(Locale.ROOT);
            if (!durability(stat)) { // dungeon items never break
                stats.put(stat, m.getAmount());
            }
        }
        return new Recipe(r.getTemplate(), stats, CraftStatCalculator.collectManagedStatIds(r));
    }

    /** The lowest-tier ingredient of a type, as crafting's staff tools fill a recipe. */
    private static String filler(String type) {
        return IngredientLoader.get().stream()
                .filter(i -> i.getIngredientData().getType().getId().equalsIgnoreCase(type))
                .min(Comparator.comparingInt((Ingredient i) -> i.getIngredientData().getTier()).thenComparing(Ingredient::getId))
                .map(i -> "ingredient." + i.getId()).orElse(null);
    }

    static boolean durability(String stat) {
        return stat.equals("max_item_damage") || stat.equals("durability");
    }

    @Override
    public ItemStack item(String path) {
        ItemStack it = TLibs.getItemAPI().getCreator().getItemFromPath(path);
        return it == null || it.getType().isAir() ? null : it;
    }

    private static MMOItem template(String template) {
        ItemStack it = TLibs.getItemAPI().getCreator().getItemFromPath("m." + template);
        return it == null || it.getType().isAir() ? null : new LiveMMOItem(NBTItem.get(it));
    }

    @Override
    public List<String> classes(String template) {
        MMOItem mmo = template(template);
        if (mmo == null) {
            return null;
        }
        if (!(mmo.getData(ItemStats.REQUIRED_CLASS) instanceof StringListData d)) {
            return List.of();
        }
        return d.getList().stream().map(MmoLootForge::cleanClass).filter(Objects::nonNull).toList();
    }

    @Override
    public String playerClass(Player player) {
        return className(player);
    }

    @Override
    public ItemStack make(LootRoller.Plan plan, String template, Set<String> managed, String socket) {
        MMOItem mmo = template(template);
        if (mmo == null) {
            return null;
        }
        // Zero every stat the item will carry first: a stat set on a fresh history would otherwise
        // count twice (once as the history's original, once as the external layer).
        Set<String> zero = new java.util.LinkedHashSet<>(managed);
        zero.addAll(plan.stats().keySet());
        for (String stat : zero) {
            if (!durability(stat)) {
                set(mmo, stat, 0, true);
            }
        }
        plan.stats().forEach((stat, v) -> set(mmo, stat, v, false));
        name(mmo, colour(plan.rarity().colour()) + plan.name());
        List<String> lore = new ArrayList<>();
        plan.lore().forEach(line -> lore.add("§7" + line));
        mmo.setData(ItemStats.LORE, new StringListData(lore));
        mmo.setData(ItemStats.GEM_SOCKETS, new GemSocketsData(new ArrayList<>(Collections.nCopies(plan.sockets(), socket))));
        mmo.setData(ItemStats.UNBREAKABLE, new BooleanData(true));
        ItemStack built = builder.apply(mmo);
        return tagged(plan, plan.look() == null ? built
                : skin(built, plan.look()));
    }

    /**
     * An item with a look (a TLibs item path) on it. ItemsAdder throws while its items are not loaded: the
     * item keeps its plain look then, as nobody may lose a find over it.
     */
    public static ItemStack skin(ItemStack item, String look) {
        try {
            return TLibs.getItemAPI().getArmorMerger().merge(item, Optional.empty(), look);
        } catch (RuntimeException e) {
            org.bukkit.Bukkit.getLogger().warning("[TrialRooms] [dungeons] no look " + look + " for an item: " + e);
            return item;
        }
    }

    /** Marks an item with its rarity, tier, and (when applicable) gear set. */
    static ItemStack tagged(LootRoller.Plan plan, ItemStack item) {
        LootTags.write(item, plan.rarity().id(), plan.tier());
        if (plan.set() != null) {
            GearTags.write(item, new GearTags.Piece(plan.set().id(), plan.base().slot().kind(), plan.power()));
        }
        return item;
    }

    @Override
    public ItemStack makeGem(LootRoller.GemPlan plan, String template, String socket) {
        MMOItem mmo = template(template);
        if (mmo == null) {
            return null;
        }
        set(mmo, plan.stat(), plan.value(), false);
        mmo.setData(ItemStats.GEM_COLOR, new StringData(socket));
        name(mmo, colour(plan.rarity().colour()) + plan.name());
        List<String> lore = new ArrayList<>();
        plan.lore().forEach(line -> lore.add("§7" + line));
        mmo.setData(ItemStats.LORE, new StringListData(lore));
        ItemStack gem = builder.apply(mmo);
        LootTags.write(gem, plan.rarity().id(), plan.tier());
        return gem;
    }

    /** True while the locker sockets a gem: the one time a dungeon gem may go into an item. */
    static boolean socketing;

    static boolean socketing() {
        return socketing;
    }

    @Override
    public Socketed socket(Player player, ItemStack item, ItemStack gem) {
        NBTItem host = NBTItem.get(item);
        GemStone.ApplyResult r;
        socketing = true;
        try {
            r = new GemStone(PlayerData.get(player), NBTItem.get(gem)).applyOntoItem(host, Type.get(host));
        } finally {
            socketing = false;
        }
        return switch (r.getType()) {
            // MMOItems rebuilds the item from its template: TLibs puts its look (skin, model) back
            case SUCCESS -> new Socketed(Socketing.DONE,
                    ItemRebuildMerger.applyBaseline(item, r.getResult(), TLibs.getRebuildConfig()));
            case FAILURE -> new Socketed(Socketing.BROKE, null);
            default -> new Socketed(Socketing.NO_FIT, null);
        };
    }

    /** A stat on the external layer, as crafting writes them; {@code zero} also zeroes the template's own. */
    @SuppressWarnings("deprecation")
    private void set(MMOItem mmo, String stat, double value, boolean zero) {
        ItemStat<?, ?> type = MMOItems.plugin.getStats().get(stat.toUpperCase(Locale.ROOT));
        if (type == null) {
            log.warning("[dungeons] loot: unknown MMOItems stat " + stat);
            return;
        }
        DoubleData data = new DoubleData(value);
        mmo.setData(type, data);
        StatHistory hist = mmo.computeStatHistory(type);
        if (hist == null) {
            return;
        }
        if (zero) {
            hist.clearExternalData();
            if (hist.getOriginalData() instanceof DoubleData og) {
                og.setValue(0);
            }
        } else {
            hist.registerExternalData(data);
        }
        mmo.setStatHistory(type, hist);
    }

    /** Names an item; the history's original too, or the build puts the template's name back. */
    private static void name(MMOItem mmo, String name) {
        mmo.setData(ItemStats.NAME, new NameData(name));
        StatHistory names = mmo.computeStatHistory(ItemStats.NAME);
        if (names != null && names.getOriginalData() instanceof NameData og) {
            og.setString(name);
            mmo.setStatHistory(ItemStats.NAME, names);
        }
    }

    /** Builds an MMOItem into an item (MMOItems' builder needs a running server to even load). */
    static java.util.function.Function<MMOItem, ItemStack> builder = MmoLootForge::build;

    static ItemStack build(MMOItem mmo) {
        return mmo.newBuilder().build();
    }

    /** §x§r§r§g§g§b§b for a #rrggbb colour. */
    static String colour(String hex) {
        StringBuilder b = new StringBuilder("§x");
        for (char c : hex.substring(1).toCharArray()) {
            b.append('§').append(c);
        }
        return b.toString();
    }
}
