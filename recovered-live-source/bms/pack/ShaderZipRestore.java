/*
 * Decompiled with CFR 0.152.
 */
package bms.pack;

import com.google.gson.JsonParser;
import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class ShaderZipRestore {
    ShaderZipRestore() {
    }

    static void restore(Path path, Map<String, String> map) throws Exception {
        if (map.isEmpty()) {
            return;
        }
        try (FileSystem fileSystem = FileSystems.newFileSystem(path, Map.of("encoding", "UTF-8"));){
            for (Map.Entry<String, String> entry : map.entrySet()) {
                Path path2 = fileSystem.getPath("/" + entry.getKey(), new String[0]);
                Path path3 = fileSystem.getPath("/" + entry.getValue(), new String[0]);
                Files.createDirectories(path3.getParent(), new FileAttribute[0]);
                Files.move(path2, path3, new CopyOption[0]);
            }
        }
    }

    static int restoreExactJson(Path path, Path path2) throws Exception {
        LinkedHashMap<String, byte[]> linkedHashMap = new LinkedHashMap<String, byte[]>();
        try (Closeable closeable = new ZipFile(path.toFile());
             ZipFile zipFile = new ZipFile(path2.toFile());){
            for (ZipEntry zipEntry : Collections.list(((ZipFile)closeable).entries())) {
                ZipEntry zipEntry2;
                if (zipEntry.isDirectory() || !zipEntry.getName().endsWith(".json") && !zipEntry.getName().endsWith(".mcmeta") || (zipEntry2 = zipFile.getEntry(zipEntry.getName())) == null) continue;
                byte[] byArray = ((ZipFile)closeable).getInputStream(zipEntry).readAllBytes();
                byte[] byArray2 = zipFile.getInputStream(zipEntry2).readAllBytes();
                if (JsonParser.parseString((String)new String(byArray, StandardCharsets.UTF_8)).equals(JsonParser.parseString((String)new String(byArray2, StandardCharsets.UTF_8)))) continue;
                linkedHashMap.put(zipEntry.getName(), byArray);
            }
        }
        if (!linkedHashMap.isEmpty()) {
            closeable = FileSystems.newFileSystem(path2, Map.of("encoding", "UTF-8"));
            try {
                for (Map.Entry entry : linkedHashMap.entrySet()) {
                    Files.write(((FileSystem)closeable).getPath("/" + (String)entry.getKey(), new String[0]), (byte[])entry.getValue(), new OpenOption[0]);
                }
            }
            finally {
                if (closeable != null) {
                    ((FileSystem)closeable).close();
                }
            }
        }
        return linkedHashMap.size();
    }

    public static void main(String[] stringArray) throws Exception {
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<String, String>();
        try (ZipFile zipFile = new ZipFile(stringArray[0]);){
            for (ZipEntry zipEntry : Collections.list(zipFile.entries())) {
                if (!zipEntry.getName().endsWith(".bms_passthrough")) continue;
                linkedHashMap.put(zipEntry.getName(), zipEntry.getName().substring(0, zipEntry.getName().length() - ".bms_passthrough".length()));
            }
        }
        ShaderZipRestore.restore(Path.of(stringArray[0], new String[0]), linkedHashMap);
        if (stringArray.length > 1) {
            System.out.println("Exact JSON files restored: " + ShaderZipRestore.restoreExactJson(Path.of(stringArray[1], new String[0]), Path.of(stringArray[0], new String[0])));
        }
    }
}

