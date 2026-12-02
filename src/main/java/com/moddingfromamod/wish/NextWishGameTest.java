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
            NextWish.randomForTest(null);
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
}
