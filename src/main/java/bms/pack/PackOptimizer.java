package bms.pack;

import com.google.gson.*;
import dev.lone.itemsadder.api.Events.ItemsAdderPackCompressedEvent;
import java.util.*;
import java.util.logging.Logger;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

final class PackOptimizer {
 private final Gson gson=new GsonBuilder().disableHtmlEscaping().create();
 private final Map<String,byte[]> files=new LinkedHashMap<>();
 private final Map<String,JsonElement> objects=new LinkedHashMap<>();
 private final Map<String,BufferedImage> images=new HashMap<>();
 private final Set<String> oldFonts=new HashSet<>();
 private String properties;
 private int removedModels,sheets,providersBefore,providersAfter,glyphs,removedFonts;
 private record Bitmap(String path,BufferedImage image,int width,int height,List<int[]> rows){}
 private record Provider(JsonObject json,Bitmap bitmap){}
 private record Cell(int codepoint,BufferedImage image){}

 static void optimize(ItemsAdderPackCompressedEvent event,Logger logger)throws Exception{new PackOptimizer().run(event,logger);}
 private void run(ItemsAdderPackCompressedEvent event,Logger logger)throws Exception{
  Map<?,?> entries=event.getEntries();StringBuilder props=new StringBuilder();long bytesBefore=0;
  for(Object k:new ArrayList<>(entries.keySet())){String n=k.toString();var e=event.getEntry(n);if(e==null||e.isRemoved())continue;byte[] d=e.getBytes();files.put(n,d);bytesBefore+=d.length;if(n.endsWith(".json"))try{objects.put(n,JsonParser.parseString(new String(d,StandardCharsets.UTF_8)));}catch(Exception ignored){}if(n.endsWith(".properties"))props.append(new String(d,StandardCharsets.UTF_8)).append('\n');}
  int before=files.size();properties=props.toString();deduplicateModels();batchFonts();
  Set<String> strings=new HashSet<>();for(JsonElement o:objects.values())collectStrings(o,strings);
  for(String n:oldFonts){if(n.startsWith("assets/minecraft/")||files.containsKey(n+".mcmeta"))continue;String ns=n.split("/")[1],loc=n.split("/textures/",2)[1],rid=ns+":"+loc;boolean used=false;for(String s:List.of(rid,rid.substring(0,rid.length()-4),loc,loc.substring(0,loc.length()-4)))if(strings.contains(s))used=true;if(used||properties.contains(rid)||properties.contains(loc))continue;String stem=n.substring(0,n.length()-4)+"_";if(files.keySet().stream().anyMatch(p->p.startsWith(stem)))continue;files.remove(n);removedFonts++;}
  files.keySet().removeIf(n->n.endsWith(".bms-merged"));
  for(var e:objects.entrySet())files.put(e.getKey(),gson.toJson(e.getValue()).getBytes(StandardCharsets.UTF_8));
  // Commit only after the complete transformation succeeds.
  for(Object k:new ArrayList<>(entries.keySet()))if(!files.containsKey(k.toString()))event.removeEntry(k.toString());
  for(var e:files.entrySet()){var old=event.getEntry(e.getKey());if(old==null||old.isRemoved()||!Arrays.equals(old.getBytes(),e.getValue()))event.setEntry(e.getKey(),e.getValue());}
  long bytesAfter=files.values().stream().mapToLong(a->a.length).sum();
  logger.info("Pack optimization: files "+before+" -> "+files.size()+"; exact duplicate models removed="+removedModels+"; font PNGs replaced="+removedFonts+"; sheet providers="+sheets+"; font providers "+providersBefore+" -> "+providersAfter+"; glyphs batched="+glyphs+"; payload bytes "+bytesBefore+" -> "+bytesAfter);
 }
 private String modelId(String n){return n.split("/")[1]+":"+n.split("/models/",2)[1].replaceFirst("\\.json$","");}
 private void deduplicateModels(){
  Set<String> overlaid=new HashSet<>();for(String n:files.keySet())if(n.contains("/assets/")&&n.contains("/models/"))overlaid.add(n.substring(n.indexOf("/assets/")+1));
  Map<JsonElement,List<String>> groups=new HashMap<>();
  for(var e:objects.entrySet()){String n=e.getKey();if(!n.startsWith("assets/")||!n.contains("/models/")||n.startsWith("assets/minecraft/")||n.startsWith("assets/_iainternal/")||overlaid.contains(n))continue;String id=modelId(n);if(properties.contains(id)||properties.contains(id.split(":",2)[1]))continue;groups.computeIfAbsent(e.getValue(),v->new ArrayList<>()).add(n);}
  Map<String,String> remap=new HashMap<>();Set<String> remove=new HashSet<>();for(List<String> names:groups.values()){Collections.sort(names);for(int i=1;i<names.size();i++){remap.put(modelId(names.get(i)),modelId(names.get(0)));remove.add(names.get(i));}}
  for(JsonElement o:objects.values())replaceModels(o,remap);for(String n:remove){files.remove(n);objects.remove(n);}removedModels=remove.size();
 }
 private void replaceModels(JsonElement e,Map<String,String> remap){if(e.isJsonObject()){JsonObject o=e.getAsJsonObject();for(String k:new ArrayList<>(o.keySet())){JsonElement v=o.get(k);if(Set.of("model","parent","base").contains(k)&&v.isJsonPrimitive()&&v.getAsJsonPrimitive().isString()&&remap.containsKey(v.getAsString()))o.addProperty(k,remap.get(v.getAsString()));else replaceModels(v,remap);}}else if(e.isJsonArray())for(JsonElement v:e.getAsJsonArray())replaceModels(v,remap);}
 private Bitmap bitmap(JsonObject p)throws IOException{
  if(!p.has("type")||!p.get("type").getAsString().matches("(minecraft:)?bitmap")||!p.has("file")||!p.has("chars"))return null;
  String f=p.get("file").getAsString();String[] a=f.contains(":")?f.split(":",2):new String[]{"minecraft",f};String path="assets/"+a[0]+"/textures/"+a[1];if(!files.containsKey(path)||files.containsKey(path+".mcmeta")||!path.endsWith(".png"))return null;
  List<int[]> rows=new ArrayList<>();for(JsonElement row:p.getAsJsonArray("chars"))rows.add(row.getAsString().codePoints().toArray());if(rows.isEmpty()||rows.get(0).length==0||rows.stream().anyMatch(r->r.length!=rows.get(0).length))return null;
  BufferedImage im=images.get(path);if(im==null){im=ImageIO.read(new ByteArrayInputStream(files.get(path)));if(im==null)return null;images.put(path,im);}
  if(im.getWidth()%rows.get(0).length!=0||im.getHeight()%rows.size()!=0)return null;int w=im.getWidth()/rows.get(0).length,h=im.getHeight()/rows.size();if(w>512||h>512)return null;return new Bitmap(path,im,w,h,rows);
 }
 private void batchFonts()throws Exception{
  for(var e:objects.entrySet()){if(!e.getKey().contains("/font/")||!e.getValue().isJsonObject())continue;JsonObject font=e.getValue().getAsJsonObject();if(!font.has("providers"))continue;JsonArray ps=font.getAsJsonArray("providers");providersBefore+=ps.size();Map<Integer,Integer> counts=new HashMap<>();
   for(JsonElement pp:ps)if(pp.isJsonObject()&&pp.getAsJsonObject().has("chars"))for(JsonElement row:pp.getAsJsonObject().getAsJsonArray("chars"))row.getAsString().codePoints().filter(c->c!=0).forEach(c->counts.merge(c,1,Integer::sum));
   JsonArray out=new JsonArray();int index=0;
   while(index<ps.size()){
    List<Provider> run=new ArrayList<>();while(index<ps.size()&&ps.get(index).isJsonObject()){JsonObject p=ps.get(index).getAsJsonObject();Bitmap b=bitmap(p);if(b==null)break;run.add(new Provider(p,b));index++;}
    if(run.isEmpty()){out.add(ps.get(index++));continue;}
    Map<String,List<Provider>> groups=new LinkedHashMap<>();int unique=0;
    for(Provider pr:run){JsonObject p=pr.json();boolean safe=p.keySet().stream().allMatch(k->Set.of("type","file","height","ascent","chars").contains(k));for(int[] row:pr.bitmap().rows())for(int c:row)if(c!=0&&counts.getOrDefault(c,0)>1)safe=false;
     String key=safe?(p.has("height")?p.get("height").toString():"8")+"/"+(p.has("ascent")?p.get("ascent").toString():"null")+"/"+pr.bitmap().height():"single-"+(unique++);groups.computeIfAbsent(key,v->new ArrayList<>()).add(pr);}
    for(List<Provider> group:groups.values()){if(group.size()<2){out.add(group.get(0).json());continue;}combine(group,out);}
   }
   font.add("providers",out);providersAfter+=out.size();
  }
 }
 private void combine(List<Provider> group,JsonArray out)throws Exception{
  List<Cell> cells=new ArrayList<>();int width=group.stream().mapToInt(p->p.bitmap().width()).max().orElseThrow(),height=group.get(0).bitmap().height();
  for(Provider pr:group){Bitmap b=pr.bitmap();oldFonts.add(b.path());for(int y=0;y<b.rows().size();y++)for(int x=0;x<b.rows().get(y).length;x++){int c=b.rows().get(y)[x];if(c!=0)cells.add(new Cell(c,b.image().getSubimage(x*b.width(),y*b.height(),b.width(),b.height())));}}
  if(cells.isEmpty()){for(Provider p:group)out.add(p.json());return;}
  int cols=Math.max(1,Math.min(1024/width,(int)Math.ceil(Math.sqrt(cells.size()*(double)height/width)))),capacity=cols*(1024/height);
  for(int start=0;start<cells.size();start+=capacity){List<Cell> batch=cells.subList(start,Math.min(cells.size(),start+capacity));int nr=(batch.size()+cols-1)/cols;BufferedImage sheet=new BufferedImage(cols*width,nr*height,BufferedImage.TYPE_INT_ARGB);int[][] chars=new int[nr][cols];
   for(int j=0;j<batch.size();j++){Cell c=batch.get(j);int x=j%cols,y=j/cols;BufferedImage im=c.image();for(int row=0;row<im.getHeight();row++)sheet.setRGB(x*width,y*height+row,im.getWidth(),1,RawPng.row(im,row),0,im.getWidth());chars[y][x]=c.codepoint();}
   ByteArrayOutputStream buffer=new ByteArrayOutputStream();ImageIO.write(sheet,"PNG",buffer);byte[] png=buffer.toByteArray();String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png)).substring(0,20);String path="assets/bms_pack_optimized/textures/font/"+digest+".png";files.put(path,png);
   JsonObject p=group.get(0).json().deepCopy();p.addProperty("file","bms_pack_optimized:font/"+digest+".png");JsonArray rows=new JsonArray();for(int[] row:chars)rows.add(new String(row,0,row.length));p.add("chars",rows);out.add(p);sheets++;glyphs+=batch.size();
  }
 }
 private void collectStrings(JsonElement e,Set<String> out){if(e.isJsonPrimitive()&&e.getAsJsonPrimitive().isString())out.add(e.getAsString());else if(e.isJsonObject())for(JsonElement v:e.getAsJsonObject().asMap().values())collectStrings(v,out);else if(e.isJsonArray())for(JsonElement v:e.getAsJsonArray())collectStrings(v,out);}
}
