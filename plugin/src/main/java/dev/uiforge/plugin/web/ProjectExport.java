package dev.uiforge.plugin.web;

import dev.uiforge.core.Brand;
import dev.uiforge.core.pack.BuiltPack;
import dev.uiforge.core.pack.DeterministicZip;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/** "Download project": the YAML tree, images, the built pack and a README in one deterministic zip. */
public final class ProjectExport {

    private ProjectExport() {
    }

    public static byte[] build(Path dataDir, Optional<BuiltPack> pack) throws IOException {
        DeterministicZip zip = new DeterministicZip();
        for (String file : new String[] {"config.yml", "images.yml", "cursor.yml", "glyphs.lock.yml"}) {
            Path p = dataDir.resolve(file);
            if (Files.isRegularFile(p)) {
                zip.add(file, Files.readAllBytes(p));
            }
        }
        for (String dir : new String[] {"screens", "huds", "lang", "images"}) {
            Path d = dataDir.resolve(dir);
            if (!Files.isDirectory(d)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(d)) {
                for (Path f : files.filter(Files::isRegularFile).toList()) {
                    String rel = dataDir.relativize(f).toString().replace('\\', '/');
                    if (rel.contains("/.")) {
                        continue; // backups, autosaves
                    }
                    zip.add(rel, Files.readAllBytes(f));
                }
            }
        }
        pack.ifPresent(p -> zip.add("pack/" + Brand.ID + "-" + p.sha1().substring(0, 12) + ".zip", p.zip()));
        zip.add("README.md", """
                # %s project export

                Contents:
                - `config.yml`, `images.yml`, `cursor.yml`, `glyphs.lock.yml`: server configuration and the glyph lock
                - `screens/`, `huds/`, `lang/`: the YAML documents
                - `images/`: textures
                - `pack/`: the resource pack built from this project (SHA-1 in the file name), when one was built

                To install on a server: copy everything except `pack/` into `plugins/%s/` and run `/%s reload`.
                Keep `glyphs.lock.yml` with the project: it keeps existing code points stable.
                """.formatted(Brand.NAME, Brand.NAME, Brand.ID));
        return zip.toBytes();
    }
}
