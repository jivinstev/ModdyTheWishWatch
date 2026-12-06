package com.moddingfromamod.bag;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.moddingfromamod.store.WishStoreFile;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>One child's Wish Bag on one world, on disk</b> —
 * {@code <players>/<uuid>/wish-bag/<world>.json}.
 *
 * <pre>
 * {"store":"wish-bag","v":1,"world":"main","ownerId":"…",
 *  "items":[{"stack":{…ItemStack.CODEC…}}, …],          ← newest first
 *  "starters":{"v":1,"seeded":["starter_…", …]}}        ← the built-in wishes already put in (#360)
 * </pre>
 *
 * <p><b>{@code starters} is a field with its own version</b> ({@link #STARTERS_SCHEMA}), so the file's schema stays 1
 * and a Moddy from before it still reads the bag (it ignores the field). It lists every built-in wish this bag has been
 * given once ({@link BagStarterSeed}), so one he bins is never put back. A {@code starters} written by a newer Moddy
 * (a higher {@code v}, or a shape this one cannot read) is kept exactly as it is and written back, and nothing is
 * seeded while it is there: a list this Moddy cannot read is never written over with a guess.
 *
 * <p><b>On his SHELF, one file per WORLD</b> (one bag per world — one world's things do
 * not reach another). The shelf is where his things live ({@code docs/WISH_STORES.md} §9),
 * so a world reset does not empty his bag, and each world's file has exactly one writer — the
 * server running that world — so unlike the shared shelf stores it needs no three-way merge.
 *
 * <p>The three rules of {@code WISH_STORES.md} §2 through {@link WishStoreFile}: an unreadable file
 * or one a newer Moddy wrote is REFUSED, latches this bag closed and is never written over (a bag
 * that came back empty and was then saved would be every wished thing he had put away, gone).
 * A stack that will not decode — a mod that supplied it is gone — is KEPT as its raw JSON and
 * written back unchanged, so it survives until the mod does; it is just not shown.
 */
public final class WishBagStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("mfam-wish-bag");

    public static final String STORE = "wish-bag";
    public static final int SCHEMA = 1;
    /** The folder on his shelf. */
    public static final String DIR = "wish-bag";
    /** The version of the {@code starters} field (#360). */
    public static final int STARTERS_SCHEMA = 1;

    private final Path file;
    private final String world;
    private final String owner;
    private final WishStoreFile.Guard guard = new WishStoreFile.Guard();
    /** Entries that would not decode, kept verbatim and written back. */
    private final List<JsonElement> undecodable = new ArrayList<>();
    /** The built-in wishes this bag has been given, in the order they were given. */
    private final java.util.LinkedHashSet<String> seeded = new java.util.LinkedHashSet<>();
    /** A {@code starters} field this Moddy cannot read, kept verbatim; null when it read (or was absent). */
    private JsonElement startersUnread;

    public WishBagStore(Path playersDir, String owner, String world) {
        this.owner = owner;
        this.world = world;
        this.file = playersDir.resolve(owner).resolve(DIR).resolve(world + ".json");
    }

    public Path file() {
        return file;
    }

    /** True while the file may be written (it was read, or was absent). */
    public boolean usable() {
        return guard.mayWrite();
    }

    public String refusalReason() {
        return guard.refusalReason();
    }

    /** Read the bag, newest first; empty when there is none or the file was refused. */
    public List<ItemStack> load(HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        undecodable.clear();
        seeded.clear();
        startersUnread = null;
        guard.reset();
        var read = guard.observe(WishStoreFile.readFile(file, STORE, SCHEMA));
        if (read instanceof WishStoreFile.Read.Refused r) {
            LOGGER.error("MODDY-ALERT could not read {}'s Wish Bag at {}: {}. It stays closed and "
                    + "nothing will be saved over it until a grown-up looks.", owner, file, r.reason());
            return out;
        }
        JsonObject root = WishStoreFile.rootOf(read);
        readStarters(root == null ? null : root.get("starters"));
        JsonElement arr = root == null ? null : root.get("items");
        if (arr == null || !arr.isJsonArray()) {
            return out;
        }
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        for (JsonElement el : arr.getAsJsonArray()) {
            JsonElement stack = el.isJsonObject() ? el.getAsJsonObject().get("stack") : null;
            ItemStack decoded = stack == null ? ItemStack.EMPTY
                    : ItemStack.CODEC.parse(ops, stack).result().orElse(ItemStack.EMPTY);
            if (decoded.isEmpty()) {
                undecodable.add(el);
                continue;
            }
            out.add(decoded);
        }
        if (!undecodable.isEmpty()) {
            LOGGER.warn("{}'s Wish Bag on {} holds {} thing(s) this server cannot rebuild; kept as they "
                    + "are", owner, world, undecodable.size());
        }
        return out;
    }

    /** Write the bag. False when the latch refused the write or the write failed. */
    public boolean save(List<ItemStack> entries, HolderLookup.Provider registries) {
        if (!guard.mayWrite()) {
            LOGGER.error("NOT saving {}'s Wish Bag — {} could not be read ({}). Left alone on purpose.",
                    owner, file, guard.refusalReason());
            return false;
        }
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        JsonArray items = new JsonArray();
        for (ItemStack s : entries) {
            if (s == null || s.isEmpty()) {
                continue;
            }
            var encoded = ItemStack.CODEC.encodeStart(ops, s).result();
            if (encoded.isEmpty()) {
                LOGGER.warn("could not write a {} into {}'s Wish Bag; it is kept in memory", s, owner);
                continue;
            }
            JsonObject o = new JsonObject();
            o.add("stack", encoded.get());
            items.add(o);
        }
        undecodable.forEach(items::add);
        JsonObject payload = new JsonObject();
        payload.addProperty("world", world);
        payload.addProperty("ownerId", owner);
        payload.add("items", items);
        if (startersUnread != null) {
            payload.add("starters", startersUnread);
        } else if (!seeded.isEmpty()) {
            JsonObject st = new JsonObject();
            st.addProperty("v", STARTERS_SCHEMA);
            JsonArray ids = new JsonArray();
            seeded.forEach(ids::add);
            st.add("seeded", ids);
            payload.add("starters", st);
        }
        try {
            WishStoreFile.writeFile(file, STORE, SCHEMA, payload);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("could not save {}'s Wish Bag to {}: {}", owner, file, e.toString());
            return false;
        }
    }

    /** The built-in wishes this bag has been given (#360), in order; a copy. */
    public java.util.Set<String> seeded() {
        return new java.util.LinkedHashSet<>(seeded);
    }

    /** True while the {@code starters} field may be written: it read, or there was none. */
    public boolean seedable() {
        return startersUnread == null;
    }

    /** Record built-in wishes as given. False (nothing recorded) while the field is one this Moddy cannot read. */
    public boolean markSeeded(java.util.Collection<String> ids) {
        if (startersUnread != null) {
            return false;
        }
        seeded.addAll(ids);
        return true;
    }

    private void readStarters(JsonElement el) {
        if (el == null || el.isJsonNull()) {
            return;
        }
        if (!el.isJsonObject() || !el.getAsJsonObject().has("v") || !el.getAsJsonObject().get("v").isJsonPrimitive()
                || !el.getAsJsonObject().get("v").getAsJsonPrimitive().isNumber()
                || el.getAsJsonObject().get("v").getAsInt() != STARTERS_SCHEMA
                || !(el.getAsJsonObject().get("seeded") instanceof JsonArray ids)) {
            startersUnread = el.deepCopy();
            LOGGER.warn("{}'s Wish Bag on {} records its built-in wishes in a shape this Moddy cannot read ({}); kept "
                    + "as it is, and no built-in wish is added", owner, world, el);
            return;
        }
        for (JsonElement id : ids) {
            if (id.isJsonPrimitive()) {
                seeded.add(id.getAsString());
            }
        }
    }
}
