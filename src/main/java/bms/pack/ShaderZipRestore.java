package bms.pack;
import java.nio.file.*;
import java.util.*;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
final class ShaderZipRestore {
 static void restore(Path zip,Map<String,String> names)throws Exception{
  if(names.isEmpty())return;
  try(FileSystem fs=FileSystems.newFileSystem(zip,Map.of("encoding","UTF-8"))){for(var e:names.entrySet()){Path src=fs.getPath("/"+e.getKey()),dest=fs.getPath("/"+e.getValue());Files.createDirectories(dest.getParent());Files.move(src,dest);}}
 }
 static int restoreExactJson(Path source,Path optimized)throws Exception{
  Map<String,byte[]> exact=new LinkedHashMap<>();
  try(var a=new java.util.zip.ZipFile(source.toFile());var b=new java.util.zip.ZipFile(optimized.toFile())){
   for(var e:Collections.list(a.entries()))if(!e.isDirectory()&&(e.getName().endsWith(".json")||e.getName().endsWith(".mcmeta"))){var other=b.getEntry(e.getName());if(other==null)continue;byte[] x=a.getInputStream(e).readAllBytes(),y=b.getInputStream(other).readAllBytes();if(!JsonParser.parseString(new String(x,StandardCharsets.UTF_8)).equals(JsonParser.parseString(new String(y,StandardCharsets.UTF_8))))exact.put(e.getName(),x);}
  }
  if(!exact.isEmpty())try(FileSystem fs=FileSystems.newFileSystem(optimized,Map.of("encoding","UTF-8"))){for(var e:exact.entrySet())Files.write(fs.getPath("/"+e.getKey()),e.getValue());}
  return exact.size();
 }
 public static void main(String[] args)throws Exception{
  Map<String,String> names=new LinkedHashMap<>();try(var z=new java.util.zip.ZipFile(args[0])){for(var e:Collections.list(z.entries()))if(e.getName().endsWith(".bms_passthrough"))names.put(e.getName(),e.getName().substring(0,e.getName().length()-".bms_passthrough".length()));}restore(Path.of(args[0]),names);if(args.length>1)System.out.println("Exact JSON files restored: "+restoreExactJson(Path.of(args[1]),Path.of(args[0])));
 }
}
