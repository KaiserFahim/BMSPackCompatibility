/*
 * Decompiled with CFR 0.152.
 */
package bms.pack;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;

final class RawPng {
    RawPng() {
    }

    private static int channel(Raster raster, int n, int n2, int n3, int n4) {
        int n5 = raster.getSample(n, n2, n3);
        return n4 > 8 ? n5 >> n4 - 8 : (n4 < 8 ? n5 * 255 / ((1 << n4) - 1) : n5);
    }

    static int[] row(BufferedImage bufferedImage, int n) {
        WritableRaster writableRaster = bufferedImage.getRaster();
        ColorModel colorModel = bufferedImage.getColorModel();
        int[] nArray = new int[bufferedImage.getWidth()];
        if (colorModel instanceof IndexColorModel) {
            IndexColorModel indexColorModel = (IndexColorModel)colorModel;
            for (int i = 0; i < nArray.length; ++i) {
                nArray[i] = indexColorModel.getRGB(writableRaster.getSample(i, n, 0));
            }
            return nArray;
        }
        int n2 = colorModel.getNumColorComponents();
        if (n2 != 1 && n2 != 3) {
            throw new IllegalArgumentException("Unsupported PNG color layout");
        }
        for (int i = 0; i < nArray.length; ++i) {
            int n3 = RawPng.channel(writableRaster, i, n, 0, colorModel.getComponentSize(0));
            int n4 = n2 == 1 ? n3 : RawPng.channel(writableRaster, i, n, 1, colorModel.getComponentSize(1));
            int n5 = n2 == 1 ? n3 : RawPng.channel(writableRaster, i, n, 2, colorModel.getComponentSize(2));
            int n6 = colorModel.hasAlpha() ? RawPng.channel(writableRaster, i, n, n2, colorModel.getComponentSize(n2)) : 255;
            nArray[i] = n6 << 24 | n3 << 16 | n4 << 8 | n5;
        }
        return nArray;
    }
}

