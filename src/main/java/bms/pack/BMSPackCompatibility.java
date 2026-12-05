package bms.pack;

import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import dev.lone.itemsadder.api.Events.ItemsAdderPackCompressedEvent;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class BMSPackCompatibility extends JavaPlugin implements Listener {
 private final Gson gson=new Gson();
 private Path plugins, backup;
 private List<Path> roots;
 private Set<String> assets;
 private int changed;
 private PackSquashPipeline squash;
 public void onEnable(){
  plugins=getDataFolder().toPath().toAbsolutePath().getParent();
  backup=getDataFolder().toPath().resolve("originals");
  roots=List.of(plugins.resolve("ItemsAdder/contents"),plugins.resolve("ModelEngine/resource pack"),plugins.resolve("MythicHUD/built-pack"));
  getServer().getPluginManager().registerEvents(this,this);
  try{backupBeforeOptimization();prepare();squash=new PackSquashPipeline(this);}catch(Exception ex){getLogger().log(java.util.logging.Level.SEVERE,"Pack source repair failed",ex);}
 }
 @Override public void onDisable(){if(squash!=null)squash.stop();}
 @Override public boolean onCommand(org.bukkit.command.CommandSender sender,org.bukkit.command.Command command,String label,String[] args){
  if(!sender.hasPermission("bms.pack.admin")){sender.sendMessage("No permission.");return true;}
  if(squash==null){sender.sendMessage("PackSquash is unavailable; check the build helper log.");return true;}
  if(args.length==1&&args[0].equalsIgnoreCase("squash")){squash.existing();sender.sendMessage("PackSquash queued. Check /bmspack status before uploading generated.zip.");}
  else sender.sendMessage(squash.status());return true;
 }
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void player(PlayerCommandPreprocessEvent e){beforeCommand(e.getMessage());}
 @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void console(ServerCommandEvent e){beforeCommand(e.getCommand());}
 private void beforeCommand(String cmd){String c=cmd.replaceFirst("^/", "").split(" ")[0].toLowerCase(Locale.ROOT);if(c.equals("iazip")||c.equals("itemsadder:iazip"))try{prepare();}catch(Exception ex){getLogger().log(java.util.logging.Level.SEVERE,"Pack pre-build repair failed",ex);}}
 private String asset(Path p){String s=p.toString().replace('\\','/');int i=s.indexOf("/assets/");return i<0?null:s.substring(i+1);}
 private void save(Path p,byte[] data)throws IOException{if(Files.exists(p)&&Arrays.equals(Files.readAllBytes(p),data))return;Path b=backup.resolve(plugins.relativize(p.toAbsolutePath()));if(Files.exists(p)&&!Files.exists(b)){Files.createDirectories(b.getParent());Files.copy(p,b);}Files.createDirectories(p.getParent());Files.write(p,data);changed++;}
 private JsonElement fix(JsonElement e){
  if(e.isJsonObject()){JsonObject o=e.getAsJsonObject();for(String k:new ArrayList<>(o.keySet()))o.add(k,fix(o.get(k)));}
  else if(e.isJsonArray()){JsonArray a=e.getAsJsonArray();for(int i=0;i<a.size();i++)a.set(i,fix(a.get(i)));}
  else if(e.isJsonPrimitive()&&e.getAsJsonPrimitive().isString()){
   String v=e.getAsString();int c=v.indexOf(':');
   if(c>1&&v.charAt(0)=='_'){String ns=v.substring(0,c),loc=v.substring(c+1),nn=ns.substring(1);for(String kind:List.of("textures/","models/","items/","sounds/","font/"))for(String ext:List.of(".png",".json",".ogg"))if(!assets.contains("assets/"+ns+"/"+kind+loc+ext)&&assets.contains("assets/"+nn+"/"+kind+loc+ext))return new JsonPrimitive(nn+":"+loc);}
   if(v.matches("minecraft:trims/items/(helmet|chestplate|leggings|boots)_trim_(amethyst|copper|diamond|emerald|gold|iron|lapis|netherite|quartz|redstone|resin)(_darker)?"))return new JsonPrimitive(v.replace("minecraft:","bms_metals:"));
   if(v.startsWith("littleroom_wilderness:littleroom/woodland/")){String nv=v.replace("/woodland/","/wilderness/");if(assets.contains("assets/littleroom_wilderness/sounds/"+nv.split(":",2)[1]+".ogg"))return new JsonPrimitive(nv);}
  }
  return e;
 }
 private void prepare()throws Exception{
  changed=0;List<Path> files=new ArrayList<>();assets=new HashSet<>();
  for(Path root:roots)if(Files.isDirectory(root))try(var w=Files.walk(root)){w.filter(Files::isRegularFile).forEach(p->{files.add(p);String a=asset(p);if(a!=null)assets.add(a);});}
  addVanillaAssets();
  Path trims=plugins.resolve("ItemsAdder/contents/bms_metals/resourcepack/assets/bms_metals/textures/trims/items");
  for(String a:List.of("helmet","chestplate","leggings","boots"))for(String m:List.of("amethyst","copper","diamond","emerald","gold","iron","lapis","netherite","quartz","redstone","resin","netherite_darker","iron_darker","gold_darker","copper_darker","diamond_darker")){String n=a+"_trim_"+m+".png";try(InputStream in=getResource("trims/items/"+n)){if(in!=null)save(trims.resolve(n),in.readAllBytes());}}
  JsonObject spear;try(InputStream in=getResource("spear_parent.json")){spear=JsonParser.parseString(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();}
  for(Path p:files){String n=p.getFileName().toString();if(!n.endsWith(".json")&&!n.endsWith(".png.mcmeta"))continue;
   JsonElement parsed;try{parsed=JsonParser.parseString(Files.readString(p));}catch(Exception ex){getLogger().warning("Cannot parse "+p+": "+ex.getMessage());continue;}
   String before=gson.toJson(parsed);parsed=fix(parsed);
   if(parsed.isJsonObject()){
    JsonObject o=parsed.getAsJsonObject();
    if(o.has("parent")&&o.get("parent").getAsString().equals("minecraft:item/spear_in_hand")){for(var en:spear.entrySet())if(!o.has(en.getKey())||en.getKey().equals("parent"))o.add(en.getKey(),en.getValue().deepCopy());}
    if(n.endsWith(".png.mcmeta")&&o.has("animation")){
     JsonObject a=o.getAsJsonObject("animation");if(a.has("frametime")){double v=a.get("frametime").getAsDouble();if(v!=Math.rint(v)||v<1)a.addProperty("frametime",Math.max(1,(int)Math.round(v)));}
     if(a.has("frames")){
      Path png=p.resolveSibling(n.substring(0,n.length()-7));BufferedImage im=ImageIO.read(png.toFile());
      if(im!=null){int fw=a.has("width")?a.get("width").getAsInt():a.has("height")?im.getWidth():Math.min(im.getWidth(),im.getHeight());int fh=a.has("height")?a.get("height").getAsInt():a.has("width")?im.getHeight():Math.min(im.getWidth(),im.getHeight());int count=(im.getWidth()/fw)*(im.getHeight()/fh);JsonArray arr=a.getAsJsonArray("frames");JsonArray valid=new JsonArray();
       for(JsonElement frame:arr){int index=frame.isJsonObject()?frame.getAsJsonObject().get("index").getAsInt():frame.getAsInt();if(index>=0&&index<count){if(frame.isJsonObject()&&frame.getAsJsonObject().has("time")){JsonObject f=frame.getAsJsonObject();f.addProperty("time",Math.max(1,(int)Math.round(f.get("time").getAsDouble())));}valid.add(frame);}}
       if(valid.size()>0)a.add("frames",valid);else a.remove("frames");
      }
     }
    }
   }
   String after=gson.toJson(parsed);if(!after.equals(before))save(p,after.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }
  // IA beta's general merger replicates the 5,235-entry ME tree for every IA ID.
  // Keep it out of that merger and combine the two flat numeric dispatches below.
  Path external=plugins.resolve("ModelEngine/resource pack/assets/minecraft/items/leather_horse_armor.json");
  if(Files.exists(external)){JsonObject o=JsonParser.parseString(Files.readString(external)).getAsJsonObject();if(isRange(o.getAsJsonObject("model"))){save(getDataFolder().toPath().resolve("modelengine-leather-horse-armor.json"),gson.toJson(o).getBytes(java.nio.charset.StandardCharsets.UTF_8));Path b=backup.resolve(plugins.relativize(external));if(!Files.exists(b)){Files.createDirectories(b.getParent());Files.copy(external,b);}Files.move(external,external.resolveSibling("leather_horse_armor.json.bms-merged"),StandardCopyOption.REPLACE_EXISTING);}}
  Path legacy=plugins.resolve("ModelEngine/resource pack/assets/minecraft/models/item/leather_horse_armor.json");
  if(Files.exists(legacy)){save(getDataFolder().toPath().resolve("modelengine-leather-horse-armor-legacy.json"),Files.readAllBytes(legacy));Path b=backup.resolve(plugins.relativize(legacy));if(!Files.exists(b)){Files.createDirectories(b.getParent());Files.copy(legacy,b);}Files.move(legacy,legacy.resolveSibling("leather_horse_armor.json.bms-merged"),StandardCopyOption.REPLACE_EXISTING);}
  Path hudMeta=plugins.resolve("MythicHUD/built-pack/pack.mcmeta");
  if(Files.isRegularFile(hudMeta)){JsonObject meta=JsonParser.parseString(Files.readString(hudMeta)).getAsJsonObject();if(meta.has("overlays")&&meta.getAsJsonObject("overlays").has("entries")){JsonArray entries=meta.getAsJsonObject("overlays").getAsJsonArray("entries");Map<String,JsonElement> unique=new LinkedHashMap<>();for(JsonElement e:entries)unique.put(e.getAsJsonObject().get("directory").getAsString(),e);if(unique.size()<entries.size()){JsonArray clean=new JsonArray();unique.values().forEach(clean::add);meta.getAsJsonObject("overlays").add("entries",clean);save(hudMeta,gson.toJson(meta).getBytes(java.nio.charset.StandardCharsets.UTF_8));}}}
  getLogger().info("Pack sources prepared; repaired files="+changed);
 }
 private boolean isRange(JsonObject o){return o!=null&&o.has("type")&&o.get("type").getAsString().endsWith("range_dispatch")&&o.has("property")&&o.get("property").getAsString().endsWith("custom_model_data")&&(!o.has("index")||o.get("index").getAsInt()==0)&&(!o.has("scale")||o.get("scale").getAsDouble()==1);}
 @EventHandler(priority=EventPriority.HIGHEST) public void pack(ItemsAdderPackCompressedEvent event){
  try{
   Path meFile=getDataFolder().toPath().resolve("modelengine-leather-horse-armor.json");if(!Files.exists(meFile))throw new IOException("Missing saved ModelEngine dispatch");JsonObject me=JsonParser.parseString(Files.readString(meFile)).getAsJsonObject().getAsJsonObject("model");int combined=0,repaired=0;
   Map<?,?> entries=event.getEntries();assets=new HashSet<>();for(Object key:entries.keySet())assets.add(key.toString());addVanillaAssets();
   for(Object key:new ArrayList<>(entries.keySet())){String path=key.toString();if(!path.endsWith("assets/minecraft/items/leather_horse_armor.json")&&!path.endsWith("assets/minecraft/models/item/leather_horse_armor.json"))continue;var entry=event.getEntry(path);if(entry==null||entry.isRemoved())continue;JsonElement root;try{root=JsonParser.parseString(entry.getText());}catch(Exception ex){continue;}String before=gson.toJson(root);
    if(path.endsWith("assets/minecraft/models/item/leather_horse_armor.json")){
     JsonObject o=root.getAsJsonObject();Path legacy=getDataFolder().toPath().resolve("modelengine-leather-horse-armor-legacy.json");
     if(Files.exists(legacy)){JsonObject lm=JsonParser.parseString(Files.readString(legacy)).getAsJsonObject();TreeMap<Double,JsonObject> all=new TreeMap<>();for(JsonObject source:List.of(lm,o)){if(source.has("overrides"))for(JsonElement e:source.getAsJsonArray("overrides")){JsonObject v=e.getAsJsonObject();if(v.has("predicate")&&v.getAsJsonObject("predicate").has("custom_model_data"))all.put(v.getAsJsonObject("predicate").get("custom_model_data").getAsDouble(),v.deepCopy());}}JsonArray arr=new JsonArray();all.values().forEach(arr::add);o.add("overrides",arr);combined++;}
    }
    if(path.endsWith("assets/minecraft/items/leather_horse_armor.json")){
     JsonObject o=root.getAsJsonObject(),ia=o.getAsJsonObject("model");if(!isRange(ia))throw new IOException("Unexpected IA leather horse armor dispatch: "+path);
     TreeMap<Double,JsonObject> all=new TreeMap<>();double last=-1;for(JsonElement e:me.getAsJsonArray("entries")){JsonObject v=e.getAsJsonObject();double t=v.get("threshold").getAsDouble();last=Math.max(last,t);all.put(t,v.deepCopy());}
     JsonObject stop=new JsonObject();stop.addProperty("threshold",last+1);stop.add("model",me.get("fallback").deepCopy());all.put(last+1,stop);
     for(JsonElement e:ia.getAsJsonArray("entries")){JsonObject v=e.getAsJsonObject();all.put(v.get("threshold").getAsDouble(),v.deepCopy());}
     JsonArray arr=new JsonArray();for(JsonObject e:all.values())arr.add(e);ia.add("entries",arr);combined++;
    }
    String after=gson.toJson(root);if(!after.equals(before)){event.setTextEntry(path,after);repaired++;}
   }
   getLogger().info("Pack compatibility applied: merged "+combined+" item dispatches; corrected "+repaired+" JSON entries");
   if(!Files.exists(getDataFolder().toPath().resolve("backups/BMS_pack_sources_before_optimization_20261104.zip")))throw new IOException("Optimization blocked: required source backup is missing");
   PackOptimizer.optimize(event,getLogger());
   if(squash!=null)squash.arm();
  }catch(Exception ex){getLogger().log(java.util.logging.Level.SEVERE,"Pack compatibility FAILED",ex);}
 }
 private void addVanillaAssets()throws IOException{try(InputStream in=getResource("vanilla-index.txt")){assets.addAll(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList());}}
 private void backupBeforeOptimization()throws IOException{
  Path dest=getDataFolder().toPath().resolve("backups/BMS_pack_sources_before_optimization_20261104.zip").toAbsolutePath();
  if(Files.isRegularFile(dest)&&Files.size(dest)>0){getLogger().info("Pre-optimization source backup already exists: "+dest);return;}
  Files.createDirectories(dest.getParent());Path temp=dest.resolveSibling(dest.getFileName()+".partial");long count=0;
  try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(temp))){zip.setLevel(6);
   for(String dir:List.of("ItemsAdder","ModelEngine","MythicHUD","BMSPackCompatibility")){Path root=plugins.resolve(dir);if(!Files.isDirectory(root))continue;try(var walk=Files.walk(root)){
    for(Path file:walk.filter(Files::isRegularFile).sorted().toList()){
     String relative=plugins.relativize(file.toAbsolutePath()).toString().replace('\\','/');
     if(relative.startsWith("ItemsAdder/storage/cache/")||relative.startsWith("BMSPackCompatibility/backups/"))continue;
     ZipEntry entry=new ZipEntry("plugins/"+relative);entry.setTime(Files.getLastModifiedTime(file).toMillis());zip.putNextEntry(entry);Files.copy(file,zip);zip.closeEntry();count++;
    }
   }}
  }catch(Exception ex){Files.deleteIfExists(temp);throw ex;}
  Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING);getLogger().info("Pre-optimization source backup complete: "+dest+"; files="+count+"; bytes="+Files.size(dest));
 }
}
