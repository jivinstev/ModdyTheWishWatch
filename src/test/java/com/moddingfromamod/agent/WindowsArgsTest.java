package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Arguments a Windows program reads back exactly as they were given (WindowsArgs, the C runtime's quoting rules). */
class WindowsArgsTest {

    /** What the program reads back from the line Java would hand Windows: the quoted arguments joined by spaces. */
    private static List<String> roundTrip(List<String> args) {
        List<String> quoted = WindowsArgs.forProcess(prepend(args), true);
        return WindowsArgs.split(String.join(" ", quoted.subList(1, quoted.size())));
    }

    private static List<String> prepend(List<String> args) {
        var all = new java.util.ArrayList<String>();
        all.add("C:\\Users\\kid\\AppData\\Local\\Programs\\muse\\muse-bin-1.4.25-R9361.1.exe");
        all.addAll(args);
        return all;
    }

    @Test
    void museCodesOwnArgumentsComeBackWhole() {
        // the argument that broke on the runner: the quoted system prompt, one argument
        List<String> args = List.of("exec", "--api-key-stdin", "--json", "--model", "muse-ember-1.0", "-c",
                "run.system_prompt=\"You are a helpful assistant.\"", "--reasoning-effort", "low",
                "Reply with the single word OK.");
        assertEquals(args, roundTrip(args));
    }

    @Test
    void aWishsAwkwardWordsComeBackWhole() {
        List<String> args = List.of("a & b | c %PATH% \"d\" ^e <f>", "", " ", "\"", "\\\"", "back\\slash",
                "ends with a backslash\\", "two\\\\\"quotes\"\"", "tab\there", "new\nline", "émoji ✨", "C:\\dir with space\\file.json",
                "-c", "run.toolset=[\"web_search\",\"web_fetch\"]");
        assertEquals(args, roundTrip(args));
    }

    @Test
    void plainArgumentsAreLeftAsTheyAre() {
        assertEquals("--json", WindowsArgs.quote("--json"));
        assertEquals("muse-spark-1.2-contributor", WindowsArgs.quote("muse-spark-1.2-contributor"));
        assertEquals("\"\"", WindowsArgs.quote(""));
        assertEquals("\"run.system_prompt=\\\"Hi there.\\\"\"", WindowsArgs.quote("run.system_prompt=\"Hi there.\""));
    }

    @Test
    void offWindowsNothingChangesAndTheProgramIsNeverQuoted() {
        List<String> argv = List.of("/home/kid/.local/bin/muse", "exec", "a \"b\"");
        assertSame(argv, WindowsArgs.forProcess(argv, false));
        assertEquals(argv.get(0), WindowsArgs.forProcess(argv, true).get(0));
        assertEquals(true, WindowsArgs.onWindows("Windows Server 2022"));
        assertEquals(false, WindowsArgs.onWindows("Linux"));
    }
}
