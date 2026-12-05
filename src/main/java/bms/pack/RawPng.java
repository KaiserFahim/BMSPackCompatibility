package bms.pack;
import java.awt.image.*;
final class RawPng {
 private static int channel(Raster r,int x,int y,int band,int bits){int v=r.getSample(x,y,band);return bits>8?v>>(bits-8):bits<8?v*255/((1<<bits)-1):v;}
 static int[] row(BufferedImage im,int y){
  Raster r=im.getRaster();ColorModel cm=im.getColorModel();int[] out=new int[im.getWidth()];
  if(cm instanceof IndexColorModel palette){for(int x=0;x<out.length;x++)out[x]=palette.getRGB(r.getSample(x,y,0));return out;}
  int colors=cm.getNumColorComponents();if(colors!=1&&colors!=3)throw new IllegalArgumentException("Unsupported PNG color layout");
  for(int x=0;x<out.length;x++){int red=channel(r,x,y,0,cm.getComponentSize(0)),green=colors==1?red:channel(r,x,y,1,cm.getComponentSize(1)),blue=colors==1?red:channel(r,x,y,2,cm.getComponentSize(2));int alpha=cm.hasAlpha()?channel(r,x,y,colors,cm.getComponentSize(colors)):255;out[x]=(alpha<<24)|(red<<16)|(green<<8)|blue;}
  return out;
 }
}
