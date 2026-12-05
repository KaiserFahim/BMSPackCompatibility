/*
 * Decompiled with CFR 0.152.
 */
package bms.pack;

import bms.pack.PackOptimizer;
import bms.pack.PackSquashPipeline;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.lone.itemsadder.api.Events.ItemsAdderPackCompressedEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BMSPackCompatibility
extends JavaPlugin
implements Listener {
    private final Gson gson = new Gson();
    private Path plugins;
    private Path backup;
    private List<Path> roots;
    private Set<String> assets;
    private int changed;
    private PackSquashPipeline squash;

    public void onEnable() {
        this.plugins = this.getDataFolder().toPath().toAbsolutePath().getParent();
        this.backup = this.getDataFolder().toPath().resolve("originals");
        this.roots = List.of(this.plugins.resolve("ItemsAdder/contents"), this.plugins.resolve("ModelEngine/resource pack"), this.plugins.resolve("MythicHUD/built-pack"));
        this.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)this);
        try {
            this.backupBeforeOptimization();
            this.prepare();
            this.squash = new PackSquashPipeline(this);
        }
        catch (Exception exception) {
            this.getLogger().log(Level.SEVERE, "Pack source repair failed", exception);
        }
    }

    public void onDisable() {
        if (this.squash != null) {
            this.squash.stop();
        }
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (!commandSender.hasPermission("bms.pack.admin")) {
            commandSender.sendMessage("No permission.");
            return true;
        }
        if (this.squash == null) {
            commandSender.sendMessage("PackSquash is unavailable; check the build helper log.");
            return true;
        }
        if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("squash")) {
            this.squash.existing();
            commandSender.sendMessage("PackSquash queued. Check /bmspack status before uploading generated.zip.");
        } else {
            commandSender.sendMessage(this.squash.status());
        }
        return true;
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void player(PlayerCommandPreprocessEvent playerCommandPreprocessEvent) {
        this.beforeCommand(playerCommandPreprocessEvent.getMessage());
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void console(ServerCommandEvent serverCommandEvent) {
        this.beforeCommand(serverCommandEvent.getCommand());
    }

    private void beforeCommand(String string) {
        String string2 = string.replaceFirst("^/", "").split(" ")[0].toLowerCase(Locale.ROOT);
        if (string2.equals("iazip") || string2.equals("itemsadder:iazip")) {
            try {
                this.prepare();
            }
            catch (Exception exception) {
                this.getLogger().log(Level.SEVERE, "Pack pre-build repair failed", exception);
            }
        }
    }

    private String asset(Path path) {
        String string = path.toString().replace('\\', '/');
        int n = string.indexOf("/assets/");
        return n < 0 ? null : string.substring(n + 1);
    }

    private void save(Path path, byte[] byArray) throws IOException {
        if (Files.exists(path, new LinkOption[0]) && Arrays.equals(Files.readAllBytes(path), byArray)) {
            return;
        }
        Path path2 = this.backup.resolve(this.plugins.relativize(path.toAbsolutePath()));
        if (Files.exists(path, new LinkOption[0]) && !Files.exists(path2, new LinkOption[0])) {
            Files.createDirectories(path2.getParent(), new FileAttribute[0]);
            Files.copy(path, path2, new CopyOption[0]);
        }
        Files.createDirectories(path.getParent(), new FileAttribute[0]);
        Files.write(path, byArray, new OpenOption[0]);
        ++this.changed;
    }

    private JsonElement fix(JsonElement jsonElement) {
        if (jsonElement.isJsonObject()) {
            JsonObject jsonObject = jsonElement.getAsJsonObject();
            for (String string : new ArrayList(jsonObject.keySet())) {
                jsonObject.add(string, this.fix(jsonObject.get(string)));
            }
        } else if (jsonElement.isJsonArray()) {
            JsonArray jsonArray = jsonElement.getAsJsonArray();
            for (int i = 0; i < jsonArray.size(); ++i) {
                jsonArray.set(i, this.fix(jsonArray.get(i)));
            }
        } else if (jsonElement.isJsonPrimitive() && jsonElement.getAsJsonPrimitive().isString()) {
            String string;
            String string2 = jsonElement.getAsString();
            int n = string2.indexOf(58);
            if (n > 1 && string2.charAt(0) == '_') {
                string = string2.substring(0, n);
                String string3 = string2.substring(n + 1);
                String string4 = string.substring(1);
                for (String string5 : List.of("textures/", "models/", "items/", "sounds/", "font/")) {
                    for (String string6 : List.of(".png", ".json", ".ogg")) {
                        if (this.assets.contains("assets/" + string + "/" + string5 + string3 + string6) || !this.assets.contains("assets/" + string4 + "/" + string5 + string3 + string6)) continue;
                        return new JsonPrimitive(string4 + ":" + string3);
                    }
                }
            }
            if (string2.matches("minecraft:trims/items/(helmet|chestplate|leggings|boots)_trim_(amethyst|copper|diamond|emerald|gold|iron|lapis|netherite|quartz|redstone|resin)(_darker)?")) {
                return new JsonPrimitive(string2.replace("minecraft:", "bms_metals:"));
            }
            if (string2.startsWith("littleroom_wilderness:littleroom/woodland/") && this.assets.contains("assets/littleroom_wilderness/sounds/" + (string = string2.replace("/woodland/", "/wilderness/")).split(":", 2)[1] + ".ogg")) {
                return new JsonPrimitive(string);
            }
        }
        return jsonElement;
    }

    private void prepare() throws Exception {
        Object object;
        Object object2;
        JsonObject jsonObject;
        Object object3;
        Object object4;
        Object object5;
        Object object62;
        this.changed = 0;
        ArrayList arrayList = new ArrayList();
        this.assets = new HashSet<String>();
        for (Path object82 : this.roots) {
            if (!Files.isDirectory(object82, new LinkOption[0])) continue;
            Stream<Path> stream = Files.walk(object82, new FileVisitOption[0]);
            try {
                stream.filter(path -> Files.isRegularFile(path, new LinkOption[0])).forEach(path -> {
                    arrayList.add(path);
                    String string = this.asset((Path)path);
                    if (string != null) {
                        this.assets.add(string);
                    }
                });
            }
            finally {
                if (stream == null) continue;
                stream.close();
            }
        }
        this.addVanillaAssets();
        Path path2 = this.plugins.resolve("ItemsAdder/contents/bms_metals/resourcepack/assets/bms_metals/textures/trims/items");
        for (String string : List.of("helmet", "chestplate", "leggings", "boots")) {
            object62 = List.of("amethyst", "copper", "diamond", "emerald", "gold", "iron", "lapis", "netherite", "quartz", "redstone", "resin", "netherite_darker", "iron_darker", "gold_darker", "copper_darker", "diamond_darker").iterator();
            while (object62.hasNext()) {
                object5 = (String)object62.next();
                object4 = string + "_trim_" + (String)object5 + ".png";
                object3 = this.getResource("trims/items/" + (String)object4);
                try {
                    if (object3 == null) continue;
                    this.save(path2.resolve((String)object4), ((InputStream)object3).readAllBytes());
                }
                finally {
                    if (object3 == null) continue;
                    ((InputStream)object3).close();
                }
            }
        }
        try (InputStream inputStream = this.getResource("spear_parent.json");){
            jsonObject = JsonParser.parseString((String)new String(inputStream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (Object object62 : arrayList) {
            object5 = object62.getFileName().toString();
            if (!((String)object5).endsWith(".json") && !((String)object5).endsWith(".png.mcmeta")) continue;
            try {
                object4 = JsonParser.parseString((String)Files.readString((Path)object62));
            }
            catch (Exception exception) {
                this.getLogger().warning("Cannot parse " + String.valueOf(object62) + ": " + exception.getMessage());
                continue;
            }
            object3 = this.gson.toJson(object4);
            object4 = this.fix((JsonElement)object4);
            if (object4.isJsonObject()) {
                object2 = object4.getAsJsonObject();
                if (object2.has("parent") && object2.get("parent").getAsString().equals("minecraft:item/spear_in_hand")) {
                    for (Map.Entry entry : jsonObject.entrySet()) {
                        if (object2.has((String)entry.getKey()) && !((String)entry.getKey()).equals("parent")) continue;
                        object2.add((String)entry.getKey(), ((JsonElement)entry.getValue()).deepCopy());
                    }
                }
                if (((String)object5).endsWith(".png.mcmeta") && object2.has("animation")) {
                    Path path3;
                    BufferedImage bufferedImage;
                    double d;
                    object = object2.getAsJsonObject("animation");
                    if (object.has("frametime") && ((d = object.get("frametime").getAsDouble()) != Math.rint(d) || d < 1.0)) {
                        object.addProperty("frametime", (Number)Math.max(1, (int)Math.round(d)));
                    }
                    if (object.has("frames") && (bufferedImage = ImageIO.read((path3 = object62.resolveSibling(((String)object5).substring(0, ((String)object5).length() - 7))).toFile())) != null) {
                        int n;
                        int n2 = object.has("width") ? object.get("width").getAsInt() : (n = object.has("height") ? bufferedImage.getWidth() : Math.min(bufferedImage.getWidth(), bufferedImage.getHeight()));
                        int n3 = object.has("height") ? object.get("height").getAsInt() : (object.has("width") ? bufferedImage.getHeight() : Math.min(bufferedImage.getWidth(), bufferedImage.getHeight()));
                        int n4 = bufferedImage.getWidth() / n * (bufferedImage.getHeight() / n3);
                        JsonArray jsonArray = object.getAsJsonArray("frames");
                        JsonArray jsonArray2 = new JsonArray();
                        for (JsonElement jsonElement : jsonArray) {
                            int n5 = jsonElement.isJsonObject() ? jsonElement.getAsJsonObject().get("index").getAsInt() : jsonElement.getAsInt();
                            if (n5 < 0 || n5 >= n4) continue;
                            if (jsonElement.isJsonObject() && jsonElement.getAsJsonObject().has("time")) {
                                JsonObject jsonObject2 = jsonElement.getAsJsonObject();
                                jsonObject2.addProperty("time", (Number)Math.max(1, (int)Math.round(jsonObject2.get("time").getAsDouble())));
                            }
                            jsonArray2.add(jsonElement);
                        }
                        if (jsonArray2.size() > 0) {
                            object.add("frames", (JsonElement)jsonArray2);
                        } else {
                            object.remove("frames");
                        }
                    }
                }
            }
            if (((String)(object2 = this.gson.toJson(object4))).equals(object3)) continue;
            this.save((Path)object62, ((String)object2).getBytes(StandardCharsets.UTF_8));
        }
        Path path4 = this.plugins.resolve("ModelEngine/resource pack/assets/minecraft/items/leather_horse_armor.json");
        if (Files.exists(path4, new LinkOption[0]) && this.isRange((object62 = JsonParser.parseString((String)Files.readString(path4)).getAsJsonObject()).getAsJsonObject("model"))) {
            this.save(this.getDataFolder().toPath().resolve("modelengine-leather-horse-armor.json"), this.gson.toJson((JsonElement)object62).getBytes(StandardCharsets.UTF_8));
            object5 = this.backup.resolve(this.plugins.relativize(path4));
            if (!Files.exists((Path)object5, new LinkOption[0])) {
                Files.createDirectories(object5.getParent(), new FileAttribute[0]);
                Files.copy(path4, (Path)object5, new CopyOption[0]);
            }
            Files.move(path4, path4.resolveSibling("leather_horse_armor.json.bms-merged"), StandardCopyOption.REPLACE_EXISTING);
        }
        if (Files.exists((Path)(object62 = this.plugins.resolve("ModelEngine/resource pack/assets/minecraft/models/item/leather_horse_armor.json")), new LinkOption[0])) {
            this.save(this.getDataFolder().toPath().resolve("modelengine-leather-horse-armor-legacy.json"), Files.readAllBytes((Path)object62));
            object5 = this.backup.resolve(this.plugins.relativize((Path)object62));
            if (!Files.exists((Path)object5, new LinkOption[0])) {
                Files.createDirectories(object5.getParent(), new FileAttribute[0]);
                Files.copy((Path)object62, (Path)object5, new CopyOption[0]);
            }
            Files.move((Path)object62, object62.resolveSibling("leather_horse_armor.json.bms-merged"), StandardCopyOption.REPLACE_EXISTING);
        }
        if (Files.isRegularFile((Path)(object5 = this.plugins.resolve("MythicHUD/built-pack/pack.mcmeta")), new LinkOption[0]) && (object4 = JsonParser.parseString((String)Files.readString((Path)object5)).getAsJsonObject()).has("overlays") && object4.getAsJsonObject("overlays").has("entries")) {
            object3 = object4.getAsJsonObject("overlays").getAsJsonArray("entries");
            object2 = new LinkedHashMap();
            object = object3.iterator();
            while (object.hasNext()) {
                JsonElement jsonElement = (JsonElement)object.next();
                object2.put(jsonElement.getAsJsonObject().get("directory").getAsString(), jsonElement);
            }
            if (object2.size() < object3.size()) {
                object = new JsonArray();
                object2.values().forEach(arg_0 -> ((JsonArray)object).add(arg_0));
                object4.getAsJsonObject("overlays").add("entries", (JsonElement)object);
                this.save((Path)object5, this.gson.toJson(object4).getBytes(StandardCharsets.UTF_8));
            }
        }
        this.getLogger().info("Pack sources prepared; repaired files=" + this.changed);
    }

    private boolean isRange(JsonObject jsonObject) {
        return !(jsonObject == null || !jsonObject.has("type") || !jsonObject.get("type").getAsString().endsWith("range_dispatch") || !jsonObject.has("property") || !jsonObject.get("property").getAsString().endsWith("custom_model_data") || jsonObject.has("index") && jsonObject.get("index").getAsInt() != 0 || jsonObject.has("scale") && jsonObject.get("scale").getAsDouble() != 1.0);
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void pack(ItemsAdderPackCompressedEvent itemsAdderPackCompressedEvent) {
        try {
            Path path = this.getDataFolder().toPath().resolve("modelengine-leather-horse-armor.json");
            if (!Files.exists(path, new LinkOption[0])) {
                throw new IOException("Missing saved ModelEngine dispatch");
            }
            JsonObject jsonObject = JsonParser.parseString((String)Files.readString(path)).getAsJsonObject().getAsJsonObject("model");
            int n = 0;
            int n2 = 0;
            Map map = itemsAdderPackCompressedEvent.getEntries();
            this.assets = new HashSet<String>();
            for (Object k : map.keySet()) {
                this.assets.add(k.toString());
            }
            this.addVanillaAssets();
            for (Object k : new ArrayList(map.keySet())) {
                Object object;
                Path path2;
                Object object2;
                JsonElement jsonElement;
                ItemsAdderPackCompressedEvent.PackEntry packEntry;
                String string = k.toString();
                if (!string.endsWith("assets/minecraft/items/leather_horse_armor.json") && !string.endsWith("assets/minecraft/models/item/leather_horse_armor.json") || (packEntry = itemsAdderPackCompressedEvent.getEntry(string)) == null || packEntry.isRemoved()) continue;
                try {
                    jsonElement = JsonParser.parseString((String)packEntry.getText());
                }
                catch (Exception exception) {
                    continue;
                }
                String string2 = this.gson.toJson(jsonElement);
                if (string.endsWith("assets/minecraft/models/item/leather_horse_armor.json")) {
                    object2 = jsonElement.getAsJsonObject();
                    path2 = this.getDataFolder().toPath().resolve("modelengine-leather-horse-armor-legacy.json");
                    if (Files.exists(path2, new LinkOption[0])) {
                        object = JsonParser.parseString((String)Files.readString(path2)).getAsJsonObject();
                        TreeMap<Double, JsonObject> treeMap = new TreeMap<Double, JsonObject>();
                        for (JsonObject jsonObject2 : List.of(object, object2)) {
                            if (!jsonObject2.has("overrides")) continue;
                            for (Object object32 : jsonObject2.getAsJsonArray("overrides")) {
                                JsonObject jsonObject4 = object32.getAsJsonObject();
                                if (!jsonObject4.has("predicate") || !jsonObject4.getAsJsonObject("predicate").has("custom_model_data")) continue;
                                treeMap.put(jsonObject4.getAsJsonObject("predicate").get("custom_model_data").getAsDouble(), jsonObject4.deepCopy());
                            }
                        }
                        JsonArray jsonArray = new JsonArray();
                        treeMap.values().forEach(arg_0 -> ((JsonArray)jsonArray).add(arg_0));
                        object2.add("overrides", (JsonElement)jsonArray);
                        ++n;
                    }
                }
                if (string.endsWith("assets/minecraft/items/leather_horse_armor.json")) {
                    Object object42;
                    Object object32;
                    object2 = jsonElement.getAsJsonObject();
                    path2 = object2.getAsJsonObject("model");
                    if (!this.isRange((JsonObject)path2)) {
                        throw new IOException("Unexpected IA leather horse armor dispatch: " + string);
                    }
                    object = new TreeMap();
                    double d = -1.0;
                    for (Object object42 : jsonObject.getAsJsonArray("entries")) {
                        object32 = object42.getAsJsonObject();
                        double d2 = object32.get("threshold").getAsDouble();
                        d = Math.max(d, d2);
                        ((TreeMap)object).put(d2, object32.deepCopy());
                    }
                    JsonObject jsonObject3 = new JsonObject();
                    jsonObject3.addProperty("threshold", (Number)(d + 1.0));
                    jsonObject3.add("model", jsonObject.get("fallback").deepCopy());
                    ((TreeMap)object).put(d + 1.0, jsonObject3);
                    for (Object object32 : path2.getAsJsonArray("entries")) {
                        JsonObject jsonObject4 = object32.getAsJsonObject();
                        ((TreeMap)object).put(jsonObject4.get("threshold").getAsDouble(), jsonObject4.deepCopy());
                    }
                    object42 = new JsonArray();
                    object32 = ((TreeMap)object).values().iterator();
                    while (object32.hasNext()) {
                        JsonObject jsonObject5 = (JsonObject)object32.next();
                        object42.add((JsonElement)jsonObject5);
                    }
                    path2.add("entries", (JsonElement)object42);
                    ++n;
                }
                if (((String)(object2 = this.gson.toJson(jsonElement))).equals(string2)) continue;
                itemsAdderPackCompressedEvent.setTextEntry(string, (String)object2);
                ++n2;
            }
            this.getLogger().info("Pack compatibility applied: merged " + n + " item dispatches; corrected " + n2 + " JSON entries");
            if (!Files.exists(this.getDataFolder().toPath().resolve("backups/BMS_pack_sources_before_optimization_20261104.zip"), new LinkOption[0])) {
                throw new IOException("Optimization blocked: required source backup is missing");
            }
            PackOptimizer.optimize(itemsAdderPackCompressedEvent, this.getLogger());
            if (this.squash != null) {
                this.squash.arm();
            }
        }
        catch (Exception exception) {
            this.getLogger().log(Level.SEVERE, "Pack compatibility FAILED", exception);
        }
    }

    private void addVanillaAssets() throws IOException {
        try (InputStream inputStream = this.getResource("vanilla-index.txt");){
            this.assets.addAll(new String(inputStream.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        }
    }

    private void backupBeforeOptimization() throws IOException {
        Path path2 = this.getDataFolder().toPath().resolve("backups/BMS_pack_sources_before_optimization_20261104.zip").toAbsolutePath();
        if (Files.isRegularFile(path2, new LinkOption[0]) && Files.size(path2) > 0L) {
            this.getLogger().info("Pre-optimization source backup already exists: " + String.valueOf(path2));
            return;
        }
        Files.createDirectories(path2.getParent(), new FileAttribute[0]);
        Path path3 = path2.resolveSibling(String.valueOf(path2.getFileName()) + ".partial");
        long l = 0L;
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(Files.newOutputStream(path3, new OpenOption[0]));){
            zipOutputStream.setLevel(6);
            for (String string : List.of("ItemsAdder", "ModelEngine", "MythicHUD", "BMSPackCompatibility")) {
                Path path4 = this.plugins.resolve(string);
                if (!Files.isDirectory(path4, new LinkOption[0])) continue;
                Stream<Path> stream = Files.walk(path4, new FileVisitOption[0]);
                try {
                    for (Path path5 : stream.filter(path -> Files.isRegularFile(path, new LinkOption[0])).sorted().toList()) {
                        String string2 = this.plugins.relativize(path5.toAbsolutePath()).toString().replace('\\', '/');
                        if (string2.startsWith("ItemsAdder/storage/cache/") || string2.startsWith("BMSPackCompatibility/backups/")) continue;
                        ZipEntry zipEntry = new ZipEntry("plugins/" + string2);
                        zipEntry.setTime(Files.getLastModifiedTime(path5, new LinkOption[0]).toMillis());
                        zipOutputStream.putNextEntry(zipEntry);
                        Files.copy(path5, zipOutputStream);
                        zipOutputStream.closeEntry();
                        ++l;
                    }
                }
                finally {
                    if (stream == null) continue;
                    stream.close();
                }
            }
        }
        catch (Exception exception) {
            Files.deleteIfExists(path3);
            throw exception;
        }
        Files.move(path3, path2, StandardCopyOption.REPLACE_EXISTING);
        this.getLogger().info("Pre-optimization source backup complete: " + String.valueOf(path2) + "; files=" + l + "; bytes=" + Files.size(path2));
    }
}

