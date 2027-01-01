package com.moddingfromamod.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;

/**
 * <b>A question with its answers as buttons</b>: a few plain lines, then one or two buttons of equal size. For something
 * a player must read and answer, where a {@link PickPage} has no room for the words and a {@link TuneDialog} has only one
 * action. Closing it answers nothing: Escape on Java and the ✕ on Bedrock run no command.
 *
 * <p>The form is vanilla's {@code multi_action} with no input and no exit action, because that is the one both editions
 * draw as buttons: Geyser turns it into a simple form (words, then a button each), while it makes a dialog with an input
 * a form whose buttons are a dropdown, and runs a {@code confirmation}'s "no" when the form is closed.
 *
 * <p>An address in a line is a link on Java; a Bedrock form cannot carry one, so it must be one a person can type.
 */
public record AskDialog(String title, List<Line> body, List<Button> buttons) {

    public static final int MAX_LINES = 5;
    public static final int MAX_BUTTONS = 2;
    /** The longest line, its address included: about three rows on a phone. */
    public static final int LINE_MAX = 120;
    public static final int LABEL_MAX = 30;
    /** One width for every button, so no answer looks like the expected one. */
    public static final int BUTTON_WIDTH = 150;
    static final int WIDTH = TuneDialog.Words.WIDTH;

    /** Words, an address, or words ending in an address that opens {@code url} on Java. */
    public record Line(String words, String shown, String url) {
        public Line(String words) {
            this(words, "", "");
        }

        public Line {
            shown = shown == null ? "" : shown;
            url = url == null ? "" : url;
            words = words == null ? "" : words;
            if (words.isBlank() && shown.isBlank() || words.length() + shown.length() > LINE_MAX) {
                throw new IllegalArgumentException("a line is 1–" + LINE_MAX + " characters: '" + words + shown + "'");
            }
            if (shown.isEmpty() != url.isEmpty() || !url.isEmpty() && !url.startsWith("https://")) {
                throw new IllegalArgumentException("a line's address is shown AND opens an https:// URL, or neither");
            }
        }
    }

    /** An answer: its words, and the command it runs as the player (no leading slash). */
    public record Button(String label, String command) {
        public Button {
            if (label == null || label.isBlank() || label.length() > LABEL_MAX) {
                throw new IllegalArgumentException("a button is 1–" + LABEL_MAX + " characters: '" + label + "'");
            }
            if (command == null || command.isBlank() || command.startsWith("/") || command.contains("$(")) {
                throw new IllegalArgumentException("the command is plain, with no leading slash: '" + command + "'");
            }
        }
    }

    public AskDialog {
        body = List.copyOf(body);
        buttons = List.copyOf(buttons);
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("a question has a title");
        }
        if (body.isEmpty() || body.size() > MAX_LINES) {
            throw new IllegalArgumentException(body.size() + " lines; a question has 1–" + MAX_LINES);
        }
        if (buttons.isEmpty() || buttons.size() > MAX_BUTTONS) {
            throw new IllegalArgumentException(buttons.size() + " buttons; a question has 1–" + MAX_BUTTONS);
        }
    }

    /** The dialog, as vanilla's codec reads it. */
    public JsonObject json() {
        JsonObject d = new JsonObject();
        d.addProperty("type", "minecraft:multi_action");
        d.add("title", TuneDialog.text(title));
        d.addProperty("can_close_with_escape", true);
        d.addProperty("pause", false);
        d.addProperty("after_action", "close");
        JsonArray lines = new JsonArray();
        for (Line l : body) {
            JsonObject t = TuneDialog.text(l.words());
            if (!l.shown().isEmpty()) {
                JsonObject link = TuneDialog.text(l.shown());
                link.addProperty("color", "aqua");
                link.addProperty("underlined", true);
                JsonObject click = new JsonObject();
                click.addProperty("action", "open_url");
                click.addProperty("url", l.url());
                link.add("click_event", click);
                JsonArray extra = new JsonArray();
                extra.add(link);
                t.add("extra", extra);
            }
            JsonObject o = new JsonObject();
            o.addProperty("type", "minecraft:plain_message");
            o.add("contents", t);
            o.addProperty("width", WIDTH);
            lines.add(o);
        }
        d.add("body", lines);
        JsonArray actions = new JsonArray();
        for (Button b : buttons) {
            JsonObject act = new JsonObject();
            act.addProperty("type", "minecraft:run_command");
            act.addProperty("command", b.command());
            JsonObject o = new JsonObject();
            o.add("label", TuneDialog.text(b.label()));
            o.add("action", act);
            o.addProperty("width", BUTTON_WIDTH);
            actions.add(o);
        }
        d.add("actions", actions);
        d.addProperty("columns", buttons.size());
        return d;   // no exit_action: closing it runs nothing, on either edition
    }
}
