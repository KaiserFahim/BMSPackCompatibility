/*
 * Decompiled with CFR 0.152.
 */
package bms.pack;

import bms.pack.RawPng;
import bms.pack.ShaderZipRestore;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

final class PackSquashPipeline {
    private final JavaPlugin plugin;
    private final Path base;
    private final Path binary;
    private final Path generated;
    private final AtomicInteger generation = new AtomicInteger();
    private final Object lock = new Object();
    private volatile String status = "idle";
    private volatile Process process;

    PackSquashPipeline(JavaPlugin javaPlugin) throws IOException {
        this.plugin = javaPlugin;
        this.base = javaPlugin.getDataFolder().toPath().resolve("packsquash").toAbsolutePath();
        Files.createDirectories(this.base, new FileAttribute[0]);
        this.binary = javaPlugin.getDataFolder().toPath().resolve("bin/packsquash").toAbsolutePath();
        this.generated = javaPlugin.getDataFolder().toPath().toAbsolutePath().getParent().resolve("ItemsAdder/output/generated.zip");
        if (Files.isRegularFile(this.binary, new LinkOption[0]) && !this.binary.toFile().setExecutable(true, true)) {
            this.plugin.getLogger().warning("Could not set executable permission on PackSquash");
        }
    }

    String status() {
        return this.status;
    }

    void stop() {
        this.generation.incrementAndGet();
        Process process = this.process;
        if (process != null) {
            process.destroyForcibly();
        }
    }

    void arm() {
        int n = this.generation.incrementAndGet();
        long l = this.mtime(this.generated);
        this.status = "waiting for ItemsAdder ZIP";
        this.plugin.getServer().getScheduler().runTaskAsynchronously((Plugin)this.plugin, () -> {
            try {
                long l2 = System.nanoTime() + TimeUnit.MINUTES.toNanos(4L);
                long l3 = -1L;
                int n2 = 0;
                while (this.plugin.isEnabled() && n == this.generation.get() && System.nanoTime() < l2) {
                    if (Files.isRegularFile(this.generated, new LinkOption[0]) && this.mtime(this.generated) != l) {
                        long l4 = Files.size(this.generated);
                        n2 = l4 > 0L && l4 == l3 ? ++n2 : 0;
                        l3 = l4;
                        if (n2 >= 2) {
                            ZipFile zipFile = new ZipFile(this.generated.toFile());
                            zipFile.close();
                            this.process(n);
                            return;
                        }
                    }
                    Thread.sleep(1000L);
                }
                if (n == this.generation.get()) {
                    this.status = "ItemsAdder build did not complete; existing ZIP retained";
                    this.plugin.getLogger().warning(this.status);
                }
            }
            catch (Exception exception) {
                this.fail(exception);
            }
        });
    }

    void existing() {
        int n = this.generation.incrementAndGet();
        this.status = "PackSquash queued";
        this.plugin.getServer().getScheduler().runTaskAsynchronously((Plugin)this.plugin, () -> {
            try {
                this.process(n);
            }
            catch (Exception exception) {
                this.fail(exception);
            }
        });
    }

    private void fail(Exception exception) {
        this.status = "PackSquash failed; ItemsAdder ZIP retained: " + exception.getMessage();
        this.plugin.getLogger().log(Level.WARNING, this.status, exception);
    }

    private long mtime(Path path) {
        try {
            return Files.getLastModifiedTime(path, new LinkOption[0]).toMillis();
        }
        catch (IOException iOException) {
            return -1L;
        }
    }

