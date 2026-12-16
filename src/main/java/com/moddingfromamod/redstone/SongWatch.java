package com.moddingfromamod.redstone;

import com.moddingfromamod.agent.AgentBridge;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Listens to a row of note blocks, every tick: which ones were struck (a note block's {@code powered} going on is the
 * moment it plays), grouped by tick, for as long as asked. A tune's notes are two ticks long, so anything that looks
 * less often than every tick misses them (the proof's lesson, {@link MechanismProof}).
 */
@EventBusSubscriber
public final class SongWatch {

    /** What was heard: for each tick something was struck, the pitches struck on it (lowest first). */
    public record Heard(List<List<Integer>> chords, int firstTick, int ticks) {
        public int notes() {
            return chords.stream().mapToInt(List::size).sum();
        }

        /** Every pitch heard at least once. */
        public java.util.Set<Integer> pitches() {
            TreeSet<Integer> s = new TreeSet<>();
            chords.forEach(s::addAll);
            return s;
        }
    }

    private static final List<SongWatch> RUNNING = new CopyOnWriteArrayList<>();

    final ServerLevel level;
    final Map<BlockPos, Integer> blocks;
    final Map<BlockPos, Boolean> was = new LinkedHashMap<>();
    final List<List<Integer>> chords = new ArrayList<>();
    final int limit;
    int ticks, first = -1, quietFor;
    final int stopAfterQuiet;
    final CompletableFuture<Heard> done = new CompletableFuture<>();

    SongWatch(ServerLevel level, Map<BlockPos, Integer> blocks, int limit, int stopAfterQuiet) {
        this.level = level;
        this.blocks = blocks;
        this.limit = limit;
        this.stopAfterQuiet = stopAfterQuiet;
    }

    /**
     * Off the server thread: runs {@code start} on the server (a press), then listens to {@code blocks} (each note
     * block and its pitch) for up to {@code limit} ticks, stopping early once it has heard something and then nothing
     * for {@code stopAfterQuiet} ticks (0: never early).
     */
    public static Heard listen(ServerLevel level, Map<BlockPos, Integer> blocks, int limit, int stopAfterQuiet,
                               Runnable start) {
        SongWatch w = new SongWatch(level, blocks, limit, stopAfterQuiet);
        AgentBridge.onServer(() -> {
            w.blocks.keySet().forEach(p -> w.was.put(p, struck(level, p)));
            RUNNING.add(w);
            start.run();
            return null;
        }, 10_000L);
        try {
            return w.done.get(Math.max(30, limit / 10 + 30), TimeUnit.SECONDS);
        } catch (Exception e) {
            RUNNING.remove(w);
            return new Heard(List.copyOf(w.chords), w.first, w.ticks);
        }
    }

    static boolean struck(ServerLevel level, BlockPos p) {
        var s = level.getBlockState(p);
        return s.is(Blocks.NOTE_BLOCK) && s.getValue(BlockStateProperties.POWERED);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        for (SongWatch w : RUNNING) {
            try {
                w.tick();
            } catch (RuntimeException e) {
                w.finish();
            }
        }
    }

    void tick() {
        ticks++;
        List<Integer> now = new ArrayList<>();
        for (var e : blocks.entrySet()) {
            boolean on = struck(level, e.getKey());
            if (on && !was.getOrDefault(e.getKey(), false)) {
                now.add(e.getValue());
            }
            was.put(e.getKey(), on);
        }
        if (!now.isEmpty()) {
            now.sort(Integer::compare);
            chords.add(now);
            if (first < 0) {
                first = ticks;
            }
            quietFor = 0;
        } else if (first >= 0) {
            quietFor++;
        }
        if (ticks >= limit || (stopAfterQuiet > 0 && first >= 0 && quietFor >= stopAfterQuiet)) {
            finish();
        }
    }

    void finish() {
        RUNNING.remove(this);
        done.complete(new Heard(List.copyOf(chords), first, ticks));
    }

    /**
     * How well {@code heard} plays {@code tune}: null when every note of the tune came, in order (each beat's notes
     * together); else what was wrong.
     */
    public static String matches(Tune tune, Heard heard) {
        List<List<Integer>> want = new ArrayList<>();
        for (List<Integer> b : tune.beats()) {
            if (!b.isEmpty()) {
                List<Integer> s = new ArrayList<>(b);
                s.sort(Integer::compare);
                want.add(s);
            }
        }
        if (!want.equals(heard.chords())) {
            int i = 0;
            while (i < Math.min(want.size(), heard.chords().size()) && want.get(i).equals(heard.chords().get(i))) {
                i++;
            }
            return "heard " + heard.chords().size() + " of " + want.size() + " notes; the first wrong one is number "
                    + (i + 1) + ": wanted " + (i < want.size() ? want.get(i) : "nothing") + ", heard "
                    + (i < heard.chords().size() ? heard.chords().get(i) : "nothing");
        }
        return null;
    }
}
