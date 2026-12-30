package com.moddingfromamod.wish;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * #202 through the real entry points ({@link NextWish#offer}, the box's {@link NextWish#sent}): a player with nothing
 * made is offered SOMETHING NEW as a sentence, never a starter's label; an idea he clears is never offered again; and
 * after two ignored in a row the box stays empty.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class NextWishGameTest {

    @GameTest(template = "empty_test", batch = "nextWishIdeas")   // the idea's random seam: its own batch
    public static void aNewPlayerIsOfferedSomethingNewAndAnIgnoredIdeaNeverComesBack(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtnextnew");
        NextWish.forget(p.getUUID());
        MockPlayerNetwork.afterTest(helper, () -> {
            NextWish.forget(p.getUUID());
            NextWish.randomForTest(null); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
        });
        NextWish.randomForTest(new java.util.Random(3));
        NextWish.Idea first = NextWish.offer(p);
        helper.assertTrue(first != null, Component.literal("a new player's box opens with no idea"));
        helper.assertTrue(first.rung() == NextWish.Rung.SOMETHING_NEW,
                Component.literal("a new session starts with something new, not " + first.rung()));
        helper.assertTrue(Recommender.offerable(first.words()),
                Component.literal("the idea is not a sentence the box shows: " + first.words()));

        // he clears it (a blank send): the next idea is new again, and never the one he cleared
        NextWish.sent(p, "");
        NextWish.Idea second = NextWish.offer(p);
        helper.assertTrue(second != null && second.rung() == NextWish.Rung.SOMETHING_NEW,
                Component.literal("after an ignored idea, something new: " + second));
        helper.assertFalse(Recommender.key(second.words()).equals(Recommender.key(first.words())),
                Component.literal("the idea he cleared came back: " + second.words()));

        // he types his own words over it: two ignored in a row, and the box stays empty until he makes something
        NextWish.sent(p, "a castle made of cheese");
        helper.assertTrue(NextWish.offer(p) == null, Component.literal("two ideas ignored in a row, and still offering"));
        helper.succeed();
    }

    /**
     * A starter is offered as an idea only where this world would make it and its charge would let it start: rated by
     * its recipe's commands, as pressing it is ({@code WishService.askWorld}). With no world the item starters are
     * offered; in a world that hides items they are not, and a starter the charge refuses is not, while a creature
     * starter the world allows still is.
     */
    @GameTest(template = "empty_test", batch = "nextWishWorld")   // pins the running world module: its own batch
    public static void aStarterIsOfferedOnlyWhereTheWorldWouldMakeIt(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtnextworld");
        NextWish.forget(p.getUUID());
        MockPlayerNetwork.afterTest(helper, () -> {
            com.moddingfromamod.world.WorldModuleHost.moduleForTest(null); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
            NextWish.forget(p.getUUID());
        });
        java.util.function.Supplier<java.util.Set<String>> starters = () -> {
            java.util.Set<String> out = new java.util.HashSet<>();
            for (Recommender.Candidate c : NextIdeas.of(p, new java.util.Random(1)).ideas()
                    .apply(Recommender.Kind.SOMETHING_NEW)) {
                if (!c.sure().getAsBoolean()) {
                    continue;
                }
                String recipe = ((NextWish.Idea) c.grant()).recipe();
                if (!recipe.isEmpty()) {
                    out.add(recipe);
                }
            }
            return out;
        };
        java.util.Set<String> plain = starters.get();
        helper.assertTrue(plain.contains("starter_lightning_sword") && plain.contains("starter_pet_dragon")
                        && plain.contains("starter_meteor"),
                Component.literal("with no world, the starters are offered: " + plain));

        com.moddingfromamod.world.WorldModuleHost.moduleForTest(new com.moddingfromamod.world.WorldModule() {
            @Override
            public String id() {
                return "gt_no_items";
            }

            @Override
            public com.moddingfromamod.world.Bases start(net.minecraft.server.MinecraftServer server) {
                return null;
            }

            @Override
            public com.moddingfromamod.world.WorldMakes makes() {
                return new com.moddingfromamod.world.WorldMakes() {
                    @Override
                    public com.moddingfromamod.world.MakeView view(com.moddingfromamod.wishbuilder.MakeFacts facts,
                                                                   WishAsk ask) {
                        return "item".equals(facts.kind()) ? com.moddingfromamod.world.MakeView.HIDDEN
                                : com.moddingfromamod.world.MakeView.ALLOWED;
                    }
                };
            }

            @Override
            public WishCharge charge() {
                return new WishCharge() {
                    @Override
                    public java.util.Optional<String> refuses(WishAsk ask) {
                        return "starter_meteor".equals(ask.recipe()) ? java.util.Optional.of("") : java.util.Optional.empty();
                    }
                };
            }
        });
        java.util.Set<String> world = starters.get();
        helper.assertFalse(world.contains("starter_lightning_sword") || world.contains("starter_jump_boots"),
                Component.literal("a world that hides items is offered an item starter: " + world));
        helper.assertFalse(world.contains("starter_meteor"),
                Component.literal("a starter the charge refuses is offered: " + world));
        helper.assertTrue(world.contains("starter_pet_dragon"),
                Component.literal("a starter the world allows is no longer offered: " + world));
        helper.succeed();
    }
}