    private byte[] digest(Path path) throws Exception {
        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
        try (InputStream inputStream = Files.newInputStream(path, new OpenOption[0]);){
            int n;
            byte[] byArray = new byte[131072];
            while ((n = inputStream.read(byArray)) != -1) {
                messageDigest.update(byArray, 0, n);
            }
        }
        return messageDigest.digest();
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void process(int n) throws Exception {
        Object object = this.lock;
        synchronized (object) {
            Object object2;
            Object object3;
            if (n != this.generation.get() || !this.plugin.isEnabled()) {
                return;
            }
            if (!Files.isExecutable(this.binary)) {
                throw new IOException("PackSquash executable is missing: " + String.valueOf(this.binary));
            }
            if (!Files.isRegularFile(this.base.resolve("packsquash.toml"), new LinkOption[0])) {
                throw new IOException("PackSquash options file is missing");
            }
            this.status = "PackSquash optimizing";
            long l = System.nanoTime();
            this.plugin.getLogger().info("PackSquash starting (lossless, two threads). Wait for PackSquash DONE before uploading generated.zip.");
            Path path2 = this.base.resolve("generated-before-packsquash.zip");
            Files.copy(this.generated, path2, StandardCopyOption.REPLACE_EXISTING);
            byte[] byArray = this.digest(path2);
            long l2 = Files.size(path2);
            Path path3 = this.base.resolve("input");
            Files.createDirectories(path3, new FileAttribute[0]);
            HashSet<ArrayList<String>> hashSet = new HashSet<ArrayList<String>>();
            LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<String, String>();
            try (Object object5 = new ZipFile(path2.toFile());){
                for (ZipEntry object42 : Collections.list(((ZipFile)object5).entries())) {
                    if (object42.isDirectory()) continue;
                    object3 = object42.getName();
                    if (((String)object3).endsWith(".vsh") || ((String)object3).endsWith(".fsh") || ((String)object3).endsWith(".glsl")) {
                        object2 = (String)object3 + ".bms_passthrough";
                        if (((ZipFile)object5).getEntry((String)object2) != null) {
                            throw new IOException("Shader pass-through name collision: " + (String)object3);
                        }
                        linkedHashMap.put((String)object2, (String)object3);
                        object3 = object2;
                    }
                    if (!(object2 = path3.resolve((String)object3).normalize()).startsWith(path3)) {
                        throw new IOException("Unsafe resource path: " + object42.getName());
                    }
                    hashSet.add((ArrayList<String>)object2);
                    Files.createDirectories(object2.getParent(), new FileAttribute[0]);
                    byte[] byArray2 = ((ZipFile)object5).getInputStream(object42).readAllBytes();
                    if (Files.exists((Path)object2, new LinkOption[0]) && Arrays.equals(Files.readAllBytes((Path)object2), byArray2)) continue;
                    Files.write((Path)object2, byArray2, new OpenOption[0]);
                }
            }
            object5 = Files.walk(path3, new FileVisitOption[0]);
            try {
                for (Path path4 : object5.filter(path -> Files.isRegularFile(path, new LinkOption[0])).toList()) {
                    if (hashSet.contains(path4)) continue;
                    Files.delete(path4);
                }
            }
            finally {
                if (object5 != null) {
                    object5.close();
                }
            }
            object5 = this.base.resolve("squashed.zip");
            Path path4 = this.base.resolve("cache-signature.txt");
            String string = HexFormat.of().formatHex(this.digest(this.binary)) + HexFormat.of().formatHex(this.digest(this.base.resolve("packsquash.toml")));
            if (!Files.exists(path4, new LinkOption[0]) || !Files.readString(path4).equals(string)) {
                Files.deleteIfExists((Path)object5);
            }
            object3 = this.base.resolve("packsquash-last.log");
            object2 = new ArrayList<String>();
            if (Files.isExecutable(Path.of("/usr/bin/nice", new String[0]))) {
                object2.addAll(List.of("/usr/bin/nice", "-n", "10"));
            }
            object2.add(this.binary.toString());
            object2.add(this.base.resolve("packsquash.toml").toString());
            this.process = new ProcessBuilder((List<String>)object2).directory(this.base.toFile()).redirectErrorStream(true).redirectOutput(object3.toFile()).start();
            boolean bl = this.process.waitFor(15L, TimeUnit.MINUTES);
            if (!bl) {
                this.process.destroyForcibly();
                throw new IOException("PackSquash exceeded its processing timeout");
            }
            int n2 = this.process.exitValue();
            this.process = null;
            if (n2 != 0) {
                Files.deleteIfExists(path4);
                throw new IOException("PackSquash exit " + n2 + "; see " + String.valueOf(object3));
            }
            Files.writeString(path4, (CharSequence)string, new OpenOption[0]);
            Path path5 = this.base.resolve("squashed-validated.zip");
            Files.copy((Path)object5, path5, StandardCopyOption.REPLACE_EXISTING);
            ShaderZipRestore.restore(path5, linkedHashMap);
            int n3 = ShaderZipRestore.restoreExactJson(path2, path5);
            if (n3 > 0) {
                this.plugin.getLogger().info("Preserved exact source JSON values for " + n3 + " files after PackSquash numeric formatting");
            }
            PackSquashPipeline.validate(path2, path5);
            if (n != this.generation.get() || !Arrays.equals(byArray, this.digest(this.generated))) {
                this.status = "newer ItemsAdder build detected; old PackSquash result discarded";
                this.plugin.getLogger().warning(this.status);
                return;
            }
            Path path6 = this.generated.resolveSibling("generated-packsquash-ready.zip");
            Files.copy(path5, path6, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(path6, this.generated, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move(path6, this.generated, StandardCopyOption.REPLACE_EXISTING);
            }
            long l3 = Files.size(this.generated);
            long l4 = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - l);
            this.status = "DONE: generated.zip ready; " + l2 + " -> " + l3 + " bytes; " + l4 + " seconds";
            this.plugin.getLogger().info("PackSquash " + this.status);
        }
    }

    static void validate(Path path, Path path2) throws Exception {
        try (ZipFile zipFile = new ZipFile(path.toFile());
             ZipFile zipFile2 = new ZipFile(path2.toFile());){
            HashSet<String> hashSet = new HashSet<String>();
            HashSet<String> hashSet2 = new HashSet<String>();
            for (ZipEntry object : Collections.list(zipFile.entries())) {
                if (object.isDirectory()) continue;
                hashSet.add(object.getName());
            }
            for (ZipEntry zipEntry : Collections.list(zipFile2.entries())) {
                if (zipEntry.isDirectory()) continue;
                hashSet2.add(zipEntry.getName());
            }
            if (!hashSet.equals(hashSet2)) {
                throw new IOException("PackSquash changed resource coverage; missing=" + String.valueOf(PackSquashPipeline.difference(hashSet, hashSet2)) + ", added=" + String.valueOf(PackSquashPipeline.difference(hashSet2, hashSet)));
            }
            for (String string : hashSet) {
                ZipEntry zipEntry = zipFile.getEntry(string);
                ZipEntry zipEntry2 = zipFile2.getEntry(string);
                byte[] byArray = zipFile.getInputStream(zipEntry).readAllBytes();
                byte[] byArray2 = zipFile2.getInputStream(zipEntry2).readAllBytes();
                CRC32 cRC32 = new CRC32();
                cRC32.update(byArray2);
                if (cRC32.getValue() != zipEntry2.getCrc()) {
                    throw new IOException("ZIP CRC failed: " + string);
                }
                if (string.endsWith(".png")) {
                    BufferedImage bufferedImage = ImageIO.read(new ByteArrayInputStream(byArray));
                    BufferedImage bufferedImage2 = ImageIO.read(new ByteArrayInputStream(byArray2));
                    if (bufferedImage == null || bufferedImage2 == null || bufferedImage.getWidth() != bufferedImage2.getWidth() || bufferedImage.getHeight() != bufferedImage2.getHeight()) {
                        throw new IOException("PNG dimensions changed: " + string);
                    }
                    for (int i = 0; i < bufferedImage.getHeight(); ++i) {
                        if (Arrays.equals(RawPng.row(bufferedImage, i), RawPng.row(bufferedImage2, i))) continue;
                        throw new IOException("PNG pixels changed: " + string);
                    }
                    continue;
                }
                if (string.endsWith(".json") || string.endsWith(".mcmeta")) {
                    if (JsonParser.parseString((String)new String(byArray, StandardCharsets.UTF_8)).equals(JsonParser.parseString((String)new String(byArray2, StandardCharsets.UTF_8)))) continue;
                    throw new IOException("JSON meaning changed: " + string);
                }
                if (Arrays.equals(byArray, byArray2)) continue;
                throw new IOException("Preserved resource changed: " + string);
            }
        }
    }

    private static Set<String> difference(Set<String> set, Set<String> set2) {
        HashSet<String> hashSet = new HashSet<String>(set);
        hashSet.removeAll(set2);
        return hashSet;
    }
}

