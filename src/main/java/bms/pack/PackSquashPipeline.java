package bms.pack;

import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.io.*;
import java.security.MessageDigest;
import java.util.zip.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import com.google.gson.*;

final class PackSquashPipeline {
 private final JavaPlugin plugin;
 private final Path base,binary,generated;
 private final AtomicInteger generation=new AtomicInteger();
 private final Object lock=new Object();
 private volatile String status="idle";
 private volatile Process process;
 PackSquashPipeline(JavaPlugin p)throws IOException{
  plugin=p;base=p.getDataFolder().toPath().resolve("packsquash").toAbsolutePath();Files.createDirectories(base);
  binary=p.getDataFolder().toPath().resolve("bin/packsquash").toAbsolutePath();generated=p.getDataFolder().toPath().toAbsolutePath().getParent().resolve("ItemsAdder/output/generated.zip");
  if(Files.isRegularFile(binary)&&!binary.toFile().setExecutable(true,true))plugin.getLogger().warning("Could not set executable permission on PackSquash");
 }
 String status(){return status;}
 void stop(){generation.incrementAndGet();Process p=process;if(p!=null)p.destroyForcibly();}
 void arm(){
  int ticket=generation.incrementAndGet();long before=mtime(generated);status="waiting for ItemsAdder ZIP";
  plugin.getServer().getScheduler().runTaskAsynchronously(plugin,()->{
   try{
    long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(4),previous=-1;int stable=0;
    while(plugin.isEnabled()&&ticket==generation.get()&&System.nanoTime()<deadline){
     if(Files.isRegularFile(generated)&&mtime(generated)!=before){long length=Files.size(generated);if(length>0&&length==previous)stable++;else stable=0;previous=length;
      if(stable>=2){try(ZipFile ignored=new ZipFile(generated.toFile())){}process(ticket);return;}}
     Thread.sleep(1000);
    }
    if(ticket==generation.get()){status="ItemsAdder build did not complete; existing ZIP retained";plugin.getLogger().warning(status);}
   }catch(Exception ex){fail(ex);}
  });
 }
 void existing(){int ticket=generation.incrementAndGet();status="PackSquash queued";plugin.getServer().getScheduler().runTaskAsynchronously(plugin,()->{try{process(ticket);}catch(Exception ex){fail(ex);}});}
 private void fail(Exception ex){status="PackSquash failed; ItemsAdder ZIP retained: "+ex.getMessage();plugin.getLogger().log(java.util.logging.Level.WARNING,status,ex);}
 private long mtime(Path p){try{return Files.getLastModifiedTime(p).toMillis();}catch(IOException ex){return -1;}}
 private byte[] digest(Path p)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=Files.newInputStream(p)){byte[] b=new byte[131072];for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);}return d.digest();}
 private void process(int ticket)throws Exception{
  synchronized(lock){
   if(ticket!=generation.get()||!plugin.isEnabled())return;
   if(!Files.isExecutable(binary))throw new IOException("PackSquash executable is missing: "+binary);
   if(!Files.isRegularFile(base.resolve("packsquash.toml")))throw new IOException("PackSquash options file is missing");
   status="PackSquash optimizing";long started=System.nanoTime();plugin.getLogger().info("PackSquash starting (lossless, two threads). Wait for PackSquash DONE before uploading generated.zip.");
   Path raw=base.resolve("generated-before-packsquash.zip");Files.copy(generated,raw,StandardCopyOption.REPLACE_EXISTING);byte[] originalHash=digest(raw);long oldSize=Files.size(raw);
   Path input=base.resolve("input");Files.createDirectories(input);Set<Path> keep=new HashSet<>();Map<String,String> shaderPassThrough=new LinkedHashMap<>();
   try(ZipFile zip=new ZipFile(raw.toFile())){
    for(ZipEntry entry:Collections.list(zip.entries())){if(entry.isDirectory())continue;String name=entry.getName();if(name.endsWith(".vsh")||name.endsWith(".fsh")||name.endsWith(".glsl")){String placeholder=name+".bms_passthrough";if(zip.getEntry(placeholder)!=null)throw new IOException("Shader pass-through name collision: "+name);shaderPassThrough.put(placeholder,name);name=placeholder;}Path dest=input.resolve(name).normalize();if(!dest.startsWith(input))throw new IOException("Unsafe resource path: "+entry.getName());keep.add(dest);Files.createDirectories(dest.getParent());byte[] data=zip.getInputStream(entry).readAllBytes();if(!Files.exists(dest)||!Arrays.equals(Files.readAllBytes(dest),data))Files.write(dest,data);}
   }
   // These are only our extracted build files, never the source content folders.
   try(var walk=Files.walk(input)){for(Path p:walk.filter(Files::isRegularFile).toList())if(!keep.contains(p))Files.delete(p);}
   Path cache=base.resolve("squashed.zip"),signatureFile=base.resolve("cache-signature.txt");String signature=HexFormat.of().formatHex(digest(binary))+HexFormat.of().formatHex(digest(base.resolve("packsquash.toml")));
   if(!Files.exists(signatureFile)||!Files.readString(signatureFile).equals(signature))Files.deleteIfExists(cache);
   Path log=base.resolve("packsquash-last.log");
   List<String> cmd=new ArrayList<>();if(Files.isExecutable(Path.of("/usr/bin/nice")))cmd.addAll(List.of("/usr/bin/nice","-n","10"));cmd.add(binary.toString());cmd.add(base.resolve("packsquash.toml").toString());
   process=new ProcessBuilder(cmd).directory(base.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
   boolean ended=process.waitFor(15,TimeUnit.MINUTES);if(!ended){process.destroyForcibly();throw new IOException("PackSquash exceeded its processing timeout");}int code=process.exitValue();process=null;
   if(code!=0){Files.deleteIfExists(signatureFile);throw new IOException("PackSquash exit "+code+"; see "+log);}
   Files.writeString(signatureFile,signature);
   Path out=base.resolve("squashed-validated.zip");Files.copy(cache,out,StandardCopyOption.REPLACE_EXISTING);
   ShaderZipRestore.restore(out,shaderPassThrough);
   int restored=ShaderZipRestore.restoreExactJson(raw,out);if(restored>0)plugin.getLogger().info("Preserved exact source JSON values for "+restored+" files after PackSquash numeric formatting");
   validate(raw,out);
   if(ticket!=generation.get()||!Arrays.equals(originalHash,digest(generated))){status="newer ItemsAdder build detected; old PackSquash result discarded";plugin.getLogger().warning(status);return;}
   Path ready=generated.resolveSibling("generated-packsquash-ready.zip");Files.copy(out,ready,StandardCopyOption.REPLACE_EXISTING);
   try{Files.move(ready,generated,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(ready,generated,StandardCopyOption.REPLACE_EXISTING);}
   long newSize=Files.size(generated),seconds=TimeUnit.NANOSECONDS.toSeconds(System.nanoTime()-started);
   status="DONE: generated.zip ready; "+oldSize+" -> "+newSize+" bytes; "+seconds+" seconds";plugin.getLogger().info("PackSquash "+status);
  }
 }
 static void validate(Path before,Path after)throws Exception{
  try(ZipFile a=new ZipFile(before.toFile());ZipFile b=new ZipFile(after.toFile())){
   Set<String> left=new HashSet<>(),right=new HashSet<>();for(ZipEntry e:Collections.list(a.entries()))if(!e.isDirectory())left.add(e.getName());for(ZipEntry e:Collections.list(b.entries()))if(!e.isDirectory())right.add(e.getName());if(!left.equals(right))throw new IOException("PackSquash changed resource coverage; missing="+difference(left,right)+", added="+difference(right,left));
   for(String n:left){ZipEntry ae=a.getEntry(n),be=b.getEntry(n);byte[] x=a.getInputStream(ae).readAllBytes(),y=b.getInputStream(be).readAllBytes();CRC32 crc=new CRC32();crc.update(y);if(crc.getValue()!=be.getCrc())throw new IOException("ZIP CRC failed: "+n);
    if(n.endsWith(".png")){BufferedImage ai=ImageIO.read(new ByteArrayInputStream(x)),bi=ImageIO.read(new ByteArrayInputStream(y));if(ai==null||bi==null||ai.getWidth()!=bi.getWidth()||ai.getHeight()!=bi.getHeight())throw new IOException("PNG dimensions changed: "+n);for(int row=0;row<ai.getHeight();row++)if(!Arrays.equals(RawPng.row(ai,row),RawPng.row(bi,row)))throw new IOException("PNG pixels changed: "+n);}
    else if(n.endsWith(".json")||n.endsWith(".mcmeta")){if(!JsonParser.parseString(new String(x,java.nio.charset.StandardCharsets.UTF_8)).equals(JsonParser.parseString(new String(y,java.nio.charset.StandardCharsets.UTF_8))))throw new IOException("JSON meaning changed: "+n);}
    else if(!Arrays.equals(x,y))throw new IOException("Preserved resource changed: "+n);
   }
  }
 }
 private static Set<String> difference(Set<String> a,Set<String> b){Set<String> d=new HashSet<>(a);d.removeAll(b);return d;}
}
