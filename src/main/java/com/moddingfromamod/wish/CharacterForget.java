package com.moddingfromamod.wish;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import com.moddingfromamod.reference.CharacterLinks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>{@code /moddy forget <character>}</b>: forget everything Moddy kept about a named character (docs/MESH_CREATURES.md,
 * "Reuse and forget"). Anyone may: what is kept about a character (its looked-up facts, its checked description, its
 * reference picture and the link that lets a later wish reuse its detailed mesh) is shared by everyone who plays here,
 * and forgetting only makes the next wish for it start from scratch. Creatures already in the world keep their mesh.
 *
 * <p>"Make him again" is forget and remake: when this player's own recent wish named the character, the answer carries
 * a link that wishes those words again, so the remade creature runs every step anew.
 */
public final class CharacterForget {

    private static final Logger LOGGER = LoggerFactory.getLogger("moddy-forget");
    /** How many of the newest wishes are searched for his last wish naming the character. */
    static final int LOOK_BACK = 40;
    /** A chat command longer than this is refused by the client, so no link is offered for it. */
    static final int MAX_COMMAND = 256;

    private CharacterForget() {
    }

    /** {@code /moddy forget} with no name: what Moddy remembers, and how to forget one. */
    static int list(ServerPlayer player) {
        List<String> names = CharacterLinks.all().stream().map(CharacterLinks.Link::shown).toList();
        player.sendSystemMessage(Component.literal(listWords(names)).withStyle(ChatFormatting.GRAY));
        return names.size();
    }

    /** {@code /moddy forget <name>}. Server thread. */
    static int forget(ServerPlayer player, String name) {
        String key = CharacterLinks.key(name);
        // his own last wish for it, found BEFORE the classifications are forgotten (they are how it is recognised)
        Optional<String> again = lastWishFor(WishBook.get(player.getServer()).recent(LOOK_BACK), player.getUUID(), key,
                com.moddingfromamod.reference.CharacterResolver::classifiedAs);
        Optional<CharacterLinks.Forgotten> f = CharacterLinks.forget(name);
        if (f.isEmpty()) {
            player.sendSystemMessage(Component.literal(nothingWords()).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        LOGGER.info("{} forgot character {}: {} file(s), {} classification(s), {} mesh reuse link(s)",
                player.getGameProfile().getName(), key, f.get().files(), f.get().classifications(),
                f.get().meshLinks());
        Component msg = Component.literal(forgotWords(f.get().shown())).withStyle(ChatFormatting.GOLD);
        String cmd = again.map(CharacterForget::remakeCommand).orElse(null);
        if (cmd != null) {
            msg = msg.copy().append(Component.literal(" [✨ Make it again]").withStyle(Style.EMPTY
                    .withColor(ChatFormatting.AQUA)
                    .withClickEvent(com.moddingfromamod.compat.ChatEvents.click(ClickEvent.Action.RUN_COMMAND, cmd))
                    .withHoverEvent(com.moddingfromamod.compat.ChatEvents.hoverText(
                            Component.literal(remakeHover(f.get().shown()))))));
        }
        player.sendSystemMessage(msg);
        return 1;
    }

    // ---- the words and the choices, pure ----------------------------------------------------------------------------

    static String forgotWords(String shown) {
        return "🧹 Moddy forgot what he kept about " + shown + ". The next wish for " + shown
                + " starts from scratch. Any " + shown + " already in the world stays just as it is.";
    }

    static String nothingWords() {
        return "🤔 Moddy hasn't kept anything about a character by that name.";
    }

    static String remakeHover(String shown) {
        return "Wish for " + shown + " again, made from scratch";
    }

    static String listWords(List<String> names) {
        if (names.isEmpty()) {
            return "Moddy hasn't kept anything about any character yet.";
        }
        return "Moddy remembers these characters: " + String.join(", ", names)
                + ". Type /moddy forget and a name to make the next wish for it start from scratch.";
    }

    /**
     * His newest wish (of the {@code recent} ones, oldest first) that was classified as the character of {@code key},
     * by its recorded classification ({@code classifiedAs}: no model call).
     */
    static Optional<String> lastWishFor(List<Wish> recent, UUID player, String key,
                                        Function<String, Optional<String>> classifiedAs) {
        for (int i = recent.size() - 1; i >= 0; i--) {
            Wish w = recent.get(i);
            if (w == null || w.text() == null || w.text().isBlank() || !player.equals(w.playerId())) {
                continue;
            }
            Optional<String> c = classifiedAs.apply(w.text());
            if (c.isPresent() && CharacterLinks.key(c.get()).equals(key)) {
                return Optional.of(w.text().strip());
            }
        }
        return Optional.empty();
    }

    /** The link's command: his words as a wish again, or null when too long for a chat command. */
    static String remakeCommand(String words) {
        String cmd = "/" + ChildCommands.WISH + " " + words.replace('\n', ' ').strip();
        return cmd.length() > MAX_COMMAND ? null : cmd;
    }
}
