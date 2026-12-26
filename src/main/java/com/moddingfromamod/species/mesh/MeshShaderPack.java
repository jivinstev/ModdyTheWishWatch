package com.moddingfromamod.species.mesh;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * <b>The ONE constant shader pack a server pushes at join for detailed creatures</b> (docs/MESH_CREATURES.md), built
 * at start: no wait for the first creature.
 *
 * <p>A detailed creature is drawn by two of the CLIENT's own shaders with a few sections of ours added: J3 by its item
 * shader (a creature's triangles carried in an item display's texture) and J4 by its text shader (a creature carried in
 * a map's pixels, which the text shader draws). Only our sections ship in the jar ({@code meshpack/j3.glsl},
 * {@code j4.vsh.glsl}, {@code j4.fsh.glsl}); the vanilla shaders they are added to are the client's own, never copied
 * into this repository. {@link #patchJ3} and {@link #patchJ4} rename the vanilla {@code main} and add a new one that
 * runs it first, then ours: every vertex and pixel that is not a detailed creature's is drawn exactly as vanilla draws
 * it.
 *
 * <p>Where the vanilla shaders come from: in single-player and on a LAN host the server runs inside the player's own
 * game, so they are read from the installed client ({@code client/InstalledShaders}: no network). A dedicated server has
 * no client files, so it fetches the two shaders of each client version it serves from Mojang (their client jar, read
 * by byte ranges and checked; {@link #fetch}) once, and caches them. Each Minecraft version that changed these shaders
 * is a {@link Dialect}; the pack carries the base one and an overlay per newer one.
 */
public final class MeshShaderPack {

    static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    static final String CORE = "assets/minecraft/shaders/core/";

    private MeshShaderPack() {
    }

    /**
     * A client version's shader dialect: what its two shaders are called, how it imports a file, whether every
     * varying needs a location, how its text shader reads the light map, and where the pack puts it ({@code ""}: the
     * base {@code assets/}; else an overlay directory).
     */
    public record Dialect(String version, String overlay, String item, String text, boolean include, boolean locations,
                          String light, boolean overlayColor) {

        /** The pack path of one of this dialect's core shaders. */
        String path(String file) {
            return (overlay.isEmpty() ? "" : overlay + "/") + CORE + file;
        }

        String inc() {
            return include ? "#include" : "#moj_import";
        }
    }

    /** 1.21.8 (and the 1.21.x clients that share its shaders): the pack's base. */
    public static final Dialect BASE = new Dialect("1.21.8", "", "rendertype_item_entity_translucent_cull",
            "rendertype_text", false, false, "texelFetch(Sampler2, UV2 / 16, 0)", false);
    /** The newer clients, each an overlay. */
    public static final List<Dialect> NEWER = List.of(
            new Dialect("26.2", "v26_2", "item", "text", false, false, "sample_lightmap(Sampler2, UV2)", true),
            new Dialect("26.3", "v26_3", "item", "text", true, true, "sample_lightmap(Sampler2, UV2)", true));
    public static final List<Dialect> ALL = List.of(BASE, NEWER.get(0), NEWER.get(1));

    /** The pack's description and formats: the base for 1.21.x, an overlay for each newer dialect. */
    static final String MCMETA = """
            {
             "pack": {
              "description": "Moddy: detailed creatures",
              "pack_format": 64,
              "supported_formats": {
               "min_inclusive": 64,
               "max_inclusive": 999
              },
              "min_format": 64,
              "max_format": 999
             },
             "overlays": {
              "entries": [
               {
                "directory": "v26_2",
                "min_format": 88,
                "max_format": 96
               },
               {
                "directory": "v26_3",
                "min_format": 97,
                "max_format": 120
               }
              ]
             }
            }
            """;

    /** A client's own two shaders, vertex and fragment each: what {@link #build} adds our sections to. */
    public record Vanilla(String itemV, String itemF, String textV, String textF) {

        /** The cache's file names (the same for every version). */
        static final List<String> FILES = List.of("item.vsh", "item.fsh", "text.vsh", "text.fsh");

        /** A version cached in {@code dir}, or null when any of the four is missing. */
        public static Vanilla read(Path dir) throws IOException {
            for (String f : FILES) {
                if (!Files.isRegularFile(dir.resolve(f))) {
                    return null;
                }
            }
            return new Vanilla(Files.readString(dir.resolve("item.vsh")), Files.readString(dir.resolve("item.fsh")),
                    Files.readString(dir.resolve("text.vsh")), Files.readString(dir.resolve("text.fsh")));
        }

        /** Write it to {@code dir} under the cache's names. */
        void write(Path dir) throws IOException {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("item.vsh"), itemV);
            Files.writeString(dir.resolve("item.fsh"), itemF);
            Files.writeString(dir.resolve("text.vsh"), textV);
            Files.writeString(dir.resolve("text.fsh"), textF);
        }
    }

    /** The dialect of a client version, or null when it is none this pack draws. */
    public static Dialect dialect(String version) {
        for (Dialect d : ALL) {
            if (d.version().equals(version)) {
                return d;
            }
        }
        if (version != null && version.startsWith("1.21.")) {
            return BASE;
        }
        return null;
    }

    /** One of our files, from the jar. */
    static String ours(String rel) throws IOException {
        String s = com.moddingfromamod.plugin.ModResources.text("/meshpack/" + rel);
        if (s == null) {
            throw new IOException("the mod's jar has no meshpack/" + rel);
        }
        return s;
    }

    /** A section of one of our files: the text between its {@code //@name} line and the next {@code //@} line. */
    static String section(String file, String name) {
        String tag = "//@" + name + "\n";
        int a = file.indexOf(tag);
        if (a < 0) {
            throw new IllegalArgumentException("no section " + name);
        }
        a += tag.length();
        int b = file.indexOf("//@", a);
        return file.substring(a, b < 0 ? file.length() : b);
    }

    /** What a build made: the pack, and the dialects it had no vanilla shaders for (those clients draw no mesh). */
    public record Built(Path pack, List<String> missing) {
    }

    /**
     * Build the pack into {@code out} (replaced whole) from each dialect's vanilla shaders ({@code found}, by
     * version). Pure file work, milliseconds.
     */
    public static Built build(Path out, Map<String, Vanilla> found) throws IOException {
        Path tmp = out.resolveSibling(out.getFileName() + ".part");
        deleteTree(tmp);
        Files.createDirectories(tmp);
        Files.writeString(tmp.resolve("pack.mcmeta"), MCMETA);
        String j3 = ours("j3.glsl");
        String j4v = ours("j4.vsh.glsl");
        String j4f = ours("j4.fsh.glsl");
        List<String> missing = new ArrayList<>();
        for (Dialect d : ALL) {
            Vanilla v = found == null ? null : found.get(d.version());
            if (v == null) {
                missing.add(d.version());
                continue;
            }
            String[] item = patchJ3(v.itemV(), v.itemF(), j3, d);
            String[] text = patchJ4(v.textV(), v.textF(), j4v, j4f, d);
            write(tmp.resolve(d.path(d.item() + ".vsh")), item[0]);
            write(tmp.resolve(d.path(d.item() + ".fsh")), item[1]);
            write(tmp.resolve(d.path(d.text() + ".vsh")), text[0]);
            write(tmp.resolve(d.path(d.text() + ".fsh")), text[1]);
        }
        deleteTree(out);
        Files.createDirectories(out.getParent());
        Files.move(tmp, out, StandardCopyOption.ATOMIC_MOVE);
        return new Built(out, List.copyOf(missing));
    }

    private static void write(Path f, String s) throws IOException {
        Files.createDirectories(f.getParent());
        Files.writeString(f, s);
    }

    /**
     * J3 added to a client's OWN item shader: vanilla's {@code main} is renamed and called first, then J3's mesh test
     * and, for a mesh vertex, its position, fog, colour (and, where the dialect has it, overlay) overwritten; the
     * fragment takes white for a mesh (its colour came with the vertex). Every other vertex is vanilla's. Returns
     * {vertex, fragment}.
     */
    static String[] patchJ3(String v, String f, String j3, Dialect d) {
        boolean d3 = d.locations();
        String loc = d3 ? "layout(location = 8) " : "";
        String helpers = section(j3, "helpers");
        String pre = section(j3, "pre");
        String body = section(j3, "body");
        // vertex
        v = once(v, "void main() {", "void vanillaMain() {");
        int firstIn = need(v, d3 ? "\nlayout(location = 0) in" : "\nin ");
        v = v.substring(0, firstIn) + "\n" + d.inc() + " <minecraft:globals.glsl>\n" + v.substring(firstIn);
        String decl = "\nuniform sampler2D Sampler0;\n" + loc + "flat out int isMesh;\n\n"
                + "// J3 (inserted by Moddy's MeshShaderPack)\n" + helpers;
        v = once(v, "void vanillaMain() {", decl + "\nvoid vanillaMain() {");
        v = v + "\nvoid main() {\n    vanillaMain();\n    isMesh = 0;\n    vec3 pos = Position;\n    vec4 col = Color;\n"
                + pre + body
                + "        isMesh = 1;\n"
                + "        gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);\n"
                + "#ifndef OIT_ALPHA_ONLY\n"
                + "        sphericalVertexDistance = fog_spherical_distance(pos);\n"
                + "        cylindricalVertexDistance = fog_cylindrical_distance(pos);\n"
                + (d.overlayColor() ? "        overlayColor = vec4(0.0, 0.0, 0.0, 1.0);\n" : "")
                + "#endif\n"
                + (d.overlayColor() ? "        vertexColor = col;\n" : "        vertexColor = col * " + d.light() + ";\n")
                + "    }\n}\n";
        if (d.include()) {                        // its renderer compiles Vulkan-style GLSL: the vertex index is renamed
            v = v.replace("gl_VertexID", "gl_VertexIndex");
        }
        // fragment
        int firstF = need(f, d3 ? "\n#ifndef OIT_ALPHA_ONLY\nlayout(location = 0) in" : "\nin ");
        f = f.substring(0, firstF) + "\n" + loc + "flat in int isMesh;\n" + f.substring(firstF);
        String a = "texture(Sampler0, texCoord0)";
        if (f.indexOf(a) < 0 || f.indexOf(a) != f.lastIndexOf(a)) {
            throw new IllegalArgumentException("the " + d.version() + " item fragment shader changed: re-read it");
        }
        f = f.replace(a, "(isMesh == 1 ? vec4(1.0) : " + a + ")");   // J3: a mesh's colour came with the vertex
        return new String[]{v, f};
    }

    /** J4's varyings, vertex to fragment: name, type, and how many locations each takes. */
    private static final String[][] J4_VARYINGS = {
            {"int", "isMesh", "1"}, {"vec3", "mC", "1"}, {"vec2", "mHR", "1"}, {"float", "mHurt", "1"},
            {"vec4", "mSeg[16]", "16"}, {"mat4", "mInvPV", "4"}, {"vec4", "mLight", "1"}};

    /** The J4 varyings declared {@code out} (vertex) or {@code in} (fragment), from location 4 where needed. */
    static String j4Varyings(String dir, Dialect d) {
        StringBuilder sb = new StringBuilder();
        int at = 4;                                   // the vanilla text shader's own varyings take 0-3
        for (String[] x : J4_VARYINGS) {
            sb.append(d.locations() ? "layout(location = " + at + ") " : "").append("flat ").append(dir).append(' ')
                    .append(x[0]).append(' ').append(x[1]).append(";\n");
            at += Integer.parseInt(x[2]);
        }
        return sb.toString();
    }

    /** The imports J4 needs that this vanilla shader does not already make. */
    private static String imports(String shader, Dialect d, String... files) {
        StringBuilder sb = new StringBuilder();
        for (String file : files) {
            if (!shader.contains("<minecraft:" + file + ">")) {
                sb.append(d.inc()).append(" <minecraft:").append(file).append(">\n");
            }
        }
        return sb.toString();
    }

    /** The guard vanilla's own world-only declarations sit under (true on a client that has no such switches). */
    static final String WORLD = "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n";

    /**
     * J4 added to a client's OWN text shader (maps are drawn with it). Vertex: vanilla's {@code main} runs first, then,
     * for a J4 map, ours grows its quad to cover the creature and passes the creature's pose and parts on. Fragment: a
     * J4 pixel is ray-cast by ours, which writes its depth; every other pixel is vanilla's, passing the rasterised depth
     * on (a shader that writes the depth on one path must write it on every path). Returns {vertex, fragment}.
     */
    static String[] patchJ4(String v, String f, String j4v, String j4f, Dialect d) {
        // vertex
        v = once(v, "void main() {", "void vanillaMain() {");
        String vdecl = "// J4 (inserted by Moddy's MeshShaderPack)\n" + WORLD
                + imports(v, d, "globals.glsl", "projection.glsl")
                + (v.contains("uniform sampler2D Sampler0;") ? "" : "uniform sampler2D Sampler0;\n")
                + j4Varyings("out", d) + "\n" + section(j4v, "helpers") + "#endif\n\n";
        v = once(v, "void vanillaMain() {", vdecl + "void vanillaMain() {");
        String body = section(j4v, "body");
        if (!body.contains("J4_LIGHT")) {
            throw new IllegalArgumentException("j4.vsh.glsl lost its J4_LIGHT");
        }
        v = v + "\nvoid main() {\n    vanillaMain();\n" + WORLD + body.replace("J4_LIGHT", d.light()) + "#endif\n}\n";
        // fragment
        f = once(f, "void main() {", "void vanillaMain() {");
        String fdecl = "// J4 (inserted by Moddy's MeshShaderPack)\n" + WORLD
                + imports(f, d, "fog.glsl", "globals.glsl", "projection.glsl")
                + j4Varyings("in", d) + "\n" + section(j4f, "helpers") + "#endif\n\n";
        f = once(f, "void vanillaMain() {", fdecl + "void vanillaMain() {");
        f = f + "\nvoid main() {\n" + WORLD
                + "    gl_FragDepth = gl_FragCoord.z;\n"
                + "    if (isMesh >= 1) {\n        meshMain();\n        return;\n    }\n"
                + "#endif\n    vanillaMain();\n}\n";
        return new String[]{v, f};
    }

    private static int need(String s, String what) {
        int i = s.indexOf(what);
        if (i < 0) {
            throw new IllegalArgumentException("shader has no `" + what.strip() + "`: the vanilla shader changed");
        }
        return i;
    }

    private static String once(String s, String what, String with) {
        int i = need(s, what);
        if (s.indexOf(what, i + 1) >= 0) {
            throw new IllegalArgumentException("shader has `" + what.strip() + "` twice: the vanilla shader changed");
        }
        return s.substring(0, i) + with + s.substring(i + what.length());
    }

    /** Byte ranges of one remote file (a client jar), so two small entries need not cost the whole jar. */
    interface Ranged {
        /** The last {@code n} bytes, and the file's whole length in {@code len[0]}. */
        byte[] tail(int n, long[] len) throws IOException, InterruptedException;

        /** {@code n} bytes from {@code off} (fewer only at the end of the file). */
        byte[] range(long off, int n) throws IOException, InterruptedException;
    }


    /**
     * The named entries of a remote zip, read by RANGES: the zip's index from its tail, then each entry's own bytes
     * (a few KB in all, against a 39 MB client jar: measured 2 min 14 s for the whole jar on a server-like line, the
     * whole reason this exists). Each entry is checked against the CRC-32 the jar's own index gives it. Returns null
     * when the zip is one this reader does not take (ZIP64, an entry it cannot find, another compression), so the
     * caller falls back to the whole jar.
     */
    static java.util.Map<String, byte[]> entries(Ranged r, String... names) throws IOException, InterruptedException {
        long[] len = new long[1];
        byte[] tail = r.tail(65536 + 22, len);
        int eocd = -1;
        for (int i = tail.length - 22; i >= 0; i--) {
            if (u32(tail, i) == 0x06054b50L) {
                eocd = i;
                break;
            }
        }
        if (eocd < 0) {
            return null;
        }
        long cdSize = u32(tail, eocd + 12);
        long cdOff = u32(tail, eocd + 16);
        if (cdSize == 0xFFFFFFFFL || cdOff == 0xFFFFFFFFL || cdSize > 64 << 20) {
            return null;                                     // ZIP64: not a client jar's shape today
        }
        long tailStart = len[0] - tail.length;
        byte[] cd;
        if (cdOff >= tailStart) {
            int from = (int) (cdOff - tailStart);
            cd = java.util.Arrays.copyOfRange(tail, from, from + (int) cdSize);
        } else {
            cd = r.range(cdOff, (int) cdSize);
        }
        java.util.Map<String, byte[]> out = new java.util.LinkedHashMap<>();
        for (int p = 0; p + 46 <= cd.length && u32(cd, p) == 0x02014b50L; ) {
            int method = u16(cd, p + 10);
            long crc = u32(cd, p + 16);
            long comp = u32(cd, p + 20);
            long size = u32(cd, p + 24);
            int nl = u16(cd, p + 28);
            int el = u16(cd, p + 30);
            int cl = u16(cd, p + 32);
            long local = u32(cd, p + 42);
            String name = new String(cd, p + 46, nl, StandardCharsets.UTF_8);
            p += 46 + nl + el + cl;
            if (!java.util.Arrays.asList(names).contains(name)) {
                continue;
            }
            if ((method != 0 && method != 8) || comp > 16 << 20 || size > 16 << 20) {
                return null;
            }
            byte[] head = r.range(local, 30);
            if (head.length < 30 || u32(head, 0) != 0x04034b50L) {
                return null;
            }
            byte[] data = r.range(local + 30 + u16(head, 26) + u16(head, 28), (int) comp);
            byte[] plain;
            if (method == 0) {
                plain = data;
            } else {
                java.util.zip.Inflater inf = new java.util.zip.Inflater(true);
                try {
                    inf.setInput(data);
                    plain = new byte[(int) size];
                    int got = 0;
                    while (got < plain.length && !inf.finished()) {
                        int k = inf.inflate(plain, got, plain.length - got);
                        if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
                            break;
                        }
                        got += k;
                    }
                    if (got != plain.length) {
                        throw new IOException(name + ": inflated " + got + " of " + plain.length + " bytes");
                    }
                } catch (java.util.zip.DataFormatException ex) {
                    throw new IOException(name + ": " + ex.getMessage());
                } finally {
                    inf.end();
                }
            }
            java.util.zip.CRC32 c = new java.util.zip.CRC32();
            c.update(plain);
            if (plain.length != size || c.getValue() != crc) {
                throw new IOException(name + ": its bytes do not match the jar's own index (CRC-32)");
            }
            out.put(name, plain);
        }
        return out.size() == names.length ? out : null;
    }

    private static long u32(byte[] b, int i) {
        return (b[i] & 0xFFL) | (b[i + 1] & 0xFFL) << 8 | (b[i + 2] & 0xFFL) << 16 | (b[i + 3] & 0xFFL) << 24;
    }

    private static int u16(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
    }

    /** Ranges over HTTP (Mojang's jar host answers them: 206, measured). */
    static Ranged http(HttpClient http, String url) {
        return new Ranged() {
            @Override
            public byte[] tail(int n, long[] len) throws IOException, InterruptedException {
                HttpResponse<byte[]> res = send(http, url, "bytes=-" + n);
                String cr = res.headers().firstValue("content-range").orElse("");
                int slash = cr.lastIndexOf('/');
                if (res.statusCode() != 206 || slash < 0) {
                    throw new IOException(url + " does not answer byte ranges (" + res.statusCode() + ")");
                }
                len[0] = Long.parseLong(cr.substring(slash + 1).strip());
                return res.body();
            }

            @Override
            public byte[] range(long off, int n) throws IOException, InterruptedException {
                if (n == 0) {
                    return new byte[0];
                }
                HttpResponse<byte[]> res = send(http, url, "bytes=" + off + "-" + (off + n - 1));
                if (res.statusCode() != 206) {
                    throw new IOException(url + " does not answer byte ranges (" + res.statusCode() + ")");
                }
                return res.body();
            }
        };
    }

    private static HttpResponse<byte[]> send(HttpClient http, String url, String range)
            throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url)).header("Range", range)
                .timeout(Duration.ofSeconds(60)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }


    /** A dialect's four shader entries in its client jar, in {@link Vanilla#FILES}' order. */
    static String[] entries(Dialect d) {
        return new String[]{CORE + d.item() + ".vsh", CORE + d.item() + ".fsh", CORE + d.text() + ".vsh",
                CORE + d.text() + ".fsh"};
    }

    /**
     * Fetch a stock client's two shaders into {@code dir/<version>/} (as {@link Vanilla#FILES}): Mojang's manifest, that
     * version's client jar, only those entries. By byte RANGES first (about a second, each file checked against the
     * jar's CRC-32), else the whole jar with its sha1 checked against Mojang's manifest. A version already there is
     * left alone. For a dedicated server, which has no client files; never on the server thread.
     */
    public static void fetch(Path dir, Dialect d) throws IOException, InterruptedException {
        Path dest = dir.resolve(d.version());
        if (Vanilla.read(dest) != null) {
            return;
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        JsonObject manifest = JsonParser.parseString(new String(get(http, MANIFEST), StandardCharsets.UTF_8))
                .getAsJsonObject();
        String url = null;
        for (var e : manifest.getAsJsonArray("versions")) {
            if (d.version().equals(e.getAsJsonObject().get("id").getAsString())) {
                url = e.getAsJsonObject().get("url").getAsString();
            }
        }
        if (url == null) {
            throw new IOException(d.version() + " is not in Mojang's version manifest");
        }
        JsonObject client = JsonParser.parseString(new String(get(http, url), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("downloads").getAsJsonObject("client");
        String jarUrl = client.get("url").getAsString();
        String[] names = entries(d);
        Map<String, byte[]> got;
        try {
            got = entries(http(http, jarUrl), names);
        } catch (IOException ex) {
            got = null;                                      // the whole jar below, sha1-checked
        }
        if (got == null) {
            byte[] jar = get(http, jarUrl);
            if (!sha1(jar).equals(client.get("sha1").getAsString())) {
                throw new IOException(d.version() + ": the client jar's sha1 does not match Mojang's manifest");
            }
            got = new LinkedHashMap<>();
            try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                    if (List.of(names).contains(e.getName())) {
                        got.put(e.getName(), z.readAllBytes());
                    }
                }
            }
            if (got.size() != names.length) {
                throw new IOException(d.version() + " has no " + d.item() + " or " + d.text() + " core shader");
            }
        }
        Path tmp = dir.resolve(d.version() + ".part");
        deleteTree(tmp);
        new Vanilla(new String(got.get(names[0]), StandardCharsets.UTF_8),
                new String(got.get(names[1]), StandardCharsets.UTF_8),
                new String(got.get(names[2]), StandardCharsets.UTF_8),
                new String(got.get(names[3]), StandardCharsets.UTF_8)).write(tmp);
        deleteTree(dest);
        Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE);
    }

    static String sha1(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(b));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static byte[] get(HttpClient http, String url) throws IOException, InterruptedException {
        HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(3))
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw new IOException(url + " answered " + r.statusCode());
        }
        return r.body();
    }

    static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (var walk = Files.walk(p)) {
            for (Path q : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(q);
            }
        }
    }
}
