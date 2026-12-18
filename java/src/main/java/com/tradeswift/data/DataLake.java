package com.tradeswift.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/** Filesystem path manager matching Python's data.lake.DataLake. */
public final class DataLake {
    private final Path root;

    public DataLake() { this(Path.of(System.getProperty("tradeswift.data.lake.dir", "data_lake"))); }

    public DataLake(Path root) {
        this.root = root;
        try { Files.createDirectories(root); }
        catch (IOException ex) { throw new IllegalStateException("Cannot create data lake root: " + root, ex); }
    }

    public Path root() { return root; }

    public Path getPath(String category, String name) {
        Path directory = root.resolve(category);
        try { Files.createDirectories(directory); }
        catch (IOException ex) { throw new IllegalStateException("Cannot create data lake category: " + directory, ex); }
        return directory.resolve(name + ".parquet");
    }

    public void clear() {
        try {
            if (Files.exists(root)) {
                try (var paths = Files.walk(root)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                }
            }
            Files.createDirectories(root);
        } catch (IOException ex) { throw new IllegalStateException("Cannot clear data lake root: " + root, ex); }
    }

    @Override public String toString() { return "DataLake(root=" + root + ")"; }
}
