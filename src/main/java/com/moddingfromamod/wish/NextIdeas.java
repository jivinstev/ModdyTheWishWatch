package com.moddingfromamod.wish;

import com.moddingfromamod.wish.Recommender.Candidate;
import com.moddingfromamod.wish.Recommender.Kind;
import com.moddingfromamod.wishbuilder.Apprentice;
import com.moddingfromamod.wishbuilder.BuilderPageFit;
import com.moddingfromamod.wishbuilder.BuilderSettings;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import com.moddingfromamod.wishbuilder.BuilderSpecStore;
import com.moddingfromamod.wishbuilder.BuilderTree;
import com.moddingfromamod.wishbuilder.EditIdeas;
import com.moddingfromamod.wishbuilder.LibraryPresets;
import com.moddingfromamod.wishbuilder.RewishReader;
import com.moddingfromamod.wishbuilder.Schemes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>The candidates for his next idea</b> (#202), made from HIS things only and each checked before it is offered:
 * <ul>
 *   <li>BUILD ON: a change to the newest thing he still keeps. A Builder make's change is one its editor accepts
 *       (granted as that edit); a thing the Magician made gets only a change the typed path makes at once on it (its
 *       colours, a creature's size), and the re-wish reader must be sure it is that change to that thing;</li>
 *   <li>SAME INTEREST: after two or three makes of one kind, a template of {@link NextIdeaPool} filled with the
 *       creature or the colour he keeps choosing;</li>
 *   <li>SOMETHING NEW: a starter he has not made (as its own recipe, asked of the world by its commands as a press
 *       asks it), or a pool wish;</li>
 *   <li>GO TO: "take me to …" for a building or creature of his that stands far from him (granted at once).</li>
 * </ul>
 * Every new-make idea must be read by the Apprentice as SURE, of the kind its line names, must not be read by the
 * re-wish reader as something of his, and must be shown by this world (kept or fitted, never locked or hidden). No
 * idea is offered that this world's charge would refuse to start (its {@code refuses} is free of side effects).
 * Server thread.
 */
final class NextIdeas {

    private NextIdeas() {
    }

    /**
     * The facts the choice needs, and the candidates of each kind: listed when its turn comes, and each one checked only
     * when it is about to be offered ({@link Candidate#sure}). Checking every idea of every kind to offer one took
     * 5 s and more on the server thread after a restart.
     */
    record Made(java.util.function.Function<Kind, List<Candidate>> ideas, long newest, int streak, boolean busy) {
    }

    /** Past this many blocks (or in another dimension) a thing of his is far enough to offer "take me to" it. */
    static final double FAR = 48.0;

    /** How many of his newest things are looked for in the world, for GO TO. */
    static final int LOOKED_FOR = 5;

    /** One thing of his, from the watch or the Builder's store. */
    private record Thing(String id, String what, String name, String said, long at, String recipeId,
                         BuilderSpecStore.Made builder) {
    }

    static Made of(ServerPlayer p, Random random) {
        String me = p.getUUID().toString();
        BuilderSettings settings = BuilderSettings.forPlayer(p.getUUID());
        boolean busy = false;
        List<Thing> things = new ArrayList<>();
        Set<String> builderIds = new HashSet<>();
        Map<String, BuilderSpecStore.Made> makes = settings.enabled()
                ? BuilderSpecStore.all(com.moddingfromamod.runtime.RuntimeConfig.playersDir(), me) : Map.of();
        Set<String> recipesMade = new HashSet<>();
        for (String row : WatchSnapshot.creationsMadeBy(me)) {   // his own makes, never a thing nobody owns
            com.moddingfromamod.marshal.WatchRow.Creation c;
            try {
                c = com.moddingfromamod.marshal.WatchRow.Creation.decode(row);
            } catch (RuntimeException e) {
                continue;
            }
            if (c.inFlight()) {
                busy = true;
                continue;
            }
            if (!c.recipeId().isBlank()) {
                recipesMade.add(c.recipeId());
            }
            String builderId = makes.isEmpty() ? null : BuilderSpecStore.idFor(makes, c.id(), c.name());
            BuilderSpecStore.Made made = builderId == null ? null : makes.get(builderId);
            if (builderId != null) {
                builderIds.add(builderId);
            }
            String what = what(c.kind());
            String said = made != null ? EditIdeas.said(made.read()) : EditIdeas.said(c.name(), true, what);
            things.add(new Thing(c.id(), made != null ? made.kind() : what, c.name(), said, c.updatedAt(),
                    c.recipeId(), made));
        }
        for (BuilderSpecStore.Made m : makes.values()) {
            if (!builderIds.contains(m.id())) {   // a Builder make the watch does not list (a picture, an event…)
                BuilderSpec spec;
                try {
                    spec = m.read();
                } catch (RuntimeException e) {
                    continue;
                }
                things.add(new Thing(m.id(), m.kind(), spec.name(), EditIdeas.said(spec), m.at(), "", m));
            }
        }
        things.sort(Comparator.comparingLong(Thing::at).reversed());
        long newest = things.isEmpty() ? 0L : things.get(0).at();
        String streakKind = streakKind(things);
        int streak = streakKind == null ? 1 : streakOf(things, streakKind);

        Rewish.Shelf shelf = new Rewish.Shelf(p);   // his things as the reader wants them, once for every line read
        return new Made(kind -> switch (kind) {
            case BUILD_ON -> things.isEmpty() ? List.of() : buildOn(p, settings, things.get(0), shelf);
            case SAME_INTEREST -> streakKind == null ? List.of() : interest(p, settings, things, streakKind, shelf);
            case SOMETHING_NEW -> fresh(p, settings, recipesMade, shelf);
            case GO_TO -> goTo(p, things, shelf);
        }, newest, streak, busy);
    }

    /** The re-wish reader's word for a watch kind (creature, building, item). */
    static String what(String kind) {
        return switch (kind == null ? "" : kind) {
            case "creature", "species", "mob", "ride" -> "creature";
            case "building", "build" -> "building";
            default -> kind == null ? "" : kind;
        };
    }

    /** The kind two or three of his last three makes share, or null. Creatures and rides are one interest. */
    static String streakKind(List<Thing> newestFirst) {
        Map<String, Integer> n = new HashMap<>();
        for (Thing t : newestFirst.subList(0, Math.min(3, newestFirst.size()))) {
            n.merge(interestOf(t.what()), 1, Integer::sum);
        }
        return n.entrySet().stream().filter(e -> e.getValue() >= 2).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    private static int streakOf(List<Thing> newestFirst, String kind) {
        int n = 0;
        for (Thing t : newestFirst.subList(0, Math.min(3, newestFirst.size()))) {
            n += interestOf(t.what()).equals(kind) ? 1 : 0;
        }
        return n;
    }

    private static String interestOf(String kind) {
        return "ride".equals(kind) ? "creature" : kind;
    }

    // ── BUILD ON ─────────────────────────────────────────────────────────────────────────────────────────────────

    private static List<Candidate> buildOn(ServerPlayer p, BuilderSettings settings, Thing t, Rewish.Shelf shelf) {
        List<Candidate> out = new ArrayList<>();
        if (t.builder() != null && !t.builder().magicianTouched()) {
            BuilderSpec spec;
            try {
                spec = t.builder().read();
            } catch (RuntimeException e) {
                return out;
            }
            if (charged(WishAsk.of(p.getUUID(), WishSource.TYPED, WishAsk.Magic.BUILDER))) {
                return out;
            }
            for (EditIdeas.Idea idea : EditIdeas.candidates(spec, LibraryPresets.SHIPPED)) {
                out.add(new Candidate(idea.words(), Kind.BUILD_ON, new NextWish.Idea(idea.words(),
                        NextWish.Rung.BUILD_ON, "", t.builder().id(), idea.ops()),
                        () -> com.moddingfromamod.wishbuilder.BuilderEdit.apply(settings.allow(), LibraryPresets.SHIPPED,
                                t.builder().id(), spec, idea.ops()).ok()));
            }
            return out;
        }
        if (t.builder() != null) {
            return out;   //: a Builder make the Magician changed: no change is sure to be made at once
        }
        if (charged(WishAsk.of(p.getUUID(), WishSource.TYPED, WishAsk.Magic.APPRENTICE))) {
            return out;
        }
        for (EditIdeas.Idea idea : EditIdeas.forMagician(what(t.what()), t.said())) {
            out.add(new Candidate(idea.words(), Kind.BUILD_ON, NextWish.Idea.typed(idea.words(), NextWish.Rung.BUILD_ON),
                    () -> {
                        RewishReader.Answer a = Rewish.readOnly(p, idea.words(), shelf);
                        return a != null && a.band() == RewishReader.Band.SURE
                                && a.intent() == RewishReader.Intent.EDIT && t.id().equals(a.label());
                    }));
        }
        return out;
    }

    // ── SAME INTEREST, SOMETHING NEW ────────────────────────────────────────────────────────────────────────────

    private static List<Candidate> interest(ServerPlayer p, BuilderSettings settings, List<Thing> things, String kind,
                                            Rewish.Shelf shelf) {
        Thing source = things.stream().filter(t -> interestOf(t.what()).equals(kind)).findFirst().orElse(null);
        if (source == null) {
            return List.of();
        }
        String creature = creatureWord(settings, source);
        String colour = colourOf(source);
        List<Candidate> out = new ArrayList<>();
        for (NextIdeaPool.Line l : NextIdeaPool.shipped().interest()) {
            if (!l.after().contains(source.what()) && !l.after().contains(kind)) {
                continue;
            }
            String words = NextIdeaPool.fill(l.words(), creature, colour);
            if (words != null) {
                out.add(new Candidate(words, Kind.SAME_INTEREST, NextWish.Idea.typed(words, NextWish.Rung.SAME_INTEREST),
                        () -> readAsNew(p, settings, words, l.kind(), shelf)));
            }
        }
        return out;
    }

    private static List<Candidate> fresh(ServerPlayer p, BuilderSettings settings, Set<String> recipesMade,
                                         Rewish.Shelf shelf) {
        List<Candidate> out = new ArrayList<>();
        // a starter as its own recipe: rated by its commands and asked of this world and its charge, exactly as the
        // recipe is asked when it is pressed (WishService.askWorld), so a world never suggests what it would refuse
        {
            Set<String> shown = new HashSet<>();
            com.moddingfromamod.library.WishLibrary.asPresets().forEach(pr -> shown.add(pr.templateId()));
            for (var e : com.moddingfromamod.library.WishLibrary.snapshot().templates()) {
                if (!shown.contains(e.id()) || recipesMade.contains(e.id())) {
                    continue;
                }
                String phrase = phrase(e.json());
                String words = Recommender.sentence(phrase);
                if (!words.isEmpty()) {
                    out.add(new Candidate(words, Kind.SOMETHING_NEW,
                            new NextWish.Idea(words, NextWish.Rung.SOMETHING_NEW, e.id(), "", List.of()),
                            () -> starterAllowed(p, e.id())));
                }
            }
        }
        if (settings.enabled()) {
            for (NextIdeaPool.Line l : NextIdeaPool.shipped().fresh()) {
                out.add(new Candidate(l.words(), Kind.SOMETHING_NEW,
                        NextWish.Idea.typed(l.words(), NextWish.Rung.SOMETHING_NEW),
                        () -> readAsNew(p, settings, l.words(), l.kind(), shelf)));
            }
        }
        return out;
    }

    /** Would this world make the starter {@code recipe} for him now, and would its charge let the wish start? */
    static boolean starterAllowed(ServerPlayer p, String recipe) {
        WishAsk ask = WishAsk.replay(p.getUUID(), recipe);
        return !charged(ask) && starterMadeHere(p, recipe);
    }

    /**
     * Would this world make the starter {@code recipe} for him: not hidden, not locked (a make fitted to the world's
     * limits still makes)? The world alone, not its charge, which is about this moment and not the wish.
     */
    static boolean starterMadeHere(ServerPlayer p, String recipe) {
        if (!MakeGate.anyWorld()) {
            return true;
        }
        var facts = MakeFactsLookup.forRecipe(p.getServer(), p.getUUID(), recipe);
        return MakeGate.ask(facts, WishAsk.replay(p.getUUID(), recipe)).makes();
    }

    /** Would this world's charge refuse the wish {@code ask}? (Asking is free of side effects: WishCharge#refuses.) */
    static boolean charged(WishAsk ask) {
        try {
            return WishCharge.get().refuses(ask).isPresent();
        } catch (RuntimeException e) {
            return true;   // a charge that cannot answer: no idea it might refuse
        }
    }

    private static String phrase(String json) {
        try {
            var o = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            return o.has("phrase") && o.get("phrase").isJsonPrimitive() ? o.get("phrase").getAsString() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Is this a wish the Apprentice makes, sure and of this kind, that the re-wish reader leaves alone, and that this
     * world shows him?
     */
    static boolean readAsNew(ServerPlayer p, BuilderSettings settings, String words, String kind, Rewish.Shelf shelf) {
        if (!settings.enabled()) {
            return false;
        }
        return com.moddingfromamod.marshal.LocalOnly.during(() -> {
            Apprentice matcher = ApprenticeService.matcher(settings.allow());
            Apprentice.Answer a = matcher.match(words);
            if (a.offers().isEmpty() || matcher.confidence(words, a).band() != Apprentice.Band.SURE
                    || !a.offers().get(0).kind().equals(kind)) {
                return false;
            }
            RewishReader.Answer r = Rewish.readOnly(p, words, shelf);
            if (r != null && r.band() != RewishReader.Band.NOTHING) {
                return false;   // it would be read as a change to (or a copy of) something of his, not this make
            }
            if (charged(WishAsk.of(p.getUUID(), WishSource.TYPED, WishAsk.Magic.APPRENTICE))) {
                return false;
            }
            if (MakeGate.anyWorld()) {
                BuilderPageFit.Seen seen = ApprenticeService.judge(p, settings, a.offers().get(0)).seen();
                return seen == BuilderPageFit.Seen.KEEP || seen == BuilderPageFit.Seen.FIT;
            }
            return true;
        });
    }

    /** The one-word creature he made ("dragon"), from the Builder's own label for its body, else its name. */
    private static String creatureWord(BuilderSettings settings, Thing t) {
        if (!"creature".equals(interestOf(t.what()))) {
            return null;
        }
        String label = null;
        if (t.builder() != null) {
            try {
                String from = t.builder().read().from();
                from = from.startsWith("preset:") ? from.substring("preset:".length()) : from;
                BuilderTree tree = ApprenticeService.tree(settings.allow());
                for (BuilderTree.Kind k : tree.kinds()) {
                    for (BuilderTree.Form f : k.forms()) {
                        for (BuilderTree.Slot s : f.slots()) {
                            for (BuilderTree.Entry e : s.entries()) {
                                if (e.id().equals(from)) {
                                    label = e.label();
                                }
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // no label: its name
            }
        }
        String w = label != null ? label : t.name();
        if (w == null || w.isBlank()) {
            return null;
        }
        w = w.strip();
        if (w.contains(" the ")) {
            w = w.substring(w.indexOf(" the ") + 5);   // "Skye the Dragon": the dragon
        }
        String last = w.substring(w.lastIndexOf(' ') + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return last.isEmpty() ? null : last;
    }

    /** The plain colour of a Builder make ("red"), or null (a mixed scheme, or a thing the Magician made). */
    private static String colourOf(Thing t) {
        if (t.builder() == null) {
            return null;
        }
        try {
            String scheme = t.builder().read().scheme();
            return scheme != null && Schemes.solid(scheme) && EditIdeas.IDEA_SOLIDS.contains(scheme) ? scheme : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ── GO TO ────────────────────────────────────────────────────────────────────────────────────────────────────

    private static List<Candidate> goTo(ServerPlayer p, List<Thing> things, Rewish.Shelf shelf) {
        List<Candidate> out = new ArrayList<>();
        int looked = 0;
        for (Thing t : things) {
            String what = what(t.what());
            if (!"creature".equals(interestOf(what)) && !"building".equals(what)) {
                continue;
            }
            if (looked++ >= LOOKED_FOR) {
                break;
            }
            String words = "Take me to " + t.said();
            out.add(new Candidate(words, Kind.GO_TO, new NextWish.Idea(words, NextWish.Rung.GO_TO, "", t.id(),
                    List.of(), t.name()), () -> standsFar(p, t, words, shelf)));
        }
        return out;
    }

    /** Would "take me to …" take him to this thing, and does it stand far from him? */
    private static boolean standsFar(ServerPlayer p, Thing t, String words, Rewish.Shelf shelf) {
        RewishReader.Answer a = Rewish.readOnly(p, words, shelf);
        if (a == null || a.band() != RewishReader.Band.SURE || a.intent() != RewishReader.Intent.COMMAND
                || !"go".equals(a.verb()) || !t.id().equals(a.label())) {
            return false;
        }
        var place = com.moddingfromamod.place.PlaceFinder.find(p.getServer(), p, t.id() + ":front", "front");
        if (!place.ok()) {
            return false;   // not standing in the world (or not near enough to find): nothing to take him to
        }
        return place.level() != p.level()
                || place.block().distToCenterSqr(p.getX(), p.getY(), p.getZ()) > FAR * FAR;
    }

    /**
     * Read every shipped line once, off the server thread, as part of the Apprentice's warm-up: the first box after a
     * restart otherwise pays for loading and compiling both readers while a player waits.
     */
    static void warm(com.moddingfromamod.wishbuilder.BuilderAllowlist allow) {
        Apprentice matcher = ApprenticeService.matcher(allow);
        RewishReader reader = Rewish.reader(allow);
        for (NextIdeaPool.Line l : NextIdeaPool.shipped().fresh()) {
            com.moddingfromamod.marshal.LocalOnly.during(() -> {
                matcher.confidence(l.words(), matcher.match(l.words()));
                return reader.read(l.words(), List.of(), List.of(), null);
            });
        }
    }
}
