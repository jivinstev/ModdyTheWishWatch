package com.moddingfromamod.modfacts;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The files of one mod jar, by path: all {@link JarFacts} needs, so it can be fed a real jar or a test fixture. */
public interface JarView {

    /** Every entry's path, '/'-separated, no leading slash. */
    List<String> paths();

    /** An entry's bytes, or null when absent or unreadable. */
    byte[] read(String path);

    /** Files larger than this are skipped: a mod's data and lang files are small; a texture or a model never is read. */
    int MAX_ENTRY = 4 << 20;

    /** A zip on disk. Reads lazily; close it when done. */
    static Zip of(Path jar) throws IOException {
        return new Zip(new ZipFile(jar.toFile()));
    }

    /** A jar on disk read through {@link ZipFile}. */
    final class Zip implements JarView, AutoCloseable {
        private final ZipFile zip;
        private final List<String> paths;

        Zip(ZipFile zip) {
            this.zip = zip;
            List<String> p = new ArrayList<>();
            for (ZipEntry e : Collections.list(zip.entries())) {
                if (!e.isDirectory()) {
                    p.add(e.getName());
                }
            }
            this.paths = List.copyOf(p);
        }

        @Override
        public List<String> paths() {
            return paths;
        }

        @Override
        public byte[] read(String path) {
            ZipEntry e = zip.getEntry(path);
            if (e == null || e.getSize() > MAX_ENTRY) {
                return null;
            }
            try (InputStream in = zip.getInputStream(e)) {
                return in.readNBytes(MAX_ENTRY);
            } catch (IOException ex) {
                return null;
            }
        }

        @Override
        public void close() throws IOException {
            zip.close();
        }
    }
}
