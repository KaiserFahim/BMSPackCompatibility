/*
 * Decompiled with CFR 0.152.
 */
package bms.pack;

import bms.pack.RawPng;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lone.itemsadder.api.Events.ItemsAdderPackCompressedEvent;
import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import javax.imageio.ImageIO;

final class PackOptimizer {
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    private final Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
    private final Map<String, JsonElement> objects = new LinkedHashMap<String, JsonElement>();
    private final Map<String, BufferedImage> images = new HashMap<String, BufferedImage>();
    private final Set<String> oldFonts = new HashSet<String>();
    private String properties;
    private int removedModels;
    private int sheets;
    private int providersBefore;
    private int providersAfter;
    private int glyphs;
    private int removedFonts;

    PackOptimizer() {
    }

    static void optimize(ItemsAdderPackCompressedEvent itemsAdderPackCompressedEvent, Logger logger) throws Exception {
        new PackOptimizer().run(itemsAdderPackCompressedEvent, logger);
    }

    private void run(ItemsAdderPackCompressedEvent itemsAdderPackCompressedEvent, Logger logger) throws Exception {
        Object object;
        Object object222;
        Map map = itemsAdderPackCompressedEvent.getEntries();
        StringBuilder stringBuilder = new StringBuilder();
        long l = 0L;
        for (Object object222 : new ArrayList(map.keySet())) {
            String string3 = object222.toString();
            ItemsAdderPackCompressedEvent.PackEntry object3 = itemsAdderPackCompressedEvent.getEntry(string3);
            if (object3 == null || object3.isRemoved()) continue;
            object = object3.getBytes();
            this.files.put(string3, (byte[])object);
            l += (long)((byte[])object).length;
            if (string3.endsWith(".json")) {
                try {
                    this.objects.put(string3, JsonParser.parseString((String)new String((byte[])object, StandardCharsets.UTF_8)));
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
            if (!string3.endsWith(".properties")) continue;
            stringBuilder.append(new String((byte[])object, StandardCharsets.UTF_8)).append('\n');
        }
        int n = this.files.size();
        this.properties = stringBuilder.toString();
        this.deduplicateModels();
        this.batchFonts();
        object222 = new HashSet();
        for (JsonElement jsonElement : this.objects.values()) {
            this.collectStrings(jsonElement, (Set<String>)object222);
        }
        for (String string3 : this.oldFonts) {
            if (string3.startsWith("assets/minecraft/") || this.files.containsKey(string3 + ".mcmeta")) continue;
            object = string3.split("/")[1];
            String string4 = string3.split("/textures/", 2)[1];
            String string5 = (String)object + ":" + string4;
            boolean bl = false;
            for (String string6 : List.of(string5, string5.substring(0, string5.length() - 4), string4, string4.substring(0, string4.length() - 4))) {
                if (!object222.contains(string6)) continue;
                bl = true;
            }
            if (bl || this.properties.contains(string5) || this.properties.contains(string4)) continue;
            String string7 = string3.substring(0, string3.length() - 4) + "_";
            if (this.files.keySet().stream().anyMatch(string2 -> string2.startsWith(string7))) continue;
            this.files.remove(string3);
            ++this.removedFonts;
        }
        this.files.keySet().removeIf(string -> string.endsWith(".bms-merged"));
        for (Map.Entry entry : this.objects.entrySet()) {
            this.files.put((String)entry.getKey(), this.gson.toJson((JsonElement)entry.getValue()).getBytes(StandardCharsets.UTF_8));
        }
        for (Object object2 : new ArrayList(map.keySet())) {
            if (this.files.containsKey(object2.toString())) continue;
            itemsAdderPackCompressedEvent.removeEntry(object2.toString());
        }
        for (Map.Entry entry : this.files.entrySet()) {
            object = itemsAdderPackCompressedEvent.getEntry((String)entry.getKey());
            if (object != null && !object.isRemoved() && Arrays.equals(object.getBytes(), (byte[])entry.getValue())) continue;
            itemsAdderPackCompressedEvent.setEntry((String)entry.getKey(), (byte[])entry.getValue());
        }
        long l2 = this.files.values().stream().mapToLong(byArray -> ((byte[])byArray).length).sum();
        logger.info("Pack optimization: files " + n + " -> " + this.files.size() + "; exact duplicate models removed=" + this.removedModels + "; font PNGs replaced=" + this.removedFonts + "; sheet providers=" + this.sheets + "; font providers " + this.providersBefore + " -> " + this.providersAfter + "; glyphs batched=" + this.glyphs + "; payload bytes " + l + " -> " + l2);
    }

    private String modelId(String string) {
        return string.split("/")[1] + ":" + string.split("/models/", 2)[1].replaceFirst("\\.json$", "");
    }

    private void deduplicateModels() {
        HashSet<String> hashSet = new HashSet<String>();
        for (String object42 : this.files.keySet()) {
            if (!object42.contains("/assets/") || !object42.contains("/models/")) continue;
            hashSet.add(object42.substring(object42.indexOf("/assets/") + 1));
        }
        HashMap hashMap = new HashMap();
        for (Map.Entry<String, JsonElement> entry : this.objects.entrySet()) {
            String string;
            String string2 = entry.getKey();
            if (!string2.startsWith("assets/") || !string2.contains("/models/") || string2.startsWith("assets/minecraft/") || string2.startsWith("assets/_iainternal/") || hashSet.contains(string2) || this.properties.contains(string = this.modelId(string2)) || this.properties.contains(string.split(":", 2)[1])) continue;
            hashMap.computeIfAbsent(entry.getValue(), jsonElement -> new ArrayList()).add(string2);
        }
        HashMap<String, String> hashMap2 = new HashMap<String, String>();
        HashSet<String> hashSet2 = new HashSet<String>();
        for (List list : hashMap.values()) {
            Collections.sort(list);
            for (int i = 1; i < list.size(); ++i) {
                hashMap2.put(this.modelId((String)list.get(i)), this.modelId((String)list.get(0)));
                hashSet2.add((String)list.get(i));
            }
        }
        for (JsonElement jsonElement2 : this.objects.values()) {
            this.replaceModels(jsonElement2, hashMap2);
        }
        for (String string : hashSet2) {
            this.files.remove(string);
            this.objects.remove(string);
        }
        this.removedModels = hashSet2.size();
    }

    private void replaceModels(JsonElement jsonElement, Map<String, String> map) {
        block4: {
            block3: {
                if (!jsonElement.isJsonObject()) break block3;
                JsonObject jsonObject = jsonElement.getAsJsonObject();
                for (String string : new ArrayList(jsonObject.keySet())) {
                    JsonElement jsonElement2 = jsonObject.get(string);
                    if (Set.of("model", "parent", "base").contains(string) && jsonElement2.isJsonPrimitive() && jsonElement2.getAsJsonPrimitive().isString() && map.containsKey(jsonElement2.getAsString())) {
                        jsonObject.addProperty(string, map.get(jsonElement2.getAsString()));
                        continue;
                    }
                    this.replaceModels(jsonElement2, map);
                }
                break block4;
            }
            if (!jsonElement.isJsonArray()) break block4;
            for (JsonElement jsonElement3 : jsonElement.getAsJsonArray()) {
                this.replaceModels(jsonElement3, map);
            }
        }
    }

    private Bitmap bitmap(JsonObject jsonObject) throws IOException {
        String[] stringArray;
        if (!(jsonObject.has("type") && jsonObject.get("type").getAsString().matches("(minecraft:)?bitmap") && jsonObject.has("file") && jsonObject.has("chars"))) {
            return null;
        }
        String string = jsonObject.get("file").getAsString();
        if (string.contains(":")) {
            stringArray = string.split(":", 2);
        } else {
            String[] stringArray2 = new String[2];
            stringArray2[0] = "minecraft";
            stringArray = stringArray2;
            stringArray2[1] = string;
        }
        String[] stringArray3 = stringArray;
        String string2 = "assets/" + stringArray3[0] + "/textures/" + stringArray3[1];
        if (!this.files.containsKey(string2) || this.files.containsKey(string2 + ".mcmeta") || !string2.endsWith(".png")) {
            return null;
        }
        ArrayList<int[]> arrayList = new ArrayList<int[]>();
        for (JsonElement jsonElement : jsonObject.getAsJsonArray("chars")) {
            arrayList.add(jsonElement.getAsString().codePoints().toArray());
        }
        if (arrayList.isEmpty() || ((int[])arrayList.get(0)).length == 0 || arrayList.stream().anyMatch(nArray -> ((int[])nArray).length != ((int[])arrayList.get(0)).length)) {
            return null;
        }
        Object object = this.images.get(string2);
        if (object == null) {
            object = ImageIO.read(new ByteArrayInputStream(this.files.get(string2)));
            if (object == null) {
                return null;
            }
            this.images.put(string2, (BufferedImage)object);
        }
        if (((BufferedImage)object).getWidth() % ((int[])arrayList.get(0)).length != 0 || ((BufferedImage)object).getHeight() % arrayList.size() != 0) {
            return null;
        }
        int n = ((BufferedImage)object).getWidth() / ((int[])arrayList.get(0)).length;
        int n2 = ((BufferedImage)object).getHeight() / arrayList.size();
        if (n > 512 || n2 > 512) {
            return null;
        }
        return new Bitmap(string2, (BufferedImage)object, n, n2, arrayList);
    }

    private void batchFonts() throws Exception {
        for (Map.Entry<String, JsonElement> entry : this.objects.entrySet()) {
            JsonObject jsonObject;
            if (!entry.getKey().contains("/font/") || !entry.getValue().isJsonObject() || !(jsonObject = entry.getValue().getAsJsonObject()).has("providers")) continue;
            JsonArray jsonArray = jsonObject.getAsJsonArray("providers");
            this.providersBefore += jsonArray.size();
            HashMap hashMap = new HashMap();
            for (JsonElement jsonElement : jsonArray) {
                if (!jsonElement.isJsonObject() || !jsonElement.getAsJsonObject().has("chars")) continue;
                for (Object object : jsonElement.getAsJsonObject().getAsJsonArray("chars")) {
                    object.getAsString().codePoints().filter(n -> n != 0).forEach(n -> hashMap.merge(n, 1, Integer::sum));
                }
            }
            Iterator iterator = new JsonArray();
            int n2 = 0;
            while (n2 < jsonArray.size()) {
                Bitmap bitmap;
                Object object;
                ArrayList arrayList = new ArrayList();
                while (n2 < jsonArray.size() && jsonArray.get(n2).isJsonObject() && (bitmap = this.bitmap((JsonObject)(object = jsonArray.get(n2).getAsJsonObject()))) != null) {
                    arrayList.add(new Provider((JsonObject)object, bitmap));
                    ++n2;
                }
                if (arrayList.isEmpty()) {
                    iterator.add(jsonArray.get(n2++));
                    continue;
                }
                object = new LinkedHashMap();
                int n3 = 0;
                Iterator<Object> iterator2 = arrayList.iterator();
                while (iterator2.hasNext()) {
                    Object object2 = (Provider)iterator2.next();
                    JsonObject jsonObject2 = ((Provider)object2).json();
                    boolean bl = jsonObject2.keySet().stream().allMatch(string -> Set.of("type", "file", "height", "ascent", "chars").contains(string));
                    for (int[] nArray : ((Provider)object2).bitmap().rows()) {
                        for (int n4 : nArray) {
                            if (n4 == 0 || hashMap.getOrDefault(n4, 0) <= 1) continue;
                            bl = false;
                        }
                    }
                    String string2 = bl ? (jsonObject2.has("height") ? jsonObject2.get("height").toString() : "8") + "/" + (jsonObject2.has("ascent") ? jsonObject2.get("ascent").toString() : "null") + "/" + ((Provider)object2).bitmap().height() : "single-" + n3++;
                    object.computeIfAbsent(string2, string -> new ArrayList()).add(object2);
                }
                for (Object object2 : object.values()) {
                    if (object2.size() < 2) {
                        iterator.add((JsonElement)((Provider)object2.get(0)).json());
                        continue;
                    }
                    this.combine((List<Provider>)object2, (JsonArray)iterator);
                }
            }
            jsonObject.add("providers", (JsonElement)iterator);
            this.providersAfter += iterator.size();
        }
    }

    private void combine(List<Provider> list, JsonArray jsonArray) throws Exception {
        int n;
        ArrayList<Cell> arrayList = new ArrayList<Cell>();
        int n2 = list.stream().mapToInt(provider -> provider.bitmap().width()).max().orElseThrow();
        int n3 = list.get(0).bitmap().height();
        for (Provider provider2 : list) {
            Bitmap bitmap = provider2.bitmap();
            this.oldFonts.add(bitmap.path());
            for (int i = 0; i < bitmap.rows().size(); ++i) {
                for (n = 0; n < bitmap.rows().get(i).length; ++n) {
                    int n4 = bitmap.rows().get(i)[n];
                    if (n4 == 0) continue;
                    arrayList.add(new Cell(n4, bitmap.image().getSubimage(n * bitmap.width(), i * bitmap.height(), bitmap.width(), bitmap.height())));
                }
            }
        }
        if (arrayList.isEmpty()) {
            for (Provider provider2 : list) {
                jsonArray.add((JsonElement)provider2.json());
            }
            return;
        }
        int n5 = Math.max(1, Math.min(1024 / n2, (int)Math.ceil(Math.sqrt((double)arrayList.size() * (double)n3 / (double)n2))));
        int n6 = n5 * (1024 / n3);
        for (int i = 0; i < arrayList.size(); i += n6) {
            BufferedImage bufferedImage;
            Object object;
            List list2 = arrayList.subList(i, Math.min(arrayList.size(), i + n6));
            n = (list2.size() + n5 - 1) / n5;
            BufferedImage bufferedImage2 = new BufferedImage(n5 * n2, n * n3, 2);
            int[][] nArray = new int[n][n5];
            for (int j = 0; j < list2.size(); ++j) {
                object = (Cell)list2.get(j);
                int n7 = j % n5;
                int n8 = j / n5;
                bufferedImage = ((Cell)object).image();
                for (int k = 0; k < bufferedImage.getHeight(); ++k) {
                    bufferedImage2.setRGB(n7 * n2, n8 * n3 + k, bufferedImage.getWidth(), 1, RawPng.row(bufferedImage, k), 0, bufferedImage.getWidth());
                }
                nArray[n8][n7] = ((Cell)object).codepoint();
            }
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            ImageIO.write((RenderedImage)bufferedImage2, "PNG", byteArrayOutputStream);
            object = byteArrayOutputStream.toByteArray();
            String string = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((byte[])object)).substring(0, 20);
            String string2 = "assets/bms_pack_optimized/textures/font/" + string + ".png";
            this.files.put(string2, (byte[])object);
            bufferedImage = list.get(0).json().deepCopy();
            bufferedImage.addProperty("file", "bms_pack_optimized:font/" + string + ".png");
            JsonArray jsonArray2 = new JsonArray();
            for (int[] nArray2 : nArray) {
                jsonArray2.add(new String(nArray2, 0, nArray2.length));
            }
            bufferedImage.add("chars", (JsonElement)jsonArray2);
            jsonArray.add((JsonElement)bufferedImage);
            ++this.sheets;
            this.glyphs += list2.size();
        }
    }

    private void collectStrings(JsonElement jsonElement, Set<String> set) {
        block3: {
            block4: {
                block2: {
                    if (!jsonElement.isJsonPrimitive() || !jsonElement.getAsJsonPrimitive().isString()) break block2;
                    set.add(jsonElement.getAsString());
                    break block3;
                }
                if (!jsonElement.isJsonObject()) break block4;
                for (JsonElement jsonElement2 : jsonElement.getAsJsonObject().asMap().values()) {
                    this.collectStrings(jsonElement2, set);
                }
                break block3;
            }
            if (!jsonElement.isJsonArray()) break block3;
            for (JsonElement jsonElement3 : jsonElement.getAsJsonArray()) {
                this.collectStrings(jsonElement3, set);
            }
        }
    }

    private record Bitmap(String path, BufferedImage image, int width, int height, List<int[]> rows) {
    }

    private record Provider(JsonObject json, Bitmap bitmap) {
    }

    private record Cell(int codepoint, BufferedImage image) {
    }
}

